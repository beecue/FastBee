<script setup lang="ts">
import { inject, onBeforeUnmount, onDeactivated, onMounted, ref, watch } from 'vue';
import { aiAccess, createAiApi, states, type Entry, type Session } from '../../../api/ai';
import { useServices } from '../../../core/services';
import { chatChange } from '../../../core/chat-change';

const change = inject(chatChange, undefined);
const s = useServices(), {t} = s, api = createAiApi(s.http), can = aiAccess(s);
const title = ref(''), status = ref(''), page = ref(1), total = ref(0);
const rows = ref<Session[]>([]), messages = ref<Entry[]>([]), selected = ref<Session>();
const busy = ref(false), visible = ref(false);
let version = 0, detailVersion = 0;
function close() {
  detailVersion++;
  visible.value = false;
  selected.value = undefined;
  messages.value = [];
}
function clear() {
  close();
  version++;
  rows.value = [];
  busy.value = false;
  total.value = 0;
  title.value = status.value = '';
}

async function load(next = 1) {
  if (!can('chatRecord:list')) return;
  const v = ++version;
  busy.value = true;
  try {
    const result = await api.records(next, title.value, status.value);
    if (v !== version || !can('chatRecord:list')) return;
    rows.value = result.rows;
    total.value = result.total;
    page.value = next;
  } catch { /* 请求层已提示 */ }
  finally { if (v === version) busy.value = false; }
}
async function detail(row: Session) {
  if (!can('chatRecord:query') || !can('chatRecord:list')) return;
  const v = ++detailVersion;
  try {
    const result = await api.messages(row.sessionId);
    if (v !== detailVersion || !can('chatRecord:query')) return;
    messages.value = result;
    selected.value = row;
    visible.value = true;
  } catch { /* 请求层已提示 */ }
}
async function remove(row: Session) {
  const v = version;
  if (!can('chatRecord:remove') || !await s.confirm(t('ai.removeConfirm')) || v !== version || !can('chatRecord:remove')) return;
  try {
    await api.removeRecord(row.sessionId);
    if (v !== version) return;
    if (change) change.value = { sessionId: row.sessionId, removed: true };
    close();
    s.ui.success(t('ai.removed'));
    await load(rows.value.length === 1 ? Math.max(1, page.value - 1) : page.value);
  } catch { /* 请求层已提示 */ }
}
watch(() => [s.user.epoch,s.user.token,s.user.needChangePwd,s.user.permissions.join('|')], clear, {flush:'sync'});
onMounted(() => void load());
onBeforeUnmount(clear);
onDeactivated(clear);
</script>

<template>
  <div v-if="can('chatRecord:list')" class="page-grid">
    <header class="page-heading">
      <div><h1>{{ t('ai.history') }}</h1><p>{{ t('consoleUi.records') }}</p></div>
    </header>
    <section class="filter-panel">
    <form class="filter-row" @submit.prevent="load()">
      <el-input v-model="title" clearable maxlength="100" :aria-label="t('ai.filter')" :placeholder="t('ai.filter')" />
      <el-select v-model="status" clearable :aria-label="t('ai.state')" :placeholder="t('ai.state')" @clear="status=''">
        <el-option v-for="state in states" :key="state" :value="state" :label="t('ai.status.'+state)" />
      </el-select>
      <el-button type="primary" plain native-type="submit" :loading="busy">{{ t('ai.search') }}</el-button>
    </form>
    </section>
    <section class="page-card table-panel records">
    <el-table :data="rows" row-key="sessionId" :empty-text="t(busy?'ai.loading':'ai.empty')">
      <el-table-column prop="title" :label="t('ai.session')" min-width="210" show-overflow-tooltip />
      <el-table-column prop="turnNo" :label="t('ai.turns')" width="80" />
      <el-table-column :label="t('ai.state')" min-width="120">
        <template #default="{row}"><el-tag :type="row.status==='SUCCESS'?'success':'info'">{{ t('ai.status.'+row.status) }}</el-tag></template>
      </el-table-column>
      <el-table-column prop="lastMessageAt" :label="t('ai.updated')" min-width="190" />
      <el-table-column :label="t('ai.actions')" min-width="175" fixed="right">
        <template #default="{row}">
          <el-button v-if="can('chatRecord:query')" link type="primary" @click="detail(row)">{{ t('ai.details') }}</el-button>
          <el-button v-if="can('chatRecord:remove')" link type="danger" @click="remove(row)">{{ t('ai.remove') }}</el-button>
        </template>
      </el-table-column>
    </el-table>
    <el-pagination v-if="total" background small :current-page="page" :page-size="15" :total="total" :pager-count="5"
      layout="prev,pager,next,total" @current-change="load" />
    <el-drawer v-if="can('chatRecord:query')" v-model="visible" :title="selected?.title" size="min(640px,100%)" @close="close">
      <article v-for="msg in messages" :key="msg.messageId">
        <strong>{{ t(msg.role==='user'?'ai.me':'ai.title') }}</strong>
        <small>{{ msg.createdAt }}</small>
        <p>{{ msg.content }}</p>
        <div v-if="msg.role==='assistant'" class="info">
          <el-tag>{{ t('ai.status.' + msg.status) }}</el-tag>
          <span>{{ msg.providerCode }} / {{ msg.modelCode }}</span>
          <span v-if="msg.elapsedMs!=null">{{ t('ai.duration') }} {{ msg.elapsedMs }} ms</span>
          <span>{{ t('ai.usage') }} {{ msg.inputTokens ?? '—' }} / {{ msg.outputTokens ?? '—' }}</span>
          <span v-if="msg.errorCode">{{ t('ai.error') }} {{ msg.errorCode }}</span>
        </div>
      </article>
    </el-drawer>
    </section>
  </div>
  <el-result v-else icon="warning" :title="t('request.forbidden')" />
</template>

<style scoped>
.info {display:flex; gap:12px; align-items:center; flex-wrap:wrap; margin-bottom:16px}
form .el-button {margin-left:auto}
.el-pagination {margin-top:18px; overflow:auto}
article {border-bottom:1px solid var(--el-border-color-lighter); padding:14px 0; overflow-wrap:anywhere}
small {margin-left:10px}
p {white-space:pre-wrap; line-height:1.7}
small,.info {font-size:13px; color:var(--el-text-color-secondary)}

</style>
