<script setup lang="ts">
import { computed } from 'vue';
import { safeRedirect } from '../utils/security';
import LanguageSwitch from './LanguageSwitch.vue';
import BrandMark from './BrandMark.vue';
import { Cpu, Monitor, Operation, Sunny, Moon } from '@element-plus/icons-vue';
import network from '../assets/auth-network.svg?url';
import { useServices } from '../core/services';
import { isRecord } from '../types';

const props = defineProps<{
  title: string; subtitle?: string; registration?: boolean; site?: unknown;
  waiting?: string; problem?: string; retryable?: boolean; sessionChanged?: boolean;
}>();
defineEmits<{ retry: [] }>();
const s = useServices();
const features = [
  { icon: Cpu, title: 'authUi.connection', description: 'authUi.connectionHint' },
  { icon: Monitor, title: 'authUi.monitor', description: 'authUi.monitorHint' },
  { icon: Operation, title: 'authUi.rules', description: 'authUi.rulesHint' },
];
function setTheme(dark: boolean) {
  s.preferences.dark = dark;
  s.preferences.persistLayout(s.storage);
  document.documentElement.classList.toggle('dark', dark);
}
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
        <component :is="shown('website') ? 'a' : 'span'" class="auth-brand"
                   v-bind="shown('website') ? { href: 'https://fastbee.cn', target: '_blank', rel: 'noopener noreferrer' } : {}">
          <BrandMark class="auth-logo" aria-hidden="true" />
          <span>{{ s.t('authUi.brand') }}</span>
          <span v-if="s.preferences.language === 'zh-CN'" class="auth-brand-name">FastBee</span>
          <small>{{ s.t('authUi.edition') }}</small>
        </component>
        <p class="auth-copy">
          <span v-if="s.preferences.language === 'zh-CN'">FastBee </span>{{ s.t('auth.platform') }}
          <span class="auth-separator" aria-hidden="true">·</span>
          {{ s.t('auth.platformDescription') }}
        </p>
        <ul class="auth-features">
          <li v-for="card in features" :key="card.title">
            <span class="auth-feature-icon" aria-hidden="true"><component :is="card.icon" /></span>
            <div><strong>{{ s.t(card.title) }}</strong><span>{{ s.t(card.description) }}</span></div>
          </li>
        </ul>
        <img class="auth-scene" :src="network" alt="" width="700" height="428" draggable="false" />
      </header>
      <section class="auth-panel" aria-labelledby="auth-heading">
        <div class="auth-tools">
          <span class="auth-tool">
            <Moon v-if="s.preferences.dark" aria-hidden="true" /><Sunny v-else aria-hidden="true" />
            <el-select :aria-label="s.t('authUi.theme')" :model-value="s.preferences.dark" @change="setTheme">
              <el-option :label="s.t('authUi.light')" :value="false" />
              <el-option :label="s.t('authUi.dark')" :value="true" />
            </el-select>
          </span>
          <span class="auth-tool">
            <svg aria-hidden="true" viewBox="0 0 24 24" stroke="currentColor" fill="none" stroke-width="1.6">
              <circle cx="12" cy="12" r="9" /><ellipse cx="12" cy="12" rx="4" ry="9" /><path d="M3 12h18" />
            </svg>
            <LanguageSwitch />
          </span>
        </div>
        <div class="auth-heading">
          <h1 id="auth-heading">{{ title }}</h1>
          <p v-if="subtitle && !waiting && !problem">{{ subtitle }}</p>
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
        <nav v-if="shown('copyRight') && (shown('document') || shown('website'))" class="auth-links site-links">
          <a v-if="shown('document')" href="https://fastbee.cn/doc" target="_blank" rel="noopener noreferrer">{{ s.t('auth.docs') }}</a>
          <a v-if="shown('website')" href="https://fastbee.cn" target="_blank" rel="noopener noreferrer">{{ s.t('auth.website') }}</a>
        </nav>
      </section>
    </div>
    <footer v-if="shown('copyRight') || (registration && (shown('document') || shown('website')))">
      <span v-if="shown('copyRight')" class="copyright">{{ s.t('auth.copyright') }}</span>
      <nav v-else class="auth-links site-links">
        <a v-if="shown('document')" href="https://fastbee.cn/doc" target="_blank" rel="noopener noreferrer">{{ s.t('auth.docs') }}</a>
        <a v-if="shown('website')" href="https://fastbee.cn" target="_blank" rel="noopener noreferrer">{{ s.t('auth.website') }}</a>
      </nav>
    </footer>
  </main>
</template>


<style lang="scss">
/* 登录、注册与改密复用外框和表单间距，长提示及矮屏通过页面自然滚动呈现。 */
.auth-page {
  --auth-ink: #172238;
  --auth-muted: #617594;
  --auth-accent: #3464e9;
  --auth-line: #d6e3fa;
  --auth-panel: #fffffffa;
  --auth-tint: #f5f9ff;
  --auth-grid: #80aeff12;
  --auth-field: 38px;
  --auth-space: 12px;
  display: flex;
  flex-direction: column;
  min-height: 100vh;
  min-height: 100dvh;
  padding: 32px 3vw 24px;
  color: var(--auth-ink);
  background:
    linear-gradient(var(--auth-grid) 1px, transparent 1px) center / 96px 96px,
    linear-gradient(90deg, var(--auth-grid) 1px, transparent 1px) center / 96px 96px,
    radial-gradient(ellipse at 60% 6%, #d8e7ffcc, transparent 29%),
    radial-gradient(ellipse at 29% 44%, #d4eaff80, transparent 36%),
    linear-gradient(125deg, #f5f9ff, #eaf4ff 50%, #f5faff 76%, #ebf4ff);

  .auth-layout {
    flex: 1;
    display: grid;
    grid-template-columns: minmax(0, 620px) clamp(386px, 31.25%, 444px);
    align-items: center;
    justify-content: center;
    gap: clamp(28px, 21.25% - 190px, 152px);
  }
  .auth-intro { min-width: 0; }
  .auth-brand {
    display: inline-flex;
    align-items: center;
    gap: 8px;
    color: inherit;
    font-size: 22px;
    font-weight: 700;
    line-height: 1.2;
    vertical-align: top;
    .auth-logo { font-size: 44px; color: #496dfa; }
    small {
      padding: 3px 7px;
      border-radius: 4px;
      font-size: 12px;
      font-weight: 500;
      color: var(--auth-accent);
      background: #538aff26;
    }
  }
  .auth-copy { margin: 12px 0 24px; color: var(--auth-muted); font-size: 12px; line-height: 1.6; }
  .auth-separator { margin-inline: 3px; }
  .auth-features {
    display: grid;
    grid-template-columns: repeat(3, 1fr);
    gap: 10px;
    margin: 0;
    padding: 0;
    list-style: none;
    li {
      display: flex;
      align-items: center;
      gap: 12px;
      min-height: 78px;
      padding: 10px 16px;
      border: 1px solid var(--auth-panel);
      border-radius: 8px;
      background: #ffffff8c;
      box-shadow: 0 10px 28px #344d7510;
    }
    strong { display: block; font-size: 14px; line-height: 20px; }
    strong + span { display: block; margin-top: 9px; color: var(--auth-muted); font-size: 11px; line-height: 16px; }
  }
  .auth-feature-icon {
    flex: none;
    display: grid;
    place-items: center;
    width: 36px;
    height: 36px;
    border-radius: 8px;
    color: var(--auth-accent);
    background: #508aff21;
    svg { width: 18px; height: 18px; }
  }
  .auth-scene { display: block; width: 100%; height: auto; max-height: 53vh; object-fit: contain; margin-top: 16px; }
  .auth-panel {
    min-width: 0;
    padding: 23px 30px 21px;
    border: 1px solid var(--auth-panel);
    border-radius: 18px;
    background: var(--auth-panel);
    box-shadow: 0 20px 50px #31476b19;
    overflow-wrap: anywhere;
    > p { color: var(--auth-muted); font-size: 13px; line-height: 1.6; }
  }
  .auth-tools {
    display: flex;
    align-items: center;
    justify-content: flex-end;
    gap: 10px;
    margin-bottom: 36px;
  }
  .auth-tool {
    position: relative;
    display: flex;
    align-items: center;
    gap: 4px;
    min-width: 0;
    color: var(--auth-muted);
    > svg { position: absolute; z-index: 1; left: 9px; width: 12px; height: 12px; pointer-events: none; }
    .el-select { width: 100px; min-width: 0; }
    .el-select__wrapper {
      min-height: 26px;
      gap: 2px;
      padding: 2px 9px 2px 27px;
      font-size: 11px;
      background: var(--auth-tint);
      border-radius: 20px;
      box-shadow: 0 0 0 1px var(--auth-line) inset;
      &:hover { box-shadow: 0 0 0 1px var(--auth-accent) inset; }
    }
    .el-select__placeholder, .el-select__caret { color: inherit; font-size: inherit; }
  }
  .auth-heading {
    margin-bottom: 18px;
    h1 { margin: 0; font-size: 24px; font-weight: 700; line-height: 32px; }
    p { margin: 8px 0 0; color: var(--auth-muted); font-size: 12px; line-height: 18px; }
  }
  .el-form-item { margin-bottom: var(--auth-space); }
  .el-form-item .el-form-item__label { color: var(--auth-ink); font-weight: 500; margin-bottom: 6px; line-height: 20px; }
  /* 保留表单关联标签，输入后读屏仍可识别字段名称。 */
  .auth-compact .el-form-item__label, .auth-brand-name {
    position: absolute;
    width: 1px;
    height: 1px;
    clip-path: inset(50%);
    overflow: hidden;
    white-space: nowrap;
  }
  .el-input, .el-form-item__content { min-width: 0; }
  .el-input__wrapper {
    min-height: var(--auth-field);
    padding-inline: 15px;
    border-radius: 7px;
    box-shadow: 0 0 0 1px var(--auth-line) inset;
    &:hover { box-shadow: 0 0 0 1px var(--auth-muted) inset; }
  }
  .el-input__inner { color: var(--auth-ink); font-size: 14px; }
  .el-input__prefix, .el-input__suffix .el-icon { color: var(--auth-muted); }
  .el-checkbox { height: auto; min-height: 34px; color: var(--auth-muted); white-space: normal; }
  .el-checkbox__inner { border-color: var(--auth-muted); border-radius: 4px; }
  .el-checkbox__label { line-height: 1.5; }
  .captcha-row { display: flex; width: 100%; gap: 8px; }
  .captcha-button {
    /* 两种验证码均为 160 × 60。图片不参与行高计算，按钮与左侧输入框等高。 */
    position: relative;
    flex: 0 0 min(calc(var(--auth-field) * 8 / 3 + 2px), 42%);
    padding: 0;
    border: 1px solid var(--auth-line);
    border-radius: 7px;
    cursor: pointer;
    color: var(--auth-accent);
    background: var(--el-bg-color);
    img { position: absolute; inset: 0; width: 100%; height: 100%; border-radius: 6px; }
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
    min-height: 42px;
    padding: 8px 16px;
    border: 0;
    border-radius: 7px;
    font-size: 15px;
    font-weight: 600;
    color: #fff;
    background: linear-gradient(105deg, #226cff, #10c3f3);
    &:hover:not(:disabled) { filter: brightness(.94); }
    &:disabled { opacity: .65; }
  }
  .auth-submit { margin-top: 14px; }
  .auth-panel > .el-button.is-link { margin: 10px auto 0; display: flex; min-height: 40px; }
  .auth-links {
    display: flex;
    align-items: center;
    justify-content: center;
    flex-wrap: wrap;
    gap: 0 16px;
    margin-top: 12px;
    a, button { display: inline-flex; align-items: center; min-height: 34px; }
  }
  .auth-panel a, .el-button.is-link.el-button--primary { color: var(--auth-accent); }
  .privacy a { display: inline-flex; align-items: center; min-height: 24px; }
  .auth-divider {
    display: flex;
    align-items: center;
    gap: 10px;
    margin: 18px 0 6px;
    color: var(--auth-muted);
    font-size: 11px;
    line-height: 16px;
    &::before, &::after { content: ''; flex: 1; height: 1px; background: var(--auth-line); }
  }
  .login-options {
    margin: 0;
    justify-content: space-evenly;
    gap: 6px;
    svg { box-sizing: border-box; width: 34px; height: 34px; margin-inline-end: 8px; padding: 7px; border: 1px solid var(--auth-line); border-radius: 50%; color: var(--auth-accent); }
    .chat-icon { color: #05b567; }
    .register-option {
      position: relative;
      display: inline-flex;
      align-items: center;
      svg { position: absolute; pointer-events: none; }
      a { padding-inline-start: 42px; }
    }
  }
  .site-links a, .login-options a, .login-options .el-button.is-link {
    font-size: 12px;
    color: var(--auth-muted);
    &:hover { color: var(--auth-accent); }
  }
  .site-links a + a::before { content: ''; width: 1px; height: 14px; margin-inline-end: 16px; background: var(--auth-line); }
  .auth-panel a:hover, footer a:hover { text-decoration: underline; text-underline-offset: 3px; }
  footer {
    margin-top: 12px;
    font-size: 11px;
    line-height: 20px;
    color: var(--auth-muted);
    text-align: center;
    .site-links { margin: 0; }
  }
  :is(a, button):focus-visible, .el-checkbox:has(input:focus-visible) {
    outline: 2px solid var(--auth-accent);
    outline-offset: 3px;
    border-radius: 6px;
  }
  .el-input__wrapper.is-focus, .auth-tool .el-select__wrapper.is-focused { box-shadow: 0 0 0 2px var(--auth-accent) inset; }
}

html.dark .auth-page {
  --auth-ink: #ecf4ff;
  --auth-muted: #acc1e0;
  --auth-accent: #92baff;
  --auth-line: #405a81;
  --auth-panel: #15233c;
  --auth-tint: #1d3150;
  background:
    linear-gradient(var(--auth-grid) 1px, transparent 1px) center / 96px 96px,
    linear-gradient(90deg, var(--auth-grid) 1px, transparent 1px) center / 96px 96px,
    radial-gradient(ellipse at 23% 72%, #123964 0, transparent 52%),
    radial-gradient(ellipse at 88% 24%, #1b2851 0, transparent 46%), #091529;
  .auth-panel, .auth-features li { border-color: #304666; box-shadow: 0 24px 72px #01091942; }
  .auth-features li { background: #162b47b8; }
  .el-input__wrapper { background: #0e1c33; }
  .el-alert--error.is-light { color: #ffb5bc; background: #472733; }
  .el-alert--warning.is-light { color: #ffd194; background: #443325; }
  .auth-scene { filter: saturate(1.15) brightness(.94); }
}

body:has(.auth-page) .el-select__popper .el-select-dropdown__item { padding-inline: 16px; }

/* 以 1366 × 768 为桌面基准。只缩放内容，保留页面的自然滚动和下拉浮层的定位坐标。 */
.auth-page .auth-layout, .auth-page footer, body:has(.auth-page) .el-select__popper .el-select-dropdown {
  @supports (zoom: calc(100vh / 768px)) {
    --auth-scale: clamp(1, min(100vw / 1366px, 100vh / 768px), 2.8);
    zoom: var(--auth-scale);
  }
  @supports not (zoom: calc(100vh / 768px)) {
    @each $scale in 1.1, 1.2, 1.3, 1.4, 1.5, 1.65, 1.85, 2, 2.25, 2.5, 2.8 {
      @media (min-width: 1366px * $scale) and (min-height: 768px * $scale) { zoom: $scale; }
    }
  }
}

@media (max-width: 1110px) {
  .auth-page {
    .auth-features li { gap: 7px; padding-inline: 8px; }
    .auth-feature-icon { width: 28px; height: 28px; }
  }
}
@media (max-height: 675px) {
  .auth-page {
    padding-block: 16px 8px;
    .auth-panel { padding-block: 18px 12px; }
    .auth-tools { margin-bottom: 18px; }
    footer { margin-top: 6px; }
  }
}
@media (max-width: 899px) {
  .auth-page {
    --auth-field: 44px;
    padding: 20px 16px 12px;
    .auth-layout { display: flex; flex-direction: column; gap: 20px; width: min(100%, 436px); margin-inline: auto; }
    .auth-copy, .auth-features, .auth-scene { display: none; }
    .auth-panel { padding: 20px clamp(16px, 5vw, 32px) 14px; width: 100%; border-radius: 16px; }
    .auth-tools { margin-bottom: 16px; }
    .auth-tool .el-select__wrapper { min-height: 34px; }
    .auth-heading h1 { font-size: 22px; }
    .el-input__inner { font-size: 16px; }
    .el-checkbox, .auth-links a, .auth-panel .el-button.is-link, .privacy a { min-height: 44px; }
    .auth-links { margin-top: 6px; }
  }
}
</style>
