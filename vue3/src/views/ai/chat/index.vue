<script setup lang="ts">
import { computed, inject, nextTick, onActivated, onBeforeUnmount, onDeactivated, onMounted, ref, watch } from 'vue';
import {
  ArrowDown, ArrowLeft, ArrowRight, ArrowUp, Close, Connection, CopyDocument, Cpu, DataAnalysis,
  FullScreen, Hide, MagicStick, Operation, Plus, Refresh, Timer, Tools, View,
} from '@element-plus/icons-vue';
import { allowedRoute } from '../../../core/navigation';
import { chatChange } from '../../../core/chat-change';
import ChatComposer from './ChatComposer.vue';
import ChatHelp from './ChatHelp.vue';
import ChatHistory from './ChatHistory.vue';
import AssistantText from './AssistantText.vue';
import BrandMark from '../../../components/BrandMark.vue';
import { useServices } from '../../../core/services';
import { aiAccess, createAiApi, type Session } from '../../../api/ai';
import { requestId, sendStream, StreamFault } from '../../../core/ai-stream';

const props = withDefaults(defineProps<{ panel?: boolean; visible?: boolean }>(), { panel: false, visible: true });
const emit = defineEmits<{ close: []; expand: [] }>();
const change = inject(chatChange, undefined);
type Line = {
  role: 'user' | 'assistant'; content: string; status: string; errorCode?: string; createdAt?: string; raw?: boolean;
};
const s = useServices(), { t } = s, can = aiAccess(s), api = createAiApi(s.http);
const readable = computed(() => can('chat:add') && can('chatRecord:list') && can('chatRecord:query'));
const sessions = ref<Session[]>([]), page = ref(0), total = ref(0), loading = ref(false);
const lines = ref<Line[]>([]), draft = ref(''), session = ref<string>(), fault = ref('');
const log = ref<HTMLElement>(), busy = ref(false), opening = ref(false);
const folded = ref(false), historyFailed = ref(false);
const editorVersion = ref(0);
function interact() {
  historyOpen.value = false;
  initialPanel = false;
}
const editor = ref<{ focus: () => void }>();
const historyOpen = ref(false), quickOpen = ref(true);
const selectedTitle = ref('');
const shortcuts = [
  { icon: Connection, label: 'copilot.mqtt', question: 'consoleUi.connectQuestion' },
  { icon: Tools, label: 'copilot.offline', question: 'consoleUi.diagnoseQuestion' },
  { icon: Operation, label: 'copilot.protocol', question: 'copilot.protocolQuestion' },
  { icon: Cpu, label: 'copilot.model', question: 'copilot.modelQuestion' },
  { icon: DataAnalysis, label: 'copilot.analysis', question: 'copilot.analysisQuestion' },
];
const recordsPath = '/ai/chatRecord';
const recordsVisible = computed(() => readable.value && s.router.hasRoute('menu:' + recordsPath)
  && allowedRoute(s.router.resolve(recordsPath), s.user.roles, s.user.permissions));
const historyWidth = ref(272), container = ref<HTMLElement>();
function dismiss() {
  if (historyOpen.value) historyOpen.value = false;
  else if (props.panel) emit('close');
}
function setWidth(value: number) {
  const max = Math.min(480, (container.value?.clientWidth ?? 840) - 360);
  historyWidth.value = Math.max(224, Math.min(max, value));
}
function resize(event: PointerEvent) {
  if ((event.currentTarget as HTMLElement).hasPointerCapture(event.pointerId) && container.value) {
    setWidth(event.clientX - container.value.getBoundingClientRect().left);
  }
}

function suggest(question: string) {
  if (draft.value.trim() || busy.value || opening.value) return;
  draft.value = question;
  editor.value?.focus?.();
}
const active = ref(false);
let initialPanel = true;
let pendingSession: string | undefined;
let current: AbortController | undefined, version = 0, listVersion = 0;

async function history(more = false) {
  if (!active.value || !props.visible || !readable.value || (more && loading.value)) return;
  const before = version;
  const v = ++listVersion, next = more ? page.value + 1 : 1;
  historyFailed.value = false;
  loading.value = true;
  try {
    const result = await api.records(next);
    if (v !== listVersion || !readable.value) return;
    // 新会话可能使分页边界移动，按会话去重。
    const rows = more ? [...sessions.value, ...result.rows] : result.rows;
    sessions.value = [...new Map(rows.map(row => [row.sessionId, row])).values()];
    total.value = result.rows.length ? result.total : sessions.value.length;
    page.value = next;
    const selected = sessions.value.find(row => row.sessionId === session.value);
    if (selected) selectedTitle.value = selected.title;
    // 仅首次展开侧栏时恢复最近会话，异步结果不能覆盖用户已开始的新问题。
    if (props.panel && initialPanel) {
      initialPanel = false;
      const latest = sessions.value[0];
      if (latest && before === version && !draft.value && !lines.value.length && !historyOpen.value) {
        await open(latest.sessionId);
      }
    }
  } catch { if (v === listVersion) historyFailed.value = true; }
  finally { if (v === listVersion) loading.value = false; }
}

function scroll() {
  void nextTick(() => { if (log.value) log.value.scrollTop = log.value.scrollHeight; });
}

function stop() {
  version++;
  current?.abort();
  current = undefined;
  const last = lines.value.at(-1);
  if (busy.value && last?.role === 'assistant') {
    last.status = last.errorCode = 'CANCELLED';
  }
  busy.value = false;
  opening.value = false;
  pendingSession = undefined;
}

function reset() {
  stop();
  historyOpen.value = false;
  initialPanel = false;
  selectedTitle.value = '';
  editorVersion.value++;
  session.value = undefined;
  draft.value = '';
  fault.value = '';
  lines.value = [];
}

function messageTime(value: string) {
  return value.match(/\d{2}:\d{2}:\d{2}/)?.[0] ?? value;
}
function refreshCurrent() {
  void history();
  if (session.value) void open(session.value, true);
}

async function open(id: string, refresh = false) {
  if (!readable.value || !props.visible || !active.value) return;
  stop();
  initialPanel = historyOpen.value = false;
  opening.value = true;
  pendingSession = id;
  const v = version;
  try {
    const rows = await api.messages(id);
    if (v !== version || !readable.value) return;
    lines.value = rows.map(({role, content, status, errorCode, createdAt}) => ({role, content, status, errorCode, createdAt}));
    selectedTitle.value = sessions.value.find(row => row.sessionId === id)?.title ?? '';
    if (!refresh) {
      editorVersion.value++;
      draft.value = '';
    }
    fault.value = '';
    session.value = id;
    scroll();
  } catch { /* 只在全部读取成功后切换会话 */ }
  finally {
    if (v === version) {
      pendingSession = undefined;
      opening.value = false;
    }
  }
}

async function send(message = draft.value, modelId?: string) {
  if (!active.value || !props.visible || !can('chat:add') || busy.value || opening.value || !message.trim()) return;
  const v = ++version, controller = new AbortController();
  const ask = { message, modelId, sessionId: session.value, requestId: requestId() };
  initialPanel = historyOpen.value = false;
  if (!session.value) selectedTitle.value = ask.message.slice(0, 60);
  current = controller;
  busy.value = true;
  fault.value = draft.value = '';
  lines.value.push({role:'user', content:ask.message, status:''}, {role:'assistant',content:'',status:'RUNNING'});
  const reply = lines.value.at(-1)!;
  scroll();
  try {
    await sendStream(s, ask, {
      start(id) { if (v === version) session.value = id; },
      delta(text) {
        if (v !== version) return;
        const el = log.value, nearBottom = !el || el.scrollHeight - el.clientHeight - el.scrollTop < 96;
        reply.content += text;
        if (nearBottom) scroll();
      },
    }, controller.signal);
    if (v === version) {
      const el = log.value, nearBottom = !el || el.scrollHeight - el.clientHeight - el.scrollTop < 96;
      reply.status = 'SUCCESS';
      if (nearBottom) scroll();
    }
  } catch (error) {
    if (v !== version) return;
    const failure = error instanceof StreamFault ? error : new StreamFault();
    reply.status = failure.status;
    reply.errorCode = failure.code;
    fault.value = failure.message || t(failure.code === 'UNKNOWN' ? 'ai.interrupted' : 'ai.errors.' + failure.code);
  } finally {
    if (v === version) {
      current = undefined;
      busy.value = false;
      reply.createdAt = new Date().toLocaleTimeString('en-GB');
      if (change && session.value) change.value = { sessionId: session.value };
      else void history();
    }
  }
}

async function copy(text: string) {
  try {
    await navigator.clipboard.writeText(text);
    s.ui.success(t('copilot.copied'));
  } catch { s.ui.warning(t('copilot.copyFailed')); }
}

function suspend() {
  stop();
  listVersion++;
  loading.value = historyOpen.value = false;
}
function clear() {
  reset();
  listVersion++;
  loading.value = false;
  initialPanel = quickOpen.value = true;
  historyFailed.value = folded.value = false;
  sessions.value = [];
  total.value = page.value = 0;
}
function activate() {
  if (active.value) return;
  active.value = true;
  if (props.panel && props.visible) container.value?.focus?.({ preventScroll: true });
  void history();
}
function deactivate() {
  active.value = false;
  clear();
}
if (change) watch(change, event => {
  if (event?.removed) {
    if (event.sessionId === session.value) reset();
    else if (event.sessionId === pendingSession) stop();
    sessions.value = sessions.value.filter(row => row.sessionId !== event.sessionId);
  }
  void history();
});
watch(() => props.visible, visible => {
  if (visible) {
    void history();
    void nextTick(() => container.value?.focus?.({ preventScroll: true }));
  } else suspend();
}, { flush: 'sync' });
watch(() => [s.user.epoch,s.user.token,s.user.needChangePwd,s.user.permissions.join('|')], clear, {flush:'sync'});
onBeforeUnmount(deactivate);
onDeactivated(deactivate);
onActivated(activate);
onMounted(activate);
</script>

<template>
  <div v-if="can('chat:add')" :class="panel ? 'panel-chat' : 'page-grid chat-page'">
    <header v-if="!panel" class="page-heading">
      <div>
        <h1>{{ t('consoleUi.chat') }}</h1>
        <p>{{ t('ai.intro') }}</p>
      </div>
    </header>
    <header v-else class="panel-heading">
      <span class="mark"><el-icon><MagicStick /></el-icon></span>
      <strong>{{ t('copilot.brand') }}</strong>
      <ChatHelp />
      <button type="button" :title="t('copilot.expand')" :aria-label="t('copilot.expand')" @click="emit('expand')">
        <el-icon><FullScreen /></el-icon>
      </button>
      <button type="button" :title="t('app.close')" :aria-label="t('app.close')" @click="emit('close')">
        <el-icon><Close /></el-icon>
      </button>
    </header>
    <section ref="container" class="chat-body" :tabindex="panel ? -1 : undefined" :class="{ 'with-history': !panel && readable }"
      :style="{ '--history-width': folded ? '56px' : historyWidth + 'px' }" @keydown.esc="dismiss">
      <aside v-if="!panel && readable" class="history" :class="{ folded }">
        <div class="chat-tools">
          <el-button :type="folded ? 'default' : 'primary'" plain :icon="Plus" :aria-label="t('consoleUi.newChat')"
            :title="folded ? t('consoleUi.newChat') : undefined" @click="reset">
            <template v-if="!folded" #default>{{ t('consoleUi.newChat') }}</template>
          </el-button>
          <el-button v-if="!folded" :icon="Refresh" :loading="loading" :title="t('app.refresh')" :aria-label="t('app.refresh')" @click="history()" />
          <el-button :icon="folded ? ArrowRight : ArrowLeft" :aria-label="t('consoleUi.historyToggle')" :title="t('consoleUi.historyToggle')"
            :aria-expanded="!folded" @click="folded = !folded" />
        </div>
        <div v-if="!folded" class="history-links">
          <ChatHelp />
          <RouterLink v-if="recordsVisible" :to="recordsPath"><el-icon><View /></el-icon>{{ t('copilot.records') }}</RouterLink>
        </div>
        <ChatHistory v-show="!folded" :rows="sessions" :session="session" :loading="loading" :failed="historyFailed" :total="total"
          @select="open" @more="history(true)" @retry="history()" />
        <div v-if="!folded" role="separator" tabindex="0" class="resizer" aria-orientation="vertical" :aria-label="t('copilot.resize')"
          aria-valuemin="224" aria-valuemax="480" :aria-valuenow="historyWidth"
          @pointerdown.prevent="($event.currentTarget as HTMLElement).setPointerCapture($event.pointerId)" @pointermove="resize"
          @keydown.left.prevent="setWidth(historyWidth - 16)" @keydown.right.prevent="setWidth(historyWidth + 16)"
          @dblclick="setWidth(272)" />
      </aside>
      <div class="conversation">
        <template v-if="panel">
          <div class="quick">
            <button type="button" class="quick-header" :aria-expanded="quickOpen" @click="quickOpen = !quickOpen">
              {{ t('copilot.quick') }}<el-icon><ArrowUp v-if="!quickOpen" /><ArrowDown v-else /></el-icon>
            </button>
            <div v-if="quickOpen" class="prompts">
              <button v-for="item in shortcuts" :key="item.label" type="button" :title="t(item.question)"
                :disabled="busy || opening || !!draft.trim()" @click="suggest(t(item.question))">
                <el-icon><component :is="item.icon" /></el-icon>{{ t(item.label) }}
              </button>
            </div>
          </div>
          <div class="current-chat">
            <strong>{{ t('copilot.current') }}</strong>
            <span :title="selectedTitle">{{ selectedTitle || t('ai.newChat') }}</span>
            <button v-if="readable" type="button" :aria-label="t('app.refresh')" :title="t('app.refresh')"
              :disabled="loading || opening || busy" @click="refreshCurrent">
              <el-icon :class="{ 'is-loading': loading }"><Refresh /></el-icon>
            </button>
            <button type="button" :aria-label="t('ai.newChat')" :title="t('ai.newChat')" @click="reset">
              <el-icon><Plus /></el-icon>
            </button>
            <button v-if="readable" type="button" :aria-label="t('ai.recent')" :title="t('ai.recent')"
              :aria-expanded="historyOpen" @click="historyOpen = !historyOpen"><el-icon><Timer /></el-icon></button>
          </div>
        </template>
        <div v-else class="chat-tools inline-tools" :class="{ compact: readable }">
          <el-button v-if="readable" :icon="Timer" :aria-expanded="historyOpen"
            @click="historyOpen = !historyOpen">{{ t('ai.recent') }}</el-button>
          <el-button type="primary" plain :icon="Plus" @click="reset">{{ t('ai.newChat') }}</el-button>
          <ChatHelp compact />
        </div>
        <div class="log-area">
          <div v-if="historyOpen && readable" class="history-popup">
            <div class="current-chat">
              <strong>{{ t('ai.recent') }}</strong>
              <span />
              <button type="button" :aria-label="t('app.refresh')" :disabled="loading" @click="history()"><el-icon><Refresh /></el-icon></button>
              <button type="button" :aria-label="t('app.close')" @click="historyOpen = false"><el-icon><Close /></el-icon></button>
            </div>
            <ChatHistory :rows="sessions" :session="session" :loading="loading" :failed="historyFailed" :total="total"
              @select="open" @more="history(true)" @retry="history()" />
          </div>
          <div ref="log" class="transcript" role="log" aria-live="polite" :aria-busy="busy || opening">
            <div v-if="!lines.length" class="greeting">
              <h2><span class="mark"><BrandMark /></span>{{ t(opening ? 'ai.loading' : 'ai.title') }}</h2>
              <div v-if="!opening && !panel" class="suggestions">
                <button type="button" :disabled="!!draft.trim()" @click="suggest(t('consoleUi.connectQuestion'))">
                  <el-icon><Connection /></el-icon>{{ t('consoleUi.connect') }}
                </button>
                <button type="button" :disabled="!!draft.trim()" @click="suggest(t('consoleUi.diagnoseQuestion'))">
                  <el-icon><Tools /></el-icon>{{ t('consoleUi.diagnose') }}
                </button>
              </div>
            </div>
            <article v-for="(line,i) in lines" :key="i" :class="line.role" :aria-label="t(line.role==='user' ? 'ai.me' : 'ai.title')">
              <AssistantText v-if="line.role === 'assistant' && line.content && line.status === 'SUCCESS' && !line.raw" :text="line.content" />
              <div v-else-if="line.content" class="bubble">{{ line.content }}</div>
              <small v-if="line.role==='assistant' && line.status!=='SUCCESS'">{{ t('ai.status.' + line.status) }}</small>
              <div v-if="line.role === 'assistant' && line.content && line.status === 'SUCCESS'" class="reply-tools">
                <button type="button" :aria-label="t('copilot.copy')" :title="t('copilot.copy')" @click="copy(line.content)">
                  <el-icon><CopyDocument /></el-icon>
                </button>
                <button type="button" :aria-label="t(line.raw ? 'copilot.formatted' : 'copilot.raw')"
                  :title="t(line.raw ? 'copilot.formatted' : 'copilot.raw')" @click="line.raw = !line.raw">
                  <el-icon><Hide v-if="line.raw" /><View v-else /></el-icon>
                </button>
                <time v-if="line.createdAt" :title="line.createdAt">{{ messageTime(line.createdAt) }}</time>
              </div>
            </article>
          </div>
        </div>
        <footer>
          <el-alert v-if="fault" :title="fault" type="warning" @close="fault=''" />
          <ChatComposer :key="editorVersion" ref="editor" v-model="draft" :panel="panel"
            :active="visible && active" :busy="busy" :opening="opening" @interact="interact" @send="send" @stop="stop" />
        </footer>
      </div>
    </section>
  </div>
  <el-result v-else icon="warning" :title="t('request.forbidden')" />
</template>

<style scoped>
.chat-page {
  height:calc(100dvh - var(--header-height) - var(--tags-height) - 2 * var(--gutter) - 22px - var(--copilot-height, 0px));
  min-height:430px; grid-template-rows:auto minmax(0,1fr); container:chat / inline-size;
}
.chat-body {
  display:grid; min-height:0; grid-template-columns:minmax(0,1fr); grid-template-rows:minmax(0,1fr);
  border:1px solid var(--fb-border); border-radius:12px; overflow:hidden; background:var(--fb-surface);
}
.with-history { grid-template-columns:min(var(--history-width),100% - 360px) minmax(0,1fr) }
.history {
  min-height:0; padding:10px 12px; background:var(--fb-panel); border-right:1px solid var(--fb-border);
  display:flex; flex-direction:column; position:relative; min-width:0;
}
:where(button:not(.el-button)) {
  color:var(--fb-muted); display:inline-flex; align-items:center; justify-content:center; gap:6px;
  border:0; padding:0; background:transparent; cursor:pointer; min-height:28px; min-width:28px;
}
button:not(.el-button):disabled { opacity:.6; cursor:not-allowed }
button:not(.el-button):not(:disabled):hover,.history-links a:hover,button[aria-expanded=true]:not(.quick-header) { color:var(--fb-accent) }
.chat-tools,h2,.suggestions,.reply-tools,.history-links,.history-links a,.panel-heading,.current-chat {
  display:flex; align-items:center; gap:8px;
}
.chat-tools .el-button + .el-button { margin:0 }
.chat-tools .el-button { padding:8px; width:32px }
.chat-tools .el-button:first-child { flex:1; font-size:14px; font-weight:600; min-width:0 }
.history.folded { padding:12px 0 }
.history.folded .chat-tools { flex-direction:column }
.history.folded .chat-tools .el-button {
  flex:none; height:32px; padding:0; font-size:16px; border-radius:8px;
  background:var(--fb-surface); color:var(--fb-muted); border-color:var(--fb-border);
}
.history.folded .el-button:is(:hover,:focus-visible) { color:var(--fb-accent); border-color:var(--fb-accent) }
.history-links { gap:12px; padding:10px 2px; border-bottom:1px solid var(--fb-border); flex-wrap:wrap }
.history-links a { color:var(--fb-ink); font-size:12px; gap:6px }
.resizer { position:absolute; width:12px; height:100%; right:-6px; top:0; z-index:2; cursor:col-resize; touch-action:none }
.resizer:focus-visible { outline:2px solid var(--fb-accent); outline-offset:-2px }
.inline-tools { padding:10px 14px }
.inline-tools .el-button { width:auto }
.inline-tools .el-button:first-child { flex:none; font-weight:400 }
.inline-tools.compact { display:none }
.conversation { display:flex; flex-direction:column; min-height:0; min-width:0; container:conversation / inline-size }
.log-area { flex:1; min-height:0; position:relative }
.history-popup {
  position:absolute; z-index:3; inset:0 0 0 auto; width:min(100%,340px); padding:0 12px; display:flex; flex-direction:column;
  background:var(--fb-panel); border:1px solid var(--fb-border); border-radius:8px; box-shadow:var(--fb-shadow);
}
.transcript { height:100%; overflow:auto; overscroll-behavior:contain; scrollbar-width:thin; padding-inline:56px }
.greeting { min-height:100%; display:flex; flex-direction:column; align-items:center; justify-content:center; gap:12px }
h2 { font-size:18px; margin:0; gap:10px }
.mark {
  display:grid; place-items:center; color:var(--fb-accent); background:var(--el-color-primary-light-9);
  border-radius:8px; width:32px; height:32px; flex:none;
}
.brand-mark { font-size:21px }
.suggestions { justify-content:center; flex-wrap:wrap; gap:24px }
.suggestions button { font-weight:600; font-size:12px; gap:8px }
small,time { color:var(--fb-muted); line-height:1.55; font-size:12px }
article { margin:28px auto; max-width:960px; display:flex; flex-direction:column; gap:6px; align-items:flex-start }
.bubble { white-space:pre-wrap; overflow-wrap:anywhere; line-height:1.8; max-width:100% }
.user { align-items:flex-end }
.user .bubble { background:var(--el-color-primary-light-9); border-radius:22px; padding:12px 20px; max-width:90% }
.reply-tools { margin-left:-6px; gap:6px }
footer { display:grid; gap:8px; padding:8px 56px 12px; max-height:60%; overflow:auto; grid-template-columns:minmax(0,1fr) }
footer .el-alert { width:100%; max-width:960px; margin:auto }
.panel-chat { height:100%; display:grid; grid-template-rows:auto minmax(0,1fr); color:var(--fb-text) }
.panel-heading { padding:10px 16px; border-bottom:1px solid var(--fb-border); gap:8px }
.panel-heading strong { margin-right:auto; font-size:16px }
.panel-heading .mark { border:1px solid var(--el-color-primary-light-8) }
.panel-chat .chat-body { border:0; border-radius:0; outline:none }
.quick { padding:10px 16px 0 }
.quick-header { justify-content:space-between; padding-right:8px; color:var(--fb-text); font-size:12px; font-weight:600; width:100% }
.quick-header .el-icon { color:var(--fb-muted) }
.prompts { display:flex; gap:6px; padding:4px 0; overflow:auto; scrollbar-width:thin }
.prompts button {
  flex:1 0 auto; color:var(--fb-text); border:1px solid var(--fb-border); border-radius:5px; padding:0 6px;
  font-size:12px; height:32px;
}
.prompts button:not(:disabled):hover { border-color:var(--fb-accent) }
.prompts .el-icon { color:var(--fb-accent); font-size:14px }
.current-chat { border-bottom:1px solid var(--fb-border); gap:6px; margin:0 16px; min-height:40px; font-size:12px }
.current-chat span { flex:1; white-space:nowrap; overflow:hidden; text-overflow:ellipsis; color:var(--fb-muted) }
.current-chat button { font-size:14px }
.history-popup .current-chat { margin:0 }
.panel-chat .transcript { margin-inline:16px; padding-inline:12px }
.panel-chat .greeting h2 { font-size:16px }
.panel-chat footer { padding:8px 16px 14px }
.panel-chat article { margin-block:24px }
.panel-chat article:first-child { margin-top:4px }
.panel-chat article:last-child { margin-bottom:8px }
@container chat (width > 620px) {
  .history-popup { display:none }
}
@container chat (max-width:620px) {
  .with-history { grid-template-columns:minmax(0,1fr) }
  .history { display:none }
  .inline-tools.compact { display:flex }
  .history-popup { inset:0 auto 0 0 }
}
@container conversation (max-width:710px) {
  .transcript,footer { padding-inline:16px }
  .suggestions { gap:18px }
}
@container conversation (max-width:450px) {
  .prompts button { gap:4px; padding-inline:3px }
  .prompts .el-icon { display:none }
}
@container conversation (max-width:410px) {
  .transcript,footer,.panel-chat footer,.quick { padding-inline:10px }
  .panel-chat .transcript { margin-inline:0 }
  .current-chat { margin-inline:10px }
  .suggestions { gap:10px }
}
@container conversation (max-width:340px) {
  .prompts { gap:3px }
  .prompts button { padding-inline:2px; font-size:11px }
  .inline-tools { padding-inline:6px; gap:4px }
  .inline-tools .el-button { padding-inline:6px; font-size:12px }
  .inline-tools :deep(.el-button .el-icon) { display:none }
  .inline-tools :deep(.el-button span) { margin:0 }
}
@media(max-width:1099px) {
  .panel-heading { padding:6px 12px }
  .quick { padding-top:0 }
  .panel-chat .log-area { min-height:76px }
  .panel-chat footer { padding-block:4px 8px }
  .current-chat { min-height:32px }
}
@media(max-width:1099px) and (max-height:680px) {
  .panel-chat { overflow:auto; grid-template-rows:auto minmax(290px,1fr) }
}
</style>
