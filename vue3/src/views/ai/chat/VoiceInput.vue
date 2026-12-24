<script setup lang="ts">
import { computed, onBeforeUnmount, onDeactivated, ref, watch } from 'vue';
import { Microphone, VideoPause } from '@element-plus/icons-vue';
import { useServices } from '../../../core/services';

interface Recognition {
  lang: string;
  continuous: boolean;
  interimResults: boolean;
  onresult: (event: SpeechRecognitionEvent) => void;
  onerror: (event: SpeechRecognitionErrorEvent) => void;
  onend: () => void;
  start(): void;
  stop(): void;
  abort(): void;
}
type Recognizer = new () => Recognition;

const props = defineProps<{ disabled: boolean }>();
const emit = defineEmits<{ text: [value: string]; listening: [active: boolean] }>();
const s = useServices(), { t } = s;
const listening = ref(false), pending = ref(false);
const label = computed(() => t(listening.value ? 'copilot.voiceStop' : 'copilot.voice'));
let approved = false, version = 0;
let current: Recognition | undefined;

function finish() {
  current = undefined;
  if (listening.value) {
    listening.value = false;
    emit('listening', false);
  }
}

// 关闭面板、切换会话或离开页面时，废弃确认框和识别器尚未送达的回调。
function cancel() {
  version++;
  pending.value = false;
  const previous = current;
  finish();
  try { previous?.abort(); } catch { /* 浏览器可能已释放麦克风。 */ }
}
function report(reason: string) {
  if (['not-allowed', 'service-not-allowed', 'NotAllowedError', 'SecurityError'].includes(reason)) {
    s.ui.warning(t('copilot.voiceDenied'));
  } else if (['audio-capture', 'NotFoundError', 'NotSupportedError'].includes(reason)) {
    s.ui.warning(t('copilot.voiceUnavailable'));
  } else {
    s.ui.warning(t('copilot.voiceError'));
  }
}
async function toggle() {
  if (props.disabled || pending.value) return;
  if (current) {
    // 主动停止仍接收这一句的最终文字。主动撤销则丢弃识别结果。
    try { current.stop(); } catch { cancel(); }
    return;
  }
  const browser = window as Window & { SpeechRecognition?: Recognizer; webkitSpeechRecognition?: Recognizer };
  const Recognize = browser.SpeechRecognition ?? browser.webkitSpeechRecognition;
  if (!Recognize || browser.isSecureContext === false) {
    s.ui.warning(t('copilot.voiceUnavailable'));
    return;
  }
  if (!approved) {
    const attempt = ++version;
    pending.value = true;
    const accepted = await s.confirm(t('copilot.voiceConfirm')).catch(() => false);
    if (attempt !== version) return;
    pending.value = false;
    if (!accepted || props.disabled) return;
    approved = true;
  }
  try {
    const recognition = new Recognize();
    recognition.lang = s.preferences.language;
    recognition.continuous = false;
    recognition.interimResults = false;
    recognition.onresult = event => {
      if (current !== recognition) return;
      for (let i = event.resultIndex; i < event.results.length; i++) {
        const result = event.results[i];
        const text = result[0]?.transcript.trim();
        if (result.isFinal && text) emit('text', text);
      }
    };
    recognition.onerror = event => {
      if (current !== recognition) return;
      finish();
      report(event.error);
    };
    recognition.onend = () => { if (current === recognition) finish(); };
    current = recognition;
    listening.value = true;
    emit('listening', true);
    recognition.start();
  } catch (error) {
    cancel();
    report(error instanceof Error ? error.name : '');
  }
}
watch(() => props.disabled, disabled => { if (disabled) cancel(); }, { flush: 'sync' });
watch(() => s.user.epoch, () => { approved = false; cancel(); }, { flush: 'sync' });
onDeactivated(cancel);
onBeforeUnmount(cancel);
</script>

<template>
  <button type="button" class="voice-button" :disabled="disabled || pending" :aria-pressed="listening"
    :aria-label="label" :title="label" @click="toggle">
    <el-icon><VideoPause v-if="listening" /><Microphone v-else /></el-icon>
  </button>
</template>

<style scoped>
.voice-button {
  display:inline-grid; place-items:center; flex:none; width:32px; height:32px; padding:0;
  border:1px solid var(--fb-border); border-radius:50%; background:var(--fb-surface);
  color:var(--fb-text); font-size:15px; cursor:pointer;
}
.voice-button:not(:disabled):hover { color:var(--fb-accent); border-color:currentColor }
.voice-button[aria-pressed=true] { color:var(--el-color-danger); background:var(--el-color-danger-light-9); border-color:currentColor }
.voice-button:disabled { opacity:.5; cursor:not-allowed }
</style>
