<script setup lang="ts">
import { computed, onBeforeUnmount, reactive, ref, watch } from 'vue';
import { House, Setting, Switch } from '@element-plus/icons-vue';
import BrandMark from '../../components/BrandMark.vue';
import { useServices } from '../../core/services';
import { clock, useScreen, type Settings } from './screen';
import ScreenGrid from './indexs/index.vue';
import ScreenSettings from './setting.vue';

defineOptions({ name: 'BigScreen' });
const s = useServices(), t = s.t;
const { readings, paused, session } = useScreen();
const settings = reactive<Settings>({ isScale: true, sbtxSwiper: true, ssyjSwiper: true });
const open = ref(false), now = ref(new Date()), scale = ref(1);
const weekday = computed(() => now.value.toLocaleDateString(s.preferences.language, { weekday: 'long' }));
const language = computed(() => s.preferences.language === 'zh-CN' ? 'en-US' : 'zh-CN');
function resize() { scale.value = Math.min(window.innerWidth / 1920, window.innerHeight / 1080) || 1; }
let tick: ReturnType<typeof setInterval> | undefined;
function stop() {
  clearInterval(tick);
  window.removeEventListener('resize', resize);
  open.value = false;
}
watch(session, enabled => {
  if (!enabled) return stop();
  resize();
  window.addEventListener('resize', resize);
  now.value = new Date();
  tick = setInterval(() => { now.value = new Date(); }, 1000);
}, { flush: 'sync' });
onBeforeUnmount(stop);
</script>

<template>
  <main class="screen" :class="{ fit: settings.isScale }" @keydown.esc="open = false">
    <div v-if="session" class="canvas" :style="{ transform: settings.isScale ? 'translate(-50%, -50%) scale(' + scale + ')' : 'none' }">
      <header>
        <div class="screen-brand">
          <BrandMark />
          <div><strong>FastBee</strong><time>{{ clock(now) }} · {{ weekday }}</time></div>
        </div>
        <div class="screen-title">
          <h1>{{ t('screen.title') }}</h1>
          <div v-if="s.languageFeedback.value?.inline" role="status" class="language-feedback">
            {{ s.languageFeedback.value.message }}
          </div>
        </div>
        <nav :aria-label="t('screen.settings')">
          <button type="button" data-action="pause" :aria-pressed="paused" @click="paused = !paused">
            <i :class="{ paused }" />{{ t(paused ? 'screen.resume' : 'screen.pause') }}
          </button>
          <button type="button" data-action="language" :aria-label="t('app.language')" @click="s.setLanguage(language)">
            <Switch aria-hidden="true" />{{ language === 'en-US' ? 'English' : '中文' }}
          </button>
          <button v-if="s.languageSyncFailed.value" type="button" data-action="language-retry"
                  :title="s.languageFeedback.value?.message" :aria-label="t('app.retry') + ' · ' + t('app.language')"
                  @click="s.setLanguage(s.preferences.language)">{{ t('app.retry') }}</button>
          <button type="button" data-action="settings" :aria-expanded="open" @click="open = !open"><Setting aria-hidden="true" />{{ t('screen.settings') }}</button>
          <button type="button" data-action="home" @click="s.router.push('/index')"><House aria-hidden="true" />{{ t('app.home') }}</button>
        </nav>
        <ScreenSettings v-if="open" :settings="settings" @toggle="key => settings[key] = !settings[key]" @close="open = false" />
      </header>
      <ScreenGrid :readings="readings" :settings="settings" :paused="paused" />
    </div>
    <div v-else role="status">{{ t('app.loading') }}</div>
  </main>
</template>

<style scoped>
.screen {
  --base: #080f1c; --panel: #101827; --line: #27364a; --light: #eef4ff; --muted: #a3b5cc;
  --surface: #152237; --track: #26354c; --accent: #4c7dff;
  --blue: #82a8ff; --teal: #40d5ac; --amber: #f6c76b; --red: #ff8797;
  position: fixed; inset: 0; overflow: auto; background: var(--base); color: var(--light);
  font: 17px/1.4 "Microsoft YaHei UI", "PingFang SC", system-ui, sans-serif; font-variant-numeric: tabular-nums; color-scheme: dark;
}
.screen :deep(*) { box-sizing: border-box; scrollbar-color: #405574 transparent; scrollbar-width: thin; }
.screen :deep(button) {
  cursor: pointer; font: inherit; color: var(--light); background: var(--surface);
  padding: 8px 14px; border: 1px solid var(--line); border-radius: 6px;
}
.screen :deep(button:hover), .screen :deep(button:focus-visible) { color: white; border-color: var(--blue); background: #203659; }
.screen :deep(button:focus-visible) { outline: 2px solid var(--teal); }
.canvas { width: 1920px; height: 1080px; display: grid; grid-template-rows: 76px minmax(0,1fr); padding: 16px; gap: 14px; }
.fit { overflow: hidden; }
.fit .canvas { position: absolute; top: 50%; left: 50%; }
header { display: grid; align-items: center; grid-template-columns: 1fr auto 1fr; padding: 0 20px;
  background: #0c1422; border: 1px solid var(--line); border-radius: 8px; position: relative; z-index: 2; }
.screen-brand, nav { display: flex; align-items: center; gap: 14px; }
.screen-brand .brand-mark { font-size: 42px; color: var(--blue); }
.screen-brand strong { font-size: 21px; font-weight: 650; }
time { display: block; color: var(--muted); font-size: 15px; }
.screen-title { max-width: 660px; text-align: center; }
.language-feedback { margin-top: 3px; color: var(--amber); font-size: 16px; line-height: 1.3; }
h1 { font-size: 27px; font-weight: 650; margin: 0; color: var(--light); letter-spacing: .04em; }
nav { justify-content: flex-end; gap: 8px; font-size: 16px; }
.screen nav button { display: inline-flex; align-items: center; gap: 8px; color: #c6d4ed; background: transparent; }
.screen nav button:hover, .screen nav button[aria-expanded=true] { background: #192c4f; border-color: var(--accent); color: var(--light); }
nav svg { width: 18px; height: 18px; }
.screen nav button[data-action="language-retry"] { color: var(--amber); border-color: var(--amber); }
i { display: inline-block; width: 9px; height: 9px; border-radius: 50%; background: var(--teal); }
i.paused { background: var(--amber); }
</style>
