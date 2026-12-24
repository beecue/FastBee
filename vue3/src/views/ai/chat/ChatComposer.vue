<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue';
import { ArrowDown, Check, Close, Document, Plus, Top, VideoPause } from '@element-plus/icons-vue';
import { aiAccess, createAiApi, type Model } from '../../../api/ai';
import { useServices } from '../../../core/services';
import { composeMessage, messageLimit, readAttachment, textFormats, type Attachment } from './attachment';
import VoiceInput from './VoiceInput.vue';

const props = defineProps<{ busy: boolean; opening: boolean; active: boolean; panel: boolean }>();
const draft = defineModel<string>({ required: true });
const emit = defineEmits<{ send: [message: string, modelId?: string]; stop: []; interact: [] }>();
const s = useServices(), { t } = s, can = aiAccess(s), api = createAiApi(s.http);
const editor = ref<{ focus: () => void }>(), picker = ref<HTMLInputElement>();
const listening = ref(false), reading = ref(false), files = ref<Attachment[]>([]);
const message = computed(() => composeMessage(draft.value, files.value));
const disabled = computed(() => !props.active || props.busy || props.opening || !can('chat:add'));
const canSelect = computed(() => can('model:list'));
const choices = ref<Model[]>([]), selectedId = ref<string>(), loading = ref(false);
const selected = computed(() => choices.value.find(model =>
  selectedId.value ? selectedId.value === model.modelId : model.defaultModel));
const modelLabel = computed(() => selected.value?.code || t(selectedId.value ? 'copilot.unavailable' : 'ai.default'));
const accept = textFormats.map(ext => '.' + ext).join(',');
let readVersion = 0, catalogVersion = 0;

function focus() { editor.value?.focus?.(); }
defineExpose({ focus });

async function loadModels() {
  if (!canSelect.value || !props.active || loading.value) return;
  const version = ++catalogVersion;
  loading.value = true;
  try {
    const models = await api.model.list();
    if (version === catalogVersion && canSelect.value) choices.value = models.filter(model => model.enabled);
  } catch { /* 列表不可用时仍允许按原协议使用默认模型。 */ }
  finally { if (version === catalogVersion) loading.value = false; }
}
function selectModel(id: string) {
  if (disabled.value || !canSelect.value || (id && !choices.value.some(model => model.modelId === id))) return;
  selectedId.value = id || undefined;
  focus();
}

async function attach(event: Event) {
  const input = event.currentTarget as HTMLInputElement;
  const picked = Array.from(input.files ?? []);
  input.value = '';
  if (!picked.length || disabled.value || reading.value) return;
  const version = ++readVersion;
  reading.value = true;
  try {
    const next = [...files.value];
    for (const file of picked) {
      next.push(await readAttachment(file));
      if (version !== readVersion || disabled.value) return;
      if (composeMessage(draft.value, next).length > messageLimit) throw Error('copilot.tooLong');
    }
    files.value = next;
    focus();
  } catch (error) {
    if (version === readVersion) s.ui.warning(t(error instanceof Error ? error.message : 'copilot.fileEncoding'));
  } finally { if (version === readVersion) reading.value = false; }
}
function dictate(text: string) {
  if (disabled.value || !text.trim()) return;
  const next = draft.value + (draft.value && !/\s$/.test(draft.value) ? ' ' : '') + text.trim();
  if (composeMessage(next, files.value).length > messageLimit) return s.ui.warning(t('copilot.tooLong'));
  draft.value = next;
  focus();
}
function submit() {
  if (disabled.value || reading.value || listening.value || !message.value.trim()) return;
  if (message.value.length > messageLimit) return s.ui.warning(t('copilot.tooLong'));
  if (selectedId.value && (!canSelect.value || !selected.value)) return s.ui.warning(t('copilot.unavailable'));
  emit('send', message.value, selectedId.value);
  files.value = [];
}
function cancelPending() {
  readVersion++;
  catalogVersion++;
  reading.value = loading.value = false;
}
watch(() => props.active, active => {
  if (active) void loadModels();
  else cancelPending();
}, { immediate: true });
onBeforeUnmount(cancelPending);
</script>

<template>
  <div class="composer" :class="{ 'panel-editor': panel }" @focusin="emit('interact')">
    <div v-if="files.length" class="attachments">
      <div v-for="(file, i) in files" :key="i" class="attachment">
        <el-popover trigger="click" placement="top" :width="280">
          <template #reference>
            <button type="button" :title="file.name"><el-icon><Document /></el-icon><span>{{ file.name }}</span></button>
          </template>
          <small>{{ t('copilot.fileNotice') }}</small>
          <pre class="preview">{{ file.text }}</pre>
        </el-popover>
        <button type="button" :disabled="reading" :aria-label="t('copilot.removeFile') + ' ' + file.name" @click="files.splice(i,1)">
          <el-icon><Close /></el-icon>
        </button>
      </div>
    </div>
    <el-input ref="editor" v-model="draft" type="textarea" :autosize="{minRows:2,maxRows:6}" :maxlength="messageLimit"
      :disabled="opening" :placeholder="t('copilot.placeholder')" :aria-label="t('ai.placeholder')"
      @keydown.ctrl.enter.prevent="submit" />
    <div class="controls">
      <input ref="picker" class="file-picker" type="file" multiple hidden :accept="accept" @change="attach" />
      <button type="button" class="upload" :disabled="disabled || reading || listening"
        :aria-label="t('copilot.upload')" :title="t('copilot.fileHint')" @click="picker?.click()">
        <el-icon :class="{ 'is-loading': reading }"><Plus /></el-icon>
      </button>
      <div class="model">
        <el-dropdown v-if="canSelect" trigger="click" placement="top-end" :disabled="disabled"
          @visible-change="$event && loadModels()" @command="selectModel">
          <button type="button" class="model-trigger" :disabled="disabled" :title="modelLabel" :aria-label="t('copilot.select') + ' ' + modelLabel">
            <span>{{ modelLabel }}</span><el-icon><ArrowDown /></el-icon>
          </button>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item command="">
                <el-icon v-if="!selectedId"><Check /></el-icon>{{ t('ai.default') }}
              </el-dropdown-item>
              <el-dropdown-item v-for="model in choices" :key="model.modelId" :command="model.modelId">
                <el-icon v-if="model.modelId === selectedId"><Check /></el-icon>
                <span class="model-option">{{ model.code }} · {{ model.name }}</span>
              </el-dropdown-item>
              <el-dropdown-item v-if="!choices.length" disabled>{{ t(loading ? 'app.loading' : 'copilot.noModels') }}</el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
        <span v-else :title="t('copilot.defaultOnly')">{{ t('ai.default') }}</span>
      </div>
      <VoiceInput :disabled="disabled || reading" @text="dictate" @listening="listening = $event" />
      <el-button v-if="busy" circle type="primary" :icon="VideoPause" :title="t('ai.stop')" :aria-label="t('ai.stop')" @click="emit('stop')" />
      <el-button v-else circle type="primary" :icon="Top" :disabled="!message.trim() || disabled || listening || reading"
        :aria-label="t('ai.send')" :title="t('ai.send')" @click="submit" />
    </div>
  </div>
</template>

<style scoped>
.composer {
  width:100%; max-width:960px; margin:auto; padding:8px 12px 6px; border-radius:12px;
  border:1px solid var(--fb-border); background:var(--fb-surface); color:var(--fb-text);
}
.composer:focus-within { border-color:var(--fb-accent) }
.composer :deep(.el-textarea__inner) { box-shadow:none; padding:3px 0; resize:none; line-height:1.4; font-size:14px }
.controls { display:flex; gap:8px; align-items:center; padding-top:2px }
.panel-editor { padding:10px 12px 8px; border-radius:10px }
.panel-editor .controls { padding-top:8px; margin-inline:8px -8px }
.controls .el-button { flex:none; margin:0; padding:6px; width:32px; height:32px; min-height:32px; font-size:17px }
.controls .el-button.is-disabled {
  opacity:1; background:color-mix(in srgb, var(--fb-accent) 54%, var(--fb-surface)); color:var(--fb-surface); border:0;
}
.upload,.model-trigger,.attachment button {
  display:inline-flex; align-items:center; justify-content:center; color:inherit; gap:5px;
  border:0; background:none; padding:0; cursor:pointer;
}
.upload { width:32px; height:32px; color:var(--fb-muted); font-size:17px; flex:none }
button:not(:disabled):hover { color:var(--fb-accent) }
button:disabled { opacity:.55; cursor:not-allowed }
.model { min-width:0; margin-left:auto; font-size:13px }
.model .el-dropdown { max-width:100%; vertical-align:middle }
.model-trigger { color:var(--fb-text); min-width:0; font-size:13px; height:32px }
.model-trigger .el-icon { font-size:11px; color:var(--fb-muted) }
.model-trigger span,.attachment span { white-space:nowrap; overflow:hidden; text-overflow:ellipsis }
.model-option { max-width:min(320px,62vw); white-space:normal; overflow-wrap:anywhere }
.attachments { display:flex; margin-bottom:6px; gap:6px; overflow:auto; scrollbar-width:thin }
.attachment { display:flex; flex:none; max-width:100%; border:1px solid var(--fb-border); border-radius:8px; background:var(--fb-panel) }
.attachment button { min-width:0; padding:6px; font-size:12px }
.attachment button:last-child { flex:none }
.preview { max-height:32dvh; overflow:auto; white-space:pre-wrap; overflow-wrap:anywhere; margin-bottom:0 }
@media(max-width:1099px) {
  .panel-editor { padding:4px 8px }
  .panel-editor .controls { padding-top:0; margin-inline:0 }
}
</style>
