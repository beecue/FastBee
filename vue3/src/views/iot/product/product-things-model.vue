<script setup lang="ts">
import {computed,ref,watch} from 'vue';import {useServices} from '../../../core/services';import {createAdminList} from '../../../core/admin';import {useIotPage,validId,copy,quietHttp} from '../../../core/iot';import {createModelApi} from '../../../api/iot/model';import {modelForm,modelDefaults,serializeModel} from '../../../core/things-model';import {entity,identifier,text,type Entity} from '../../../types/admin';import AdminGrid from '../../../components/AdminGrid.vue';import ThingsModelForm from '../../../components/ThingsModelForm.vue';import Templates from './product-select-template.vue';import CodeEditor from '../../../components/CodeEditor.vue';
import {copyBrowserText} from '../../../core/iot-sdk';
import {modelPreview,previewLimit} from './model-preview';
const props=defineProps<{product:Entity}>(),s=useServices(),api=createModelApi(s.http),page=useIotPage(s,'iot:device:list'),selecting=ref(false),preview=ref(false),json=ref('');
const writable=()=>validId(props.product.productId)&&Number(props.product.status)!==2;
function payload(form:Entity){if(!writable())throw Error(s.t('request.forbidden'));return {...serializeModel(form,s.t),productId:props.product.productId,productName:props.product.productName};}
const model=createAdminList(s,{title:'iot.thingsModel',pk:'modelId',permission:'iot:device',selection:false,query:{productId:props.product.productId},validateQuery:query=>{if(!validId(query.productId))throw Error(s.t('iot.invalidContext'));},canModify:writable,filters:[],fields:[],defaults:modelDefaults('modelName'),columns:['modelName','identifier','type','datatype','modelOrder','isChart','isMonitor','isReadonly','isHistory','isSharePerm'].map(key=>({key,label:'iot.field.'+key,...(key==='type'?{dict:'iot_things_type'}:key==='datatype'?{dict:'iot_data_type'}:/^is/.test(key)?{dict:'iot_yes_no'}:{})})),list:api.listModel,fetch:async id=>{const result=await api.getModel(identifier(id));return {...result,data:modelForm(entity(result.data))};},add:form=>api.addModel(payload(form)),update:form=>api.updateModel(payload(form)),remove:id=>{if(!writable())throw Error(s.t('request.forbidden'));return api.delModel(id);}});
const originalPermitted=model.permitted;model.permitted=permission=>originalPermitted(permission)&&(['list','export'].includes(permission)||permission.endsWith(':list')||writable());
async function importTemplates(rows:Entity[]){const product=copy(props.product),ids=rows.map(row=>row.templateId);if(!ids.length||!writable())return;if(await page.write('',()=>api.importModel({productId:product.productId,productName:product.productName,templateIds:ids}),false,()=>writable()&&text(product.productId)===text(props.product.productId))){selecting.value=false;await model.load();}}
const previewApi = createModelApi(quietHttp(s.http));
const canPreview = computed(() => page.state.active && page.allowed() && validId(props.product.productId));
const opened = ref(false), loading = ref(false), copying = ref(false), previewError = ref(''), copyError = ref('');
const range = ref(''), skipped = ref(0);
let version = 0;

function clearResult() {
  version++;
  loading.value = copying.value = false;
  json.value = previewError.value = copyError.value = range.value = '';
  skipped.value = 0;
}

function closeJson() {
  preview.value = opened.value = false;
  clearResult();
}

watch([() => props.product.productId, canPreview, () => s.user.epoch, () => s.user.token],
  closeJson, { flush: 'sync' });

function current(ticket: number) {
  return ticket === version && preview.value && canPreview.value;
}

async function showJson() {
  if (!canPreview.value) return;
  clearResult();
  const ticket = version, productId = props.product.productId;
  preview.value = loading.value = true;
  try {
    // 预览固定读取首页，不改表格的页码、条数或当前行。
    const {rows,total} = await previewApi.listModel({productId,pageNum:1,pageSize:previewLimit});
    if (!current(ticket)) return;
    if (!Array.isArray(rows) || total === undefined || !Number.isSafeInteger(total)
      || rows.length !== Math.min(previewLimit, total)
      || rows.some(row => row.productId != null && text(row.productId) !== text(productId))) {
      previewError.value = s.t('iot.modelLoadFailed');
      return;
    }
    try {
      const result = modelPreview(rows);
      json.value = result.json;
      skipped.value = result.skipped;
      if (total > rows.length) range.value = s.t('iot.modelRange', {count:rows.length,total});
    } catch {
      previewError.value = s.t('iot.modelSpecFailed');
    }
  } catch {
    if (current(ticket)) previewError.value = s.t('iot.modelLoadFailed');
  } finally {
    if (current(ticket)) loading.value = false;
  }
}

async function copyJson() {
  const ticket = version;
  if (!current(ticket) || !json.value || copying.value) return;
  copyError.value = '';
  copying.value = true;
  try {
    await copyBrowserText(json.value);
    if (current(ticket)) s.ui.success(s.t('admin.copied'));
  } catch {
    if (current(ticket)) copyError.value = s.t('iot.modelCopyFailed');
  } finally {
    if (current(ticket)) copying.value = false;
  }
}

watch(()=>props.product.productId,()=>{page.invalidate();selecting.value=false;model.state.open=false;model.definition.query={productId:props.product.productId};model.reset();});defineExpose({model,selecting,importTemplates,showJson,json});
</script><template><AdminGrid :model="model"><template #toolbar><el-button v-if="writable()" @click="selecting=true">{{s.t('iot.useTemplate')}}</el-button><el-button v-if="canPreview" @click="showJson">{{s.t('iot.modelJson')}}</el-button></template><template #form="{form}"><ThingsModelForm :form="form" name-key="modelName" :readonly="!writable()"/></template><Templates v-if="selecting" @select="importTemplates" @cancel="selecting=false"/>
  <el-dialog v-if="preview" :model-value="preview" :title="s.t('iot.modelJson')" width="min(900px,96vw)"
    @opened="opened=true" @close="closeJson">
    <p v-if="loading || !opened" role="status">{{s.t('app.loading')}}</p>
    <template v-else-if="previewError">
      <el-alert :title="previewError" type="error" :closable="false"/>
      <el-button @click="showJson">{{s.t('app.retry')}}</el-button>
    </template>
    <template v-else-if="json">
      <p v-if="range" role="status">{{range}}</p>
      <p v-if="skipped" role="status">{{s.t('iot.modelSkipped',{count:skipped})}}</p>
      <!-- 弹窗展开后再挂载编辑器。 -->
      <CodeEditor class="model-preview" :model-value="json" readonly json :label="s.t('iot.modelJson')" height="min(420px,45vh)"/>
      <el-alert v-if="copyError" :title="copyError" type="error" :closable="false"/>
    </template>
    <template #footer>
      <el-button v-if="json && opened" type="primary" data-model-copy :loading="copying" @click="copyJson">{{s.t('iot.copyModel')}}</el-button>
    </template>
  </el-dialog>
</AdminGrid></template>

<style scoped>
/* 行号宽度与折叠栏位置在同一帧测量，减少动态效果时也不能过渡尺寸。 */
.model-preview :deep(.CodeMirror *) { transition: none !important; }
.model-preview :deep(.cm-string) { color: var(--el-color-danger-dark-2); }
.model-preview :deep(.cm-number) { color: var(--el-color-success-dark-2); }
.model-preview :deep(.cm-atom) { color: var(--el-color-primary-dark-2); }
</style>
