import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue';
import { isRecord } from '../types';
import { safeRedirect } from '../utils/security';
import type { Services } from './services';

function codeOf(cause: unknown) { return isRecord(cause) ? cause.code : undefined; }
function messageOf(cause: unknown) { return cause instanceof Error ? cause.message.trim() : ''; }

/** 登录与注册共用回跳判定。页面仅在当前回跳完成后才能提交表单。 */
export function useAuthCallback(s: Services, registration: boolean) {
  const t = s.t, route = s.router.currentRoute;
  const binding = ref(''), pending = ref(''), failure = ref(''), detail = ref(''), retryable = ref(false);
  const error = ref(''), busy = ref(false), refreshing = ref(false), captchaFailed = ref(false);
  const captcha = ref(''), enabled = ref(true), code = ref(''), uuid = ref('');
  // 旧回跳结束或返回异常时，不能在新会话下展示旧错误、重试按钮或普通表单。
  const callbackEpoch = ref(s.user.epoch);
  const superseded = computed(() => !!callback.value && callback.value.key !== 'form' &&
    callbackEpoch.value !== s.user.epoch && !s.ownsLogin(signal()));
  const waiting = computed(() => superseded.value ? t('auth.sessionChanged') : pending.value && t(pending.value));
  const problem = computed(() => detail.value || (failure.value && t(failure.value)));
  let controller = new AbortController();
  const signal = () => controller.signal;
  const ready = () => !signal().aborted && !busy.value && !refreshing.value && !captchaFailed.value && !waiting.value && !problem.value;

  async function loadCaptcha() {
    if (superseded.value || refreshing.value || signal().aborted) return;
    if (captchaFailed.value) error.value = '';
    captchaFailed.value = false;
    const current = signal();
    refreshing.value = true;
    code.value = uuid.value = captcha.value = '';
    try {
      const result = await s.api.captcha(current);
      if (current.aborted) return;
      enabled.value = result.captchaEnabled !== false;
      captcha.value = result.img ? 'data:image/gif;base64,' + result.img : '';
      uuid.value = result.uuid ?? '';
    } catch {
      if (current.aborted) return;
      captchaFailed.value = enabled.value = true;
      error.value = t('auth.captchaUnavailable');
    } finally {
      if (!current.aborted) refreshing.value = false;
    }
  }

  async function finish() {
    await s.router.replace(s.user.needChangePwd ? '/change-password' : safeRedirect(route.value.query.redirect));
  }

  function expired() {
    binding.value = '';
    failure.value = registration ? 'auth.linkExpired' : 'auth.loginLinkExpired';
  }

  // 同一回跳的语言、哈希及其他查询参数变化不重放登录。登录优先于错误提示和绑定操作。
  const callback = computed(() => {
    const path = route.value.path;
    if (registration ? path !== '/register' : !['/login', '/auth-redirect', '/bind'].includes(path)) return;
    const query = route.value.query;
    for (const key of ['loginId', 'errorId', 'bindId'] as const) {
      if (query[key] !== undefined) {
        const value = query[key];
        return { key, id: typeof value === 'string' ? value.trim() : '' };
      }
    }
    return { key: 'form', id: '' };
  });

  watch(superseded, changed => {
    if (!changed) return;
    controller.abort();
    binding.value = pending.value = failure.value = detail.value = '';
    retryable.value = false;
  });

  async function start() {
    controller.abort();
    if (!callback.value) return;
    controller = new AbortController();
    const current = signal();
    busy.value = refreshing.value = retryable.value = false;
    pending.value = failure.value = detail.value = binding.value = error.value = '';
    callbackEpoch.value = s.user.epoch;
    const { key, id } = callback.value;
    const login = key === 'loginId', check = key === 'bindId';
    if (key !== 'form') {
      if (!id) {
        if (check) expired();
        else failure.value = 'auth.loginFailed';
        return;
      }
      pending.value = login ? 'auth.callback' : check ? 'auth.checkingLink' : 'auth.checkingError';
      try {
        if (login) {
          const epoch = await s.socialLogin(id, current);
          if (!current.aborted && epoch === s.user.epoch) await finish();
          return;
        }
        if (check) {
          const result = await s.api.checkBind(id, current);
          if (current.aborted || superseded.value) return;
          if (result.bindAccount === false) { expired(); return; }
          // Java 的 success(String) 将有效标识放在 msg 中，失效才带 bindAccount=false。
          if (result.code !== 200 || (result.bindAccount !== true && result.msg !== id)) {
            failure.value = 'auth.checkFailed'; retryable.value = true; return;
          }
          binding.value = id;
        } else {
          const result = await s.api.loginError(id, current);
          if (current.aborted || superseded.value) return;
          detail.value = result.msg?.trim() ?? '';
          if (!detail.value) failure.value = 'auth.loginFailed';
          return;
        }
      } catch (cause) {
        if (current.aborted || callbackEpoch.value !== s.user.epoch) return;
        const code = codeOf(cause), message = messageOf(cause);
        retryable.value = check || code === 0;
        if (check) failure.value = 'auth.checkFailed';
        else if (code === 0) failure.value = 'request.network';
        else if (code === 500 && message && message !== t('request.failed')) detail.value = message;
        else failure.value = 'auth.loginFailed';
        return;
      } finally {
        if (!current.aborted) pending.value = '';
      }
    }
    await loadCaptcha();
  }

  function retry() {
    if (retryable.value && !pending.value && !superseded.value) return start();
  }
  onMounted(() => watch([() => callback.value?.key, () => callback.value?.id], start, { immediate: true, flush: 'sync' }));
  onBeforeUnmount(() => controller.abort());
  return { binding, waiting, superseded, problem, retryable, retry, signal, ready, finish, expired, error, busy,
    captcha, enabled, refreshing, captchaFailed, code, uuid, loadCaptcha };
}
