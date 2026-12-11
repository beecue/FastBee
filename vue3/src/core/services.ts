import type { Pinia } from 'pinia';
import type { InjectionKey } from 'vue';
import { inject } from 'vue';
import type { Router } from 'vue-router';
import type { AxiosAdapter } from 'axios';
import type { StoragePort, Credentials, LoginResult, DictValue } from '../types';
import { errorText } from '../types';
import { createAppI18n, normalizeLocale, translator } from '../lang';
import { useUserStore, useMenuStore, useTagsStore, usePreferencesStore, useDictionaryStore } from '../stores';
import { createHttpClient } from '../utils/request';
import { RememberedLogin } from '../utils/remember';
import { safeRedirect, StaleSessionError, validatePassword, ApiError } from '../utils/security';
import { createApi } from '../api';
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
  let menuFlight: { epoch: number; promise: Promise<void> } | undefined;
  const dictionaryFlights=new Map<string,{version:string;promise:Promise<DictValue[]>}>(),dictionaryVersions=new Map<string,number>();
  let dictionaryRevision=0;
  function invalidateDictionary(...types:string[]){if(!types.length){dictionaries.$reset();dictionaryRevision++;dictionaryVersions.clear();dictionaryFlights.clear();return;}for(const type of new Set(types.filter(Boolean))){delete dictionaries.values[type];dictionaryVersions.set(type,(dictionaryVersions.get(type)??0)+1);dictionaryFlights.delete(type);}}
  function dictionaryVersion(type:string){return user.epoch+'|'+preferences.language+'|'+dictionaryRevision+'|'+(dictionaryVersions.get(type)??0);}
  function clearSession() { routes.clear(); menus.$reset(); tags.clear(); invalidateDictionary(); user.clear(storage); infoFlight = undefined; menuFlight = undefined; }
  async function unauthorized() {
    if (invalidating || !user.token) return invalidating;
    const redirect = safeRedirect(router.currentRoute.value.fullPath);
    clearSession();
    invalidating = Promise.resolve().then(async () => { ui.warning(t('request.unauthorized')); await router.replace({ path: '/login', query: { redirect } }); }).finally(() => { invalidating = undefined; });
    return invalidating;
  }
  async function passwordRequired() {
    if (!user.token) return;
    user.requirePassword(storage);
    if (passwordNavigation || router.currentRoute.value.path === '/change-password') return passwordNavigation;
    passwordNavigation = Promise.resolve().then(async () => { await router.replace({ path: '/change-password', query: { redirect: safeRedirect(router.currentRoute.value.fullPath) } }); }).finally(() => { passwordNavigation = undefined; });
    return passwordNavigation;
  }
  const http = createHttpClient(options.baseURL, { token: () => user.token, language: () => preferences.language, requiresPassword: () => user.needChangePwd, passwordRequired, unauthorized, error: ui.error, loading: ui.loading, save: ui.save }, t, options.adapter);
  const api = createApi(http);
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
    const epoch = user.epoch;
    if (menuFlight?.epoch === epoch) return menuFlight.promise;
    const promise = api.menus().then(response => {
      if (user.epoch !== epoch || !user.token) throw new StaleSessionError();
      const source = response.data ?? [];
      const result = routes.install(source, user.roles, user.permissions);
      menus.source = source; menus.entries = result.entries; menus.deferred = result.deferred; user.menusReady = true;
      // 可选语言名称失败不影响登录；只在认证和改密判定通过后请求。
      void api.languages().then(value => { if (user.epoch === epoch && !user.needChangePwd) menus.languages = value.rows ?? []; }).catch(() => undefined);
    });
    menuFlight = { epoch, promise };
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
  async function setLanguage(value: unknown) {
    preferences.language = normalizeLocale(value); invalidateDictionary(); i18n.global.locale.value = preferences.language; preferences.persist(storage);
    if (typeof document !== 'undefined') document.documentElement.lang = preferences.language;
    if (user.ready && !user.needChangePwd && user.menusReady) {
      const epoch = user.epoch;
      try { const result = await api.menus(); if (user.epoch === epoch) { const mapped = routes.install(result.data ?? [], user.roles, user.permissions); menus.source = result.data ?? []; menus.entries = mapped.entries; menus.deferred = mapped.deferred;
        for (const tag of tags.visited) { const meta = router.resolve(tag.fullPath).meta; tag.title = typeof meta.title === 'string' ? meta.title : tag.title; }
        const current = router.currentRoute.value; await router.replace({path:current.path,query:current.query,hash:current.hash,force:true});
      } } catch { /* 保留旧菜单和有效会话。 */ }
    }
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
  return { user, menus, tags, preferences, dictionaries, i18n, t, http, api, router, storage, ui, remembered, ensureInfo, ensureMenus, login, socialLogin, socialLoginToken: accept, logout, changePassword, passwordRequired, unauthorized, clearSession, setLanguage, dictionary, invalidateDictionary, avatarUrl, confirm, prompt };
}
export type Services = ReturnType<typeof createServices>;
export const SERVICES: InjectionKey<Services> = Symbol('fastbee.services');
export function useServices(): Services { const services = inject(SERVICES); if (!services) throw new Error('Services not provided'); return services; }
