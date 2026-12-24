<script setup lang="ts">
import { computed, onBeforeUnmount, onDeactivated, onMounted, ref, watch } from 'vue';
import { Connection, Cpu, OfficeBuilding, Operation, Plus, Refresh } from '@element-plus/icons-vue';
import EditorDrawer from '../../../components/EditorDrawer.vue';
import EditorSection from '../../../components/EditorSection.vue';
import { useServices } from '../../../core/services';
import { aiAccess, createAiApi, type Model, type Provider } from '../../../api/ai';

type Tab = 'model'|'provider';
const s = useServices(), {t} = s, api = createAiApi(s.http), can = aiAccess(s);
const providers = ref<Provider[]>([]), models = ref<Model[]>([]);
const tab = ref<Tab>('model'), dialog = ref(false), saving = ref(false), busy = ref(false);
const editing = ref(''), key = ref(''), origin = ref('');
const baseProvider = ():Provider => ({providerId:'', name:'', code:'', adapter:'OPENAI', endpoint:'', enabled:true, configured:false});
const baseModel = ():Model => ({modelId:'', providerId:'', name:'', code:'', contextLength:8192, maxTokens:1024,
  temperature:0.7, topP:0.9, enabled:true, defaultModel:false});
const provider = ref(baseProvider()), model = ref(baseModel());
const editingProvider = computed(() => tab.value==='provider');
const rows = computed(() => editingProvider.value ? providers.value : models.value);
const needsKey = computed(() => !editing.value || !provider.value.configured ||
  origin.value !== provider.value.adapter + ' ' + provider.value.endpoint);
const writable = computed(() => editingProvider.value || can('provider:list') && providers.value.length > 0);
const action = (op:string) => can(tab.value + ':' + op);
let version = 0, editVersion = 0;

function cancel() {
  editVersion++;
  key.value = editing.value = origin.value = '';
  dialog.value = saving.value = false;
  provider.value = baseProvider();
  model.value = baseModel();
}
function clear() {
  version++;
  cancel();
  busy.value = false;
  providers.value = [];
  models.value = [];
  tab.value = 'model';
}
async function load() {
  if (!can('model:list')) return;
  const v = ++version;
  busy.value = true;
  try {
    const result = await Promise.all([api.model.list(), can('provider:list') ? api.provider.list() : []]);
    if (v !== version || !can('model:list')) return;
    models.value = result[0];
    providers.value = result[1];
  } catch { /* 请求层已提示 */ }
  finally { if (v === version) busy.value = false; }
}
function rowId(row: Provider | Model) { return 'modelId' in row ? String(row.modelId) : String(row.providerId); }

async function open(row?: Model|Provider) {
  if (!writable.value || !action(row ? 'edit':'add') || (row && !action('query'))) return;
  cancel();
  const v = editVersion;
  if (row) {
    const id = rowId(row);
    try {
      if (editingProvider.value) {
        const value = await api.provider.read(id);
        if (v !== editVersion || String(value.providerId)!==id) return;
        provider.value = {...value};
        origin.value = value.adapter + ' ' + value.endpoint;
      } else {
        const value = await api.model.read(id);
        if (v !== editVersion || String(value.modelId)!==id) return;
        model.value = {...value, providerId:String(value.providerId)};
      }
      editing.value = id;
    } catch { return; }
  }
  dialog.value = true;
}

async function save() {
  if (saving.value || !dialog.value || !writable.value || !action(editing.value?'edit':'add')) return;
  const v = editVersion;
  let payload: object;
  if (editingProvider.value) {
    const {code,name,adapter,endpoint,enabled} = provider.value;
    if (!code.trim() || !name.trim() || !endpoint.startsWith('https://') || (needsKey.value && !key.value.trim())) {
      return s.ui.warning(t('ai.check'));
    }
    payload = {code,name,adapter,endpoint,enabled,apiKey:key.value};
  } else {
    const {code,name,providerId,contextLength,maxTokens,temperature,topP,enabled,defaultModel} = model.value;
    if (!code.trim() || !name.trim() || !providerId || !contextLength || !maxTokens || maxTokens+512>=contextLength
        || !topP || temperature == null || (defaultModel && !enabled)) return s.ui.warning(t('ai.check'));
    payload = {code,name,providerId,contextLength,maxTokens,temperature,topP,enabled,defaultModel};
  }
  saving.value = true;
  try {
    await api[tab.value].save(editing.value, payload);
    if (v !== editVersion) return;
    cancel();
    s.ui.success(t('ai.saved'));
    await load();
  } catch { /* 请求层已提示 */ }
  finally { if (v === editVersion) { key.value = ''; saving.value = false; } }
}

async function remove(row: Model|Provider) {
  const v = version, name = tab.value;
  if (!action('remove') || !await s.confirm(t('ai.removeConfirm')) || v!==version || tab.value!==name || !action('remove')) return;
  try {
    await api[name].remove(rowId(row));
    if (v !== version) return;
    s.ui.success(t('ai.removed'));
    await load();
  } catch { /* 请求层已提示 */ }
}
function providerName(id:string) {
  return providers.value.find(p=>String(p.providerId)===String(id))?.name ?? id;
}
function adapterChanged() {
  key.value = '';
  provider.value.endpoint = provider.value.adapter==='DASHSCOPE' ? 'https://dashscope.aliyuncs.com' : '';
}
watch(tab, cancel, {flush:'sync'});
watch(() => [s.user.epoch,s.user.token,s.user.needChangePwd,s.user.permissions.join('|')], clear, {flush:'sync'});
onMounted(() => void load());
onBeforeUnmount(clear);
onDeactivated(clear);
</script>

<template>
  <div v-if="can('model:list')" class="page-grid">
    <header class="page-heading">
      <div><h1>{{ t('ai.models') }}</h1><p>{{ t('consoleUi.models') }}</p></div>
      <div>
        <el-button :icon="Refresh" :loading="busy" :aria-label="t('app.refresh')" @click="load" />
        <el-button v-if="action('add')" type="primary" :icon="Plus" :disabled="!writable" @click="open()">
          {{ t('ai.create') }} {{ t(editingProvider?'ai.provider':'ai.model') }}
        </el-button>
      </div>
    </header>
    <section class="page-card catalog">
    <el-tabs v-model="tab">
      <el-tab-pane :label="t('ai.model')" name="model" />
      <el-tab-pane v-if="can('provider:list')" :label="t('ai.providers')" name="provider" />
    </el-tabs>
    <template v-if="!editingProvider && !busy">
      <el-alert v-if="!writable" type="info" :closable="false" :title="t(can('provider:list')?'ai.noProvider':'ai.noProviderAccess')" />
      <el-alert v-else-if="!models.some(m=>m.defaultModel)" type="warning" :closable="false" :title="t('ai.noDefault')" />
    </template>
    <el-table :key="tab" :data="rows" :row-key="rowId" :empty-text="t(busy?'ai.loading':'ai.empty')">
      <el-table-column :label="t('ai.name')" min-width="150">
        <template #default="{row}">{{ row.name }} <el-tag v-if="row.defaultModel">{{ t('ai.default') }}</el-tag></template>
      </el-table-column>
      <el-table-column prop="code" :label="t(editingProvider?'ai.code':'ai.modelCode')" min-width="152" show-overflow-tooltip />
      <template v-if="editingProvider">
        <el-table-column prop="adapter" :label="t('ai.adapter')" min-width="128" />
        <el-table-column prop="endpoint" :label="t('ai.endpoint')" min-width="200" show-overflow-tooltip />
        <el-table-column :label="t('ai.key')" min-width="110">
          <template #default="{row}">{{ row.configured ? t('ai.configured') : '—' }}</template>
        </el-table-column>
      </template>
      <template v-else>
        <el-table-column :label="t('ai.provider')" min-width="130">
          <template #default="{row}">{{ providerName(row.providerId) }}</template>
        </el-table-column>
        <el-table-column prop="contextLength" :label="t('ai.length')" min-width="125" />
        <el-table-column prop="maxTokens" :label="t('ai.tokens')" min-width="142" />
      </template>
      <el-table-column :label="t('ai.state')" min-width="100">
        <template #default="{row}"><el-tag :type="row.enabled?'success':'info'">{{ t(row.enabled?'ai.enabled':'ai.disabled') }}</el-tag></template>
      </el-table-column>
      <el-table-column :label="t('ai.actions')" min-width="140" fixed="right">
        <template #default="{row}">
          <el-button v-if="action('query') && action('edit')" link type="primary" :disabled="!writable" @click="open(row)">{{ t('ai.edit') }}</el-button>
          <el-button v-if="action('remove')" link type="danger" @click="remove(row)">{{ t('ai.remove') }}</el-button>
        </template>
      </el-table-column>
    </el-table>

    <EditorDrawer v-model="dialog" :size="640" :busy="saving" @close="cancel"
      :title="t(editing?'ai.edit':'ai.create')+' '+t(editingProvider?'ai.provider':'ai.model')">
      <el-form label-position="top" class="model-editor" :disabled="saving" @submit.prevent="save">
        <template v-if="editingProvider">
          <section>
            <EditorSection :icon="OfficeBuilding">{{ t('modelUi.provider') }}</EditorSection>
            <div class="editor-grid">
              <el-form-item :label="t('ai.code')" required><el-input v-model.trim="provider.code" :placeholder="t('editorUi.input', { field: t('ai.code') })" maxlength="64" /></el-form-item>
              <el-form-item :label="t('ai.name')" required><el-input v-model.trim="provider.name" :placeholder="t('editorUi.input', { field: t('ai.name') })" maxlength="100" /></el-form-item>
              <el-form-item :label="t('ai.adapter')" required>
                <el-radio-group v-model="provider.adapter" @change="adapterChanged">
                  <el-radio-button value="OPENAI">OpenAI</el-radio-button>
                  <el-radio-button value="DASHSCOPE">DashScope</el-radio-button>
                </el-radio-group>
              </el-form-item>
              <el-form-item :label="t('ai.enabled')"><el-switch v-model="provider.enabled" /></el-form-item>
            </div>
          </section>
          <section>
            <EditorSection :icon="Connection">{{ t('modelUi.connection') }}</EditorSection>
            <div class="editor-grid">
              <el-form-item class="editor-wide" :label="t('ai.endpoint')" required>
                <el-input v-model.trim="provider.endpoint" placeholder="https://api.openai.com/v1" maxlength="512" />
              </el-form-item>
              <el-form-item class="editor-wide" :label="t('ai.key')" :required="needsKey">
                <el-input v-model="key" type="password" autocomplete="new-password" maxlength="1024"
                  :placeholder="needsKey ? t('ai.keyRequired') : t('modelUi.keepKey')" />
                <small v-if="editing && provider.configured">{{ t('ai.keyHint') }}</small>
              </el-form-item>
            </div>
          </section>
        </template>
        <template v-else>
          <section>
            <EditorSection :icon="Cpu">{{ t('modelUi.model') }}</EditorSection>
            <div class="editor-grid">
              <el-form-item class="editor-wide" :label="t('ai.provider')" required>
                <el-select v-model="model.providerId" filterable>
                  <el-option v-for="p in providers" :key="p.providerId" :label="p.name" :value="String(p.providerId)" />
                </el-select>
              </el-form-item>
              <el-form-item :label="t('ai.modelCode')" required><el-input v-model.trim="model.code" :placeholder="t('editorUi.input', { field: t('ai.modelCode') })" maxlength="128" /></el-form-item>
              <el-form-item :label="t('ai.name')" required><el-input v-model.trim="model.name" :placeholder="t('editorUi.input', { field: t('ai.name') })" maxlength="100" /></el-form-item>
              <el-form-item :label="t('ai.enabled')">
                <el-switch v-model="model.enabled" @change="(value: boolean | string | number)=>{if(!value) model.defaultModel=false}" />
              </el-form-item>
              <el-form-item :label="t('ai.default')"><el-switch v-model="model.defaultModel" :disabled="!model.enabled" /></el-form-item>
            </div>
            <small>{{ t('ai.defaultHint') }}</small>
          </section>
          <section>
            <EditorSection :icon="Operation">{{ t('modelUi.parameters') }}</EditorSection>
            <div class="editor-grid">
              <el-form-item :label="t('ai.length')"><el-input-number v-model="model.contextLength" :min="1024" :max="1048576" :precision="0" /></el-form-item>
              <el-form-item :label="t('ai.tokens')"><el-input-number v-model="model.maxTokens" :min="1" :max="32768" :precision="0" /></el-form-item>
              <el-form-item :label="t('ai.temperature')"><el-input-number v-model="model.temperature" :min="0" :max="2" :step="0.1" :precision="3" /></el-form-item>
              <el-form-item :label="t('ai.topP')"><el-input-number v-model="model.topP" :min="0.001" :max="1" :step="0.1" :precision="3" /></el-form-item>
            </div>
            <small>{{ t('modelUi.limit') }}</small>
          </section>
        </template>
      </el-form>
      <template #footer>
        <el-button :disabled="saving" @click="cancel">{{ t('ai.cancel') }}</el-button>
        <el-button type="primary" :loading="saving" @click="save">{{ t('ai.save') }}</el-button>
      </template>
    </EditorDrawer>
    </section>
  </div>
  <el-result v-else icon="warning" :title="t('request.forbidden')" />
</template>

<style scoped>
.el-alert {margin-bottom:16px}
.model-editor > section + section { margin-top:20px }
.el-input-number {width:100%}
small { display:block; width:100%; margin-top:6px; color:var(--fb-muted); line-height:1.55; font-size:12px }
</style>
