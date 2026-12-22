<script setup lang="ts">
import { computed } from 'vue';
import { safeRedirect } from '../utils/security';
import LanguageSwitch from './LanguageSwitch.vue';
import logo from '../assets/logo.gif';
import network from '../assets/auth-network.svg?url';
import { useServices } from '../core/services';
import { isRecord } from '../types';

const props = defineProps<{
  title: string; registration?: boolean; site?: unknown;
  waiting?: string; problem?: string; retryable?: boolean; sessionChanged?: boolean;
}>();
defineEmits<{ retry: [] }>();
const s = useServices();
const signedIn = computed(() => s.user.ready && !!s.user.token && !s.user.needChangePwd);
// 换号后只能返回当前账号首页，不能带入原账号的路径、查询或片段。
const target = computed(() => props.sessionChanged ? '/index' : safeRedirect(s.router.currentRoute.value.query.redirect));
function continueLogin() {
  const query = s.router.currentRoute.value.query.redirect ? { redirect: target.value } : {};
  return s.router.replace({ path: '/login', query });
}
// 匿名页不读取通用系统配置。沿用旧注册页的三项缺省值，只有明确关闭的项隐藏。
function shown(key: 'document' | 'website' | 'copyRight') {
  return !props.registration || !isRecord(props.site) || props.site[key] !== false;
}
</script>
<template>
  <main class="auth-page">
    <div class="auth-layout">
      <header class="auth-intro">
        <a v-if="shown('website')" class="auth-brand" href="https://fastbee.cn" target="_blank" rel="noopener noreferrer" :aria-label="s.t('app.name')">
          <img :src="logo" alt="" />FastBee
        </a>
        <span v-else class="auth-brand"><img :src="logo" alt="" />FastBee</span>
        <div class="auth-copy">
          <strong>{{ s.t('auth.platform') }}</strong>
          <p>{{ s.t('auth.platformDescription') }}</p>
        </div>
        <img class="auth-scene" :src="network" alt="" width="700" height="428" draggable="false" />
      </header>
      <section class="auth-panel" aria-labelledby="auth-heading">
        <div class="auth-heading">
          <h1 id="auth-heading">{{ title }}</h1>
          <LanguageSwitch />
        </div>
        <p v-if="waiting" role="status">{{ waiting }}</p>
        <template v-else-if="problem">
          <el-alert :title="problem" type="error" :closable="false" role="alert" />
          <el-button v-if="retryable" type="primary" data-action="retry-callback" @click="$emit('retry')">{{ s.t('app.retry') }}</el-button>
          <div v-if="!signedIn" class="auth-links">
            <el-button v-if="registration" link type="primary" data-action="continue-register" @click="s.router.replace('/register')">{{ s.t('auth.continueRegister') }}</el-button>
            <el-button v-else link type="primary" data-action="continue-login" @click="continueLogin">{{ s.t('auth.continueLogin') }}</el-button>
          </div>
        </template>
        <slot v-else />
        <div v-if="signedIn" class="auth-links">
          <el-button link type="primary" data-action="return-session" @click="s.router.replace(target)">{{ s.t('auth.returnSession') }}</el-button>
          <el-button v-if="problem" link @click="s.logout">{{ s.t('app.logout') }}</el-button>
        </div>
        <div v-else-if="registration" class="auth-links"><RouterLink to="/login">{{ s.t('auth.hasAccount') }}</RouterLink></div>
      </section>
    </div>
    <footer v-if="shown('copyRight') || (registration && (shown('document') || shown('website')))">
      <nav v-if="registration && (shown('document') || shown('website'))" class="auth-links site-links">
        <a v-if="shown('document')" href="https://fastbee.cn/doc" target="_blank" rel="noopener noreferrer">{{ s.t('auth.docs') }}</a>
        <a v-if="shown('website')" href="https://fastbee.cn" target="_blank" rel="noopener noreferrer">{{ s.t('auth.website') }}</a>
      </nav>
      <span v-if="shown('copyRight')" class="copyright">{{ registration ? s.t('auth.copyright') : s.t('app.copyright') }}</span>
    </footer>
  </main>
</template>

<style lang="scss">
/* 只作用于认证外框及其插槽。登录、注册、改密共用一套表单尺寸和焦点样式。 */
.auth-page {
  --auth-ink: #142d55;
  --auth-muted: #526788;
  --auth-accent: #2f57d6;
  --auth-line: #899bb7;
  --auth-field: 48px;
  --auth-space: 18px;
  --auth-gutter: clamp(32px, 6vw, 108px);
  display: flex;
  flex-direction: column;
  min-height: 100vh;
  min-height: 100dvh;
  padding: 32px var(--auth-gutter) 16px;
  color: var(--auth-ink);
  background:
    radial-gradient(ellipse at 20% 76%, #d6edff 0, transparent 54%),
    radial-gradient(ellipse at 90% 12%, #dfe6ff 0, transparent 52%),
    linear-gradient(120deg, #edf3ff, #f9fcff 65%, #eff5ff);

  .auth-layout {
    width: min(100%, 1380px);
    margin-inline: auto;
    flex: 1;
    display: grid;
    grid-template-columns: minmax(0, 1fr) clamp(396px, 37.5vw, 520px);
    align-items: center;
    gap: clamp(32px, 6vw, 108px);
  }

  .auth-intro { display: grid; min-width: 0; align-content: center; }
  .auth-brand {
    display: inline-flex;
    align-items: center;
    gap: 12px;
    justify-self: start;
    color: var(--auth-ink);
    font-size: 32px;
    font-weight: 700;
    letter-spacing: -.8px;
  }
  .auth-brand img {
    width: 48px;
    height: 48px;
    padding: 4px;
    border-radius: 14px;
    background: linear-gradient(135deg, #5586ff, #354fef);
    box-shadow: 0 6px 14px #3461ec29;
  }
  .auth-copy {
    margin-top: clamp(24px, 4vh, 52px);
    strong { font-size: clamp(30px, 3.1vw, 50px); line-height: 1.22; letter-spacing: -.025em; }
    p { margin: 12px 0 0; color: var(--auth-muted); font-size: clamp(16px, 1.25vw, 20px); line-height: 1.6; }
  }
  .auth-scene { display: block; width: 100%; height: auto; max-height: 52vh; object-fit: contain; margin-top: 20px; }

  .auth-panel {
    min-width: 0;
    padding: clamp(28px, 2.8vw, 42px);
    border: 1px solid #fff;
    border-radius: 22px;
    background: #fff;
    box-shadow: 0 22px 72px #284ca918, 0 3px 12px #244c9510;
    overflow-wrap: anywhere;
  }
  .auth-heading {
    display: flex;
    align-items: center;
    flex-wrap: wrap;
    gap: 8px 12px;
    margin-bottom: 24px;
    h1 { margin: 0; font-size: 26px; font-weight: 650; line-height: 1.3; flex: 1 0 min-content; }
    .language-select { width: 116px; margin-inline-start: auto; }
    .el-select__wrapper {
      min-height: 40px;
      border-radius: 9px;
      background-color: transparent;
      box-shadow: 0 0 0 1px var(--auth-line) inset;
    }
  }
  .el-form-item { margin-bottom: var(--auth-space); }
  .el-form-item .el-form-item__label { color: var(--auth-ink); font-weight: 500; margin-bottom: 6px; line-height: 20px; }
  .el-input { min-width: 0; }
  .el-form-item__content { min-width: 0; }
  .el-input__wrapper {
    min-height: var(--auth-field);
    border-radius: 9px;
    padding-inline: 14px;
    box-shadow: 0 0 0 1px var(--auth-line) inset;
    &:hover { box-shadow: 0 0 0 1px var(--auth-muted) inset; }
  }
  .el-input__inner { font-size: 16px; }
  .el-checkbox { height: auto; min-height: 38px; color: var(--auth-ink); white-space: normal; }
  .el-checkbox__inner { width: 16px; height: 16px; border-radius: 4px; border-color: var(--auth-muted); }
  .el-checkbox__inner::after { left: 5px; top: 2px; }
  .el-checkbox__label { line-height: 1.5; }
  .el-checkbox__input.is-checked + .el-checkbox__label { color: var(--auth-ink); }
  .captcha-row { display: flex; width: 100%; gap: 10px; }
  .captcha-button {
    flex: 0 0 min(120px, 39%);
    padding: 0;
    border: 1px solid var(--auth-line);
    border-radius: 9px;
    cursor: pointer;
    color: var(--auth-accent);
    background: var(--el-bg-color);
    img { display: block; width: 100%; height: calc(var(--auth-field) - 2px); border-radius: 8px; object-fit: contain; }
  }
  .el-alert {
    margin-bottom: var(--auth-space);
    .el-alert__content { min-width: 0; }
    .el-alert__title { overflow-wrap: anywhere; }
    &.el-alert--error { color: #b22538; background: #fff0f1; }
    &.el-alert--warning { color: #915004; background: #fff5e8; }
  }
  .el-button {
    max-width: 100%;
    white-space: normal;
    height: auto;
    line-height: 1.45;
    margin-inline-start: 0;
    & > span { min-width: 0; overflow-wrap: anywhere; }
  }
  .el-button--primary:not(.is-link) {
    width: 100%;
    min-height: 48px;
    padding: 10px 16px;
    border-radius: 10px;
    font-size: 16px;
    font-weight: 600;
    --el-button-bg-color: #365ee6;
    --el-button-border-color: #365ee6;
    --el-button-hover-bg-color: #274dd3;
    --el-button-hover-border-color: #274dd3;
    &:not(:disabled) { box-shadow: 0 6px 16px #3263ef2b; }
  }
  .auth-submit { margin-top: var(--auth-space); }
  .auth-panel > .el-button.is-link { margin: 10px auto 0; display: flex; min-height: 40px; }
  .auth-links {
    display: flex;
    align-items: center;
    justify-content: center;
    flex-wrap: wrap;
    gap: 0 16px;
    margin-top: 12px;
    a, button { display: inline-flex; align-items: center; min-height: 40px; }
  }
  .login-options { justify-content: space-between; }
  .chat-icon { flex: none; color: #0aaf68; margin-inline-end: 6px; }
  .auth-panel a, .el-button.is-link.el-button--primary { color: var(--auth-accent); }
  .privacy a { display: inline-flex; align-items: center; min-height: 24px; }
  .auth-panel a:hover, footer a:hover { text-decoration: underline; text-underline-offset: 3px; }
  footer {
    display: flex;
    justify-content: center;
    align-items: center;
    flex-wrap: wrap;
    gap: 0 22px;
    margin-top: 16px;
    font-size: 13px;
    line-height: 20px;
    color: var(--auth-muted);
    text-align: center;
    .site-links { margin: 0; }
    a { color: inherit; }
  }

  :is(a, button):focus-visible, .el-checkbox:has(input:focus-visible) {
    outline: 2px solid var(--auth-accent);
    outline-offset: 3px;
    border-radius: 6px;
  }
  .el-input__wrapper.is-focus, .el-select__wrapper.is-focused {
    box-shadow: 0 0 0 2px var(--auth-accent) inset;
  }
}

html.dark .auth-page {
  --auth-ink: #ecf4ff;
  --auth-muted: #acc1e0;
  --auth-accent: #92baff;
  --auth-line: #60799d;
  background:
    radial-gradient(ellipse at 23% 72%, #123964 0, transparent 52%),
    radial-gradient(ellipse at 88% 24%, #1b2851 0, transparent 46%), #091529;
  .auth-panel { background: #15233c; border-color: #304666; box-shadow: 0 24px 72px #01091942; }
  .el-input__wrapper { background: #0e1c33; }
  .el-alert--error.is-light { color: #ffb5bc; background: #472733; }
  .el-alert--warning.is-light { color: #ffd194; background: #443325; }
  .auth-scene { filter: saturate(1.15) brightness(.94); }
}

/* 短窗口缩小间距，不限制卡片高度，整页按文档顺序滚动。 */
@media (max-height: 780px) {
  .auth-page {
    --auth-space: 10px;
    --auth-field: 44px;
    padding-block: 16px 8px;
    .auth-panel { padding-block: 20px 12px; }
    .auth-heading { margin-bottom: 12px; }
    .auth-links { margin-top: 6px; }
    footer { margin-top: 6px; }
  }
}
@media (max-width: 899px) {
  .auth-page {
    --auth-space: 12px;
    padding: 20px 16px 12px;
    .auth-layout { display: flex; flex-direction: column; justify-content: center; gap: 20px; width: min(100%, 480px); }
    .auth-intro { justify-items: center; }
    .auth-brand { font-size: 24px; gap: 10px; }
    .auth-brand img { width: 40px; height: 40px; border-radius: 11px; }
    .auth-copy, .auth-scene { display: none; }
    .auth-panel { padding: 20px clamp(16px, 5vw, 32px) 14px; width: 100%; border-radius: 16px; }
    .auth-heading {
      margin-bottom: 16px;
      h1 { font-size: 22px; }
      .language-select { width: 108px; }
      .el-select__wrapper { min-height: 44px; padding-inline: 10px; }
    }
    .el-checkbox, .auth-links a, .auth-panel .el-button.is-link, .privacy a { min-height: 44px; }
    .auth-links { margin-top: 6px; }
    .login-options { justify-content: space-around; }
    footer { margin-top: 12px; }
  }
}
</style>
