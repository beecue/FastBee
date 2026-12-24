<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onDeactivated, onMounted, ref, watch } from 'vue';
import { ChatDotRound, Plus, Position, VideoPause } from '@element-plus/icons-vue';
import { useServices } from '../../../core/services';
import { aiAccess, createAiApi, type Session } from '../../../api/ai';
import { requestId, sendStream, StreamFault } from '../../../core/ai-stream';

type Line = {role:'user'|'assistant'; content:string; status:string; errorCode?:string};
const s = useServices(), { t } = s, can = aiAccess(s), api = createAiApi(s.http);
const readable = computed(() => can('chatRecord:list') && can('chatRecord:query'));
const sessions = ref<Session[]>([]), page = ref(0), total = ref(0), loading = ref(false);
const lines = ref<Line[]>([]), draft = ref(''), session = ref<string>(), fault = ref('');
const log = ref<HTMLElement>(), busy = ref(false), opening = ref(false);
let current: AbortController | undefined, version = 0, listVersion = 0;

async function history(more = false) {
  if (!readable.value) return;
  const v = ++listVersion, next = more ? page.value + 1 : 1;
  loading.value = true;
  try {
    const result = await api.records(next);
    if (v !== listVersion || !readable.value) return;
    sessions.value = more ? [...sessions.value, ...result.rows] : result.rows;
    total.value = result.total;
    page.value = next;
  } catch { /* 统一请求层提示 */ }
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
}

function reset() {
  stop();
  session.value = undefined;
  draft.value = '';
  fault.value = '';
  lines.value = [];
}

async function open(id: string) {
  if (!readable.value) return;
  reset();
  opening.value = true;
  const v = version;
  try {
    const rows = await api.messages(id);
    if (v !== version || !readable.value) return;
    lines.value = rows.map(row => ({role:row.role, content:row.content, status:row.status, errorCode:row.errorCode}));
    session.value = id;
    scroll();
  } catch { /* 只在全部读取成功后切换会话 */ }
  finally { if (v === version) opening.value = false; }
}

async function send() {
  if (!can('chat:add') || busy.value || opening.value || !draft.value.trim()) return;
  const v = ++version, controller = new AbortController();
  const ask = {message:draft.value, sessionId:session.value, requestId:requestId()};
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
    if (v === version) reply.status = 'SUCCESS';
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
      void history();
    }
  }
}

function clear() {
  reset();
  listVersion++;
  sessions.value = [];
  loading.value = false;
  total.value = page.value = 0;
}
watch(() => [s.user.epoch,s.user.token,s.user.needChangePwd,s.user.permissions.join('|')], clear, {flush:'sync'});
onBeforeUnmount(clear);
onDeactivated(clear);
onMounted(() => void history());
</script>

<template>
  <section v-if="can('chat:add')" class="assistant" :class="{ 'with-history': readable }">
    <aside v-if="readable">
      <strong>{{ t('ai.recent') }}</strong>
      <nav :aria-label="t('ai.recent')">
        <button v-for="row in sessions" :key="row.sessionId" type="button"
          :aria-current="session===row.sessionId" :title="row.title" @click="open(row.sessionId)">
          {{ row.title }}
        </button>
        <small v-if="!sessions.length">{{ t(loading ? 'ai.loading' : 'ai.askFirst') }}</small>
        <el-button v-if="sessions.length < total" link :loading="loading" @click="history(true)">{{ t('ai.more') }}</el-button>
      </nav>
    </aside>
    <div class="conversation">
      <header>
        <h2><el-icon><ChatDotRound /></el-icon>{{ t('ai.title') }}</h2>
        <el-button :icon="Plus" @click="reset">{{ t('ai.newChat') }}</el-button>
      </header>
      <div ref="log" class="transcript" role="log" aria-live="polite" :aria-busy="busy">
        <div v-if="!lines.length" class="greeting">
          <h3>{{ t(opening ? 'ai.loading' : 'ai.welcome') }}</h3>
          <p>{{ t('ai.intro') }}</p>
        </div>
        <article v-for="(line,i) in lines" :key="i" :class="line.role">
          <small>{{ t(line.role==='user' ? 'ai.me' : 'ai.title') }}</small>
          <div v-if="line.content" class="bubble">{{ line.content }}</div>
          <small v-if="line.role==='assistant' && line.status!=='SUCCESS'">{{ t('ai.status.' + line.status) }}</small>
        </article>
      </div>
      <footer>
        <el-alert v-if="fault" :title="fault" type="warning" @close="fault=''" />
        <el-input v-model="draft" type="textarea" :autosize="{minRows:2,maxRows:6}" :maxlength="16000"
          :disabled="opening" :placeholder="t('ai.placeholder')" :aria-label="t('ai.placeholder')" @keydown.ctrl.enter.prevent="send" />
        <div class="controls">
          <small>{{ t('ai.caution') }}</small>
          <el-button v-if="busy" :icon="VideoPause" @click="stop">{{ t('ai.stop') }}</el-button>
          <el-button v-else type="primary" :icon="Position" :disabled="!draft.trim() || opening" @click="send">{{ t('ai.send') }}</el-button>
        </div>
      </footer>
    </div>
  </section>
  <el-result v-else icon="warning" :title="t('request.forbidden')" />
</template>

<style scoped>
.assistant {display:grid; height:calc(100dvh - 156px); min-height:410px; background:var(--el-bg-color); border:1px solid var(--el-border-color-lighter); border-radius:12px; overflow:hidden}
.with-history {grid-template-columns:clamp(180px,20vw,280px) minmax(0,1fr)}
aside {padding:20px 14px; overflow:auto; background:var(--el-fill-color-lighter); border-right:1px solid var(--el-border-color-lighter)}
nav {display:grid; margin-top:16px; gap:6px}
nav button {min-width:0; font:inherit; color:inherit; cursor:pointer; background:transparent; border:none; padding:11px; border-radius:7px; text-overflow:ellipsis; overflow:hidden; white-space:nowrap; text-align:left}
nav button:hover,nav button[aria-current=true] {background:var(--el-color-primary-light-9); color:var(--el-color-primary)}
.conversation {display:grid; grid-template-rows:auto minmax(0,1fr) auto; min-height:0; min-width:0}
header,.controls,h2 {display:flex; align-items:center; justify-content:space-between; gap:10px}
header {padding:14px 20px; border-bottom:1px solid var(--el-border-color-lighter)}
h2 {font-size:17px; margin:0}
h2 .el-icon {color:var(--el-color-primary)}
.transcript {overflow-y:auto; padding:0 clamp(16px,5vw,90px)}
.greeting {margin:clamp(40px,12vh,110px) auto 10px; max-width:480px; text-align:center; line-height:1.7}
h3 {font-size:clamp(20px,2.5vw,30px); margin:0}
small,.greeting p {color:var(--el-text-color-secondary); line-height:1.55}
article {margin:20px auto; max-width:850px; display:flex; flex-direction:column; gap:6px; align-items:flex-start}
.bubble {padding:12px 16px; border-radius:4px 14px 14px; white-space:pre-wrap; overflow-wrap:anywhere; line-height:1.75; max-width:94%; background:var(--el-fill-color-light)}
.user {align-items:flex-end}
.user .bubble {background:var(--el-color-primary-light-9); border-radius:14px 4px 14px 14px}
footer {display:grid; gap:10px; padding:12px clamp(14px,4vw,56px) 18px}
@media(max-width:760px) {
  .assistant {height:calc(100dvh - 125px)}
  .with-history {grid-template-columns:100%; grid-template-rows:auto minmax(0,1fr)}
  aside {padding:5px 10px}
  aside strong {display:none}
  nav {display:flex; margin:0; overflow-x:auto; align-items:center}
  nav button {flex:none; max-width:180px}
  header {padding:10px}
}
</style>
