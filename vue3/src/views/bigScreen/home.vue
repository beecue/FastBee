<script setup lang="ts">
import { computed, onBeforeUnmount, reactive, ref, watch } from 'vue';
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
        <div class="brand">
          <svg width="42" height="42" viewBox="0 0 42 42" aria-hidden="true">
            <path d="M21 2 38 12v18L21 40 4 30V12Z" fill="#325ed8"/>
            <path d="M12 17 21 12l9 5m-18 9 9 5 9-5m-9-3v8" stroke="white" stroke-width="2.6" fill="none"/>
            <circle cx="21" cy="21" r="3.5" fill="#83f5d4"/>
          </svg>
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
            {{ language === 'en-US' ? 'English' : '中文' }}
          </button>
          <button v-if="s.languageSyncFailed.value" type="button" data-action="language-retry"
                  :title="s.languageFeedback.value?.message" :aria-label="t('app.retry') + ' · ' + t('app.language')"
                  @click="s.setLanguage(s.preferences.language)">{{ t('app.retry') }}</button>
          <button type="button" data-action="settings" :aria-expanded="open" @click="open = !open">{{ t('screen.settings') }}</button>
          <button type="button" data-action="home" @click="s.router.push('/index')">{{ t('app.home') }}</button>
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
  --blue: #82a8ff; --teal: #40d5ac; --amber: #f6c76b; --red: #ff8797;
  position: fixed; inset: 0; overflow: auto; background: var(--base); color: var(--light);
  font: 17px/1.4 system-ui, sans-serif; font-variant-numeric: tabular-nums; color-scheme: dark;
}
.screen :deep(*) { box-sizing: border-box; }
.screen :deep(button) {
  cursor: pointer; font: inherit; color: var(--light); background: #18263b;
  padding: 8px 14px; border: 1px solid #334663; border-radius: 7px;
}
.screen :deep(button:hover), .screen :deep(button:focus-visible) { color: white; border-color: var(--blue); background: #203659; }
.screen :deep(button:focus-visible) { outline: 2px solid var(--teal); }
.canvas { width: 1920px; height: 1080px; display: grid; grid-template-rows: 92px minmax(0,1fr); }
.fit { overflow: hidden; }
.fit .canvas { position: absolute; top: 50%; left: 50%; }
header { display: grid; align-items: center; grid-template-columns: 1fr auto 1fr; padding: 0 26px; background: #0c1422; border-bottom: 1px solid var(--line); position: relative; z-index: 2; }
.brand, nav { display: flex; align-items: center; gap: 14px; }
.brand strong { font-size: 23px; letter-spacing: .02em; }
time { display: block; color: var(--muted); font-size: 16px; }
.screen-title { max-width: 660px; text-align: center; }
.language-feedback { margin-top: 3px; color: var(--amber); font-size: 16px; line-height: 1.3; }
h1 { font-size: 29px; font-weight: 650; margin: 0; color: var(--light); letter-spacing: .04em; }
nav { justify-content: flex-end; gap: 10px; }
nav button[data-action="language-retry"] { color: var(--amber); border-color: var(--amber); }
i { display: inline-block; width: 9px; height: 9px; margin-right: 10px; border-radius: 50%; background: var(--teal); }
i.paused { background: var(--amber); }
</style>
