import type { Pinia } from 'pinia';
import type { InjectionKey } from 'vue';
import { computed, inject, ref } from 'vue';
import type { Router } from 'vue-router';
import type { AxiosAdapter } from 'axios';
import type { StoragePort, Credentials, LoginResult, DictValue } from '../types';
import { errorText } from '../types';
import { createAppI18n, normalizeLocale, translator } from '../lang';
import { useUserStore, useMenuStore, useTagsStore, usePreferencesStore, useDictionaryStore } from '../stores';
import { CommonResultError, createHttpClient } from '../utils/request';
import { RememberedLogin } from '../utils/remember';
import { safeRedirect, StaleSessionError, validatePassword, ApiError } from '../utils/security';
import { createApi } from '../api';
import { createSystemLanguageApi } from '../api/admin/system/language';
import type { DynamicRoutes } from '../router/dynamic';
export interface UiPort {
  error(message: string): void; success(message: string): void; warning(message: string): void;
  loading(): { close(): void }; save(blob: Blob, name: string): Promise<void> | void;
  confirm?(message: string): Promise<boolean>;
  prompt?(message: string): Promise<string | undefined>;
}
export function createServices(options: { pinia: Pinia; router: Router; routes: DynamicRoutes; storage: StoragePort; ui: UiPort; baseURL: string; adapter?: AxiosAdapter }) {
  const { pinia, router, routes, storage, ui } = options;
  const user = useUserStore(pinia), menus = useMenuStore(pinia), tags = useTagsStore(pinia), preferences = usePreferencesStore(pinia), dictionaries = useDictionaryStore(pinia);
  user.initialize(storage); preferences.initialize(storage);
  const i18n = createAppI18n(preferences.language), t = translator(i18n), remembered = new RememberedLogin(storage);
  let invalidating: Promise<void> | undefined, passwordNavigation: Promise<void> | undefined, loggingOut: Promise<void> | undefined;
  let infoFlight: { epoch: number; promise: Promise<void> } | undefined;
  let menuFlight: { epoch: number; revision: number; promise: Promise<void> } | undefined;
  const languageFeedback = ref<{ message: string; retryable: boolean; inline: boolean }>();
  const languageSyncFailed = computed(() => languageFeedback.value?.retryable === true);
  let languageRevision = 0;
  let languageWrite: Promise<void> | undefined;
  let languageScope: AbortController | undefined;
  function stopLanguageSync() {
    languageRevision++;
    languageScope?.abort();
    languageScope = undefined;
    languageWrite = undefined;
    languageFeedback.value = undefined;
  }
  const dictionaryFlights=new Map<string,{version:string;promise:Promise<DictValue[]>}>(),dictionaryVersions=new Map<string,number>();
  let dictionaryRevision=0;
  function invalidateDictionary(...types:string[]){if(!types.length){dictionaries.$reset();dictionaryRevision++;dictionaryVersions.clear();dictionaryFlights.clear();return;}for(const type of new Set(types.filter(Boolean))){delete dictionaries.values[type];dictionaryVersions.set(type,(dictionaryVersions.get(type)??0)+1);dictionaryFlights.delete(type);}}
  function dictionaryVersion(type:string){return user.epoch+'|'+preferences.language+'|'+dictionaryRevision+'|'+(dictionaryVersions.get(type)??0);}
  function clearSession() { stopLanguageSync(); routes.clear(); menus.$reset(); tags.clear(); invalidateDictionary(); user.clear(storage); infoFlight = undefined; menuFlight = undefined; }
  async function unauthorized() {
    if (invalidating || !user.token) return invalidating;
    const redirect = safeRedirect(router.currentRoute.value.fullPath);
    clearSession();
    invalidating = Promise.resolve().then(async () => { ui.warning(t('request.unauthorized')); await router.replace({ path: '/login', query: { redirect } }); }).finally(() => { invalidating = undefined; });
    return invalidating;
  }
  async function passwordRequired() {
    if (!user.token) return;
    stopLanguageSync();
    user.requirePassword(storage);
    if (passwordNavigation || router.currentRoute.value.path === '/change-password') return passwordNavigation;
    passwordNavigation = Promise.resolve().then(async () => { await router.replace({ path: '/change-password', query: { redirect: safeRedirect(router.currentRoute.value.fullPath) } }); }).finally(() => { passwordNavigation = undefined; });
    return passwordNavigation;
  }
  const http = createHttpClient(options.baseURL, { token: () => user.token, language: () => preferences.language, requiresPassword: () => user.needChangePwd, passwordRequired, unauthorized, error: ui.error, loading: ui.loading, save: ui.save }, t, options.adapter);
  const api = createApi(http);
  const languageApi = createSystemLanguageApi(http);
  async function ensureInfo() {
    if (user.ready) return;
    const epoch = user.epoch;
    if (infoFlight?.epoch === epoch) return infoFlight.promise;
    const promise = api.info().then(info => { if (user.epoch !== epoch || !user.token) throw new StaleSessionError(); user.apply(info, storage); });
    infoFlight = { epoch, promise };
    try { await promise; } finally { if (infoFlight?.promise === promise) infoFlight = undefined; }
  }
  async function ensureMenus() {
    if (user.menusReady || user.needChangePwd || !user.ready) return;
    const epoch = user.epoch, revision = languageRevision;
    if (menuFlight?.epoch === epoch && menuFlight.revision === revision) return menuFlight.promise;
    const promise: Promise<void> = api.menus().then(response => {
      if (user.epoch !== epoch || !user.token || user.needChangePwd || loggingOut) throw new StaleSessionError();
      // 首次装载菜单期间也可能由用户主动切换语言。
      if (revision !== languageRevision) return ensureMenus();
      const source = response.data ?? [];
      const result = routes.install(source, user.roles, user.permissions);
      menus.source = source; menus.entries = result.entries; menus.deferred = result.deferred; user.menusReady = true;
      // 可选语言名称失败不影响登录；只在认证和改密判定通过后请求。
      void api.languages().then(value => { if (user.epoch === epoch && !user.needChangePwd) menus.languages = value.rows ?? []; }).catch(() => undefined);
    });
    menuFlight = { epoch, revision, promise };
    try { await promise; } finally { if (menuFlight?.promise === promise) menuFlight = undefined; }
  }
  async function accept(result: LoginResult) {
    if (!result.token) throw new Error(t('request.invalidSession'));
    clearSession(); user.begin(result.token, storage);
    if (result.needChangePwd) user.requirePassword(storage);
    await ensureInfo();
  }
  async function login(data: Credentials, bind = false) { await accept(await (bind ? api.bindLogin(data) : api.login(data))); }
  async function socialLogin(id: string) { await accept(await api.socialLogin(id)); }
  function logout() {
    if (loggingOut) return loggingOut;
    stopLanguageSync();
    const epoch = user.epoch;
    loggingOut = (async () => { try { if (user.token) await api.logout(); } catch (error) { if (!(error instanceof ApiError && error.kind === 'unauthorized')) ui.warning(errorText(error)); } finally { if (user.epoch === epoch) { clearSession(); await router.replace('/login'); } } })().finally(() => { loggingOut = undefined; });
    return loggingOut;
  }
  async function changePassword(oldPassword: string, newPassword: string, confirmation: string) {
    const validation = validatePassword(oldPassword, newPassword, confirmation);
    if (validation) throw new Error(t(validation));
    const epoch = user.epoch;
    await api.password({ oldPassword, newPassword }); if (user.epoch !== epoch) throw new StaleSessionError(); remembered.clear(); ui.success(t('auth.passwordChanged')); await logout();
  }
  async function refreshLanguageMenus(signal: AbortSignal, current: () => boolean) {
    try {
      const result = await api.menus(signal);
      if (!current()) return;
      const source = result.data ?? [];
      const mapped = routes.install(source, user.roles, user.permissions);
      menus.source = source;
      menus.entries = mapped.entries;
      menus.deferred = mapped.deferred;
      for (const tag of tags.visited) {
        const meta = router.resolve(tag.fullPath).meta;
        if (typeof meta.title === 'string') tag.title = meta.title;
      }
      const { path, query, hash } = router.currentRoute.value;
      await router.replace({ path, query, hash, force: true });
    } catch { /* 菜单暂不可用时保留原菜单、有效登录及本地语言。 */ }
  }
  async function setLanguage(value: unknown) {
    const language = normalizeLocale(value);
    // 同语言重试只重发偏好，保留选择序号及在途菜单，不再触发路由和字典刷新。
    const retry = languageSyncFailed.value && language === preferences.language;
    const revision = retry ? languageRevision : ++languageRevision;
    const epoch = user.epoch;
    languageFeedback.value = undefined;
    if (!retry) {
      preferences.language = language;
      invalidateDictionary();
      i18n.global.locale.value = language;
      preferences.persist(storage);
      if (typeof document !== 'undefined') document.documentElement.lang = language;
    }
    const current = () => user.epoch === epoch && revision === languageRevision &&
      !!user.token && user.ready && !user.needChangePwd && !loggingOut;
    if (!current()) return;
    const { signal } = languageScope ??= new AbortController();

    // 同一登录内串行写入，尚未发出的中间选择可以跳过。菜单按当前请求头独立刷新。
    const save = async () => {
      if (!current()) return;
      let failure: unknown;
      try {
        const reply = await languageApi.addOrUpdate({ language }, signal);
        // 旧服务未命中也返回 data=0 和空消息。仅接受写入一行或服务已核实同值的回执。
        if (reply.data === 1 || (reply.data === 0 && reply.msg?.trim())) return;
      } catch (error) { failure = error; }
      if (!current() || signal.aborted) return;

      const business = failure instanceof CommonResultError ? failure : undefined;
      // 409 要先核对记录或刷新。两类 500 的操作相同，文案仅用于筛选允许展示的本地资源。
      const conflict = business?.code === 409;
      const notices = conflict
        ? [t('app.preferenceConflict'), t('app.preferenceOwner'), t('app.preferenceMissed')]
        : business?.code === 500 ? [t('app.preferenceSaveFailed'), t('app.preferenceSessionFailed')] : [];
      const hint = notices.find(text => text === business?.message) ?? t('app.preferenceUnconfirmed');
      // 保存或重试期间可能已换页。按回执到达时的页面提示，避免进入大屏时重放已弹出的消息。
      const inline = router.currentRoute.value.name === 'BigScreen';
      languageFeedback.value = { message: hint, retryable: !conflict, inline };
      if (!inline) ui.warning(hint);
    };
    const write = (languageWrite ? languageWrite.then(save) : save()).finally(() => {
      if (languageWrite === write) languageWrite = undefined;
    });
    languageWrite = write;
    await Promise.all([write, !retry && user.menusReady ? refreshLanguageMenus(signal, current) : undefined]);
  }
  async function dictionary(type: string):Promise<DictValue[]> {
    // 合并同版本读取；写后失效和语言/会话切换不能被在途旧响应重新填回缓存。
    for(let attempt=0;attempt<2;attempt++){
      if(dictionaries.values[type])return dictionaries.values[type];
      const epoch=user.epoch,language=preferences.language,version=dictionaryVersion(type);let flight=dictionaryFlights.get(type);
      if(!flight||flight.version!==version){flight={version,promise:api.dictionary(type).then(response=>response.data??[])};dictionaryFlights.set(type,flight);}
      try{const values=await flight.promise;if(epoch!==user.epoch||language!==preferences.language)throw new StaleSessionError();if(version!==dictionaryVersion(type))continue;dictionaries.values[type]=values;return dictionaries.values[type];}
      finally{if(dictionaryFlights.get(type)?.promise===flight.promise)dictionaryFlights.delete(type);}
    }
    throw new StaleSessionError();
  }
  function avatarUrl(path?: string) {
    if (!path) return '';
    if (/^https?:\/\//.test(path)) return path;
    return path.startsWith('/profile/') ? options.baseURL.replace(/\/$/, '') + path : path;
  }
  const confirm=(message:string)=>ui.confirm?.(message)??Promise.resolve(false);
  const prompt=(message:string)=>ui.prompt?.(message)??Promise.resolve(undefined);
  return { user, menus, tags, preferences, dictionaries, i18n, t, http, api, router, storage, ui, remembered, ensureInfo, ensureMenus, login, socialLogin, socialLoginToken: accept, logout, changePassword, passwordRequired, unauthorized, clearSession, setLanguage, languageSyncFailed, languageFeedback, dictionary, invalidateDictionary, avatarUrl, confirm, prompt };
}
export type Services = ReturnType<typeof createServices>;
export const SERVICES: InjectionKey<Services> = Symbol('fastbee.services');
export function useServices(): Services { const services = inject(SERVICES); if (!services) throw new Error('Services not provided'); return services; }
