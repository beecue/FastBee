<script setup lang="ts">
import { computed,nextTick,ref,onMounted,onActivated,onDeactivated,onBeforeUnmount,useSlots,watch } from 'vue';
import { ArrowDown, ArrowUp, Download, Edit, Plus, Refresh, RefreshLeft, Search, Setting, Delete } from '@element-plus/icons-vue';
import type { AdminList } from '../core/admin';
import { treeRows } from '../core/admin';
import { at,text,type Entity } from '../types/admin';
import { editorEntities, editorGroups, editorSize } from '../core/editor-layout';
import EditorDrawer from './EditorDrawer.vue';
import EditorSection from './EditorSection.vue';
import AdminFields from './AdminFields.vue';
import Pagination from './Pagination.vue';
import ImagePreview from './ImagePreview.vue';
const props=defineProps<{model:AdminList;options?:Record<string,Entity[]>;manualLoad?:boolean;deferLanguageReload?:boolean}>(),s=props.model.s,t=s.t;
const filtersOpen = ref(true);
const hasFilters = computed(() => !!(props.model.definition.filters.length || props.model.definition.dates));
const summaries: Record<string,string> = {
  'admin.user': 'consoleUi.user',
  'admin.role': 'consoleUi.role',
  'admin.dept': 'consoleUi.dept',
  'admin.post': 'consoleUi.post',
  'admin.menu': 'consoleUi.menu',
  'admin.dict': 'consoleUi.dict',
  'admin.dictData': 'consoleUi.dictData',
  'admin.config': 'consoleUi.config',
  'admin.notice': 'consoleUi.notice',
  'admin.language': 'consoleUi.language',
  'admin.job': 'consoleUi.job',
  'admin.jobLog': 'consoleUi.jobLog',
  'admin.logininfor': 'consoleUi.logininfor',
  'admin.operlog': 'consoleUi.operlog',
  'admin.online': 'consoleUi.online',
  'admin.generator': 'consoleUi.generator',
  'admin.assignUsers': 'consoleUi.assignUsers',
  'iot.title.template': 'consoleUi.template',
  'iot.title.category': 'consoleUi.category',
  'iot.title.group': 'consoleUi.group',
  'iot.title.news': 'consoleUi.news',
  'iot.title.newsCategory': 'consoleUi.newsCategory',
  'iot.title.platform': 'consoleUi.platform',
  'iot.title.script': 'consoleUi.script',
  'iot.title.log': 'consoleUi.log',
  'iot.title.clientDetails': 'consoleUi.clientDetails',
};
const summary = computed(() => props.model.definition.literalTitle ? undefined : summaries[props.model.definition.title]);
const groups = computed(() => editorGroups(props.model.definition, props.model.state.form));
const editorTitle = computed(() => {
  const { definition, state } = props.model;
  const entityKey = editorEntities[definition.title];
  const entity = definition.literalTitle ? definition.title : t(entityKey ?? definition.title);
  return t(state.editing ? 'editorUi.edit' : 'editorUi.create', { entity });
});
const editor = ref<HTMLElement>();
const fieldSlots = Object.keys(useSlots()).filter((name): name is `after-${string}` => name.startsWith('after-'));
// 纠正输入或切换菜单类型时，只清除当前字段的提示。
watch(() => props.model.state.invalidKey, (key, _, onCleanup) => {
  if (!key) return;
  const state = props.model.state;
  const error = state.formError;
  const stop = watch([
    () => state.form[key],
    () => groups.value.some(group => group.fields.some(field => field.key === key)),
  ], () => {
    if (state.invalidKey !== key) return;
    state.invalidKey = '';
    if (state.formError === error) state.formError = '';
  });
  onCleanup(stop);
});
async function saveEditor() {
  await props.model.save();
  if (!props.model.state.formError) return;
  await nextTick();
  const target = editor.value?.querySelector?.<HTMLElement>('.editor-invalid, .el-alert');
  target?.scrollIntoView?.({ block: 'center' });
  target?.querySelector<HTMLElement>('input:not([disabled]), textarea, [tabindex="0"]')?.focus({ preventScroll: true });
}
const columnKeys=ref(props.model.definition.columns.filter(column=>!column.hidden).map(column=>column.key));
const shownColumns=computed(()=>props.model.definition.columns.filter(column=>columnKeys.value.includes(column.key)));
const data=computed(()=>{const rows=props.model.definition.treeParent?treeRows(props.model.state.rows,props.model.definition.pk,props.model.definition.treeParent):props.model.state.rows;return props.model.definition.localPage?rows.slice((props.model.state.query.pageNum-1)*props.model.state.query.pageSize,props.model.state.query.pageNum*props.model.state.query.pageSize):rows;});
function display(row:Entity,key:string,dict?:string){const value=at(row,key);return dict?props.model.state.dictionaries[dict]?.find(item=>item.dictValue===text(value))?.dictLabel??text(value):text(value);}
watch(() => s.preferences.language, () => {
  // 由页面负责在恢复时检查语言的缓存列表，无需在停用期间发起会被丢弃的请求。
  if (props.deferLanguageReload) return;
  void props.model.dictionaries();
  void props.model.load();
});
onMounted(()=>{if(!props.manualLoad)void props.model.load();void props.model.dictionaries();});onActivated(()=>{props.model.resume();void props.model.dictionaries();});onDeactivated(props.model.suspend);onBeforeUnmount(props.model.dispose);
</script>

<template>
<div class="page-grid admin-page">
  <slot v-if="$slots.catalog" name="catalog" />
  <template v-else>
    <header class="page-heading">
      <div>
        <h1>{{ model.definition.literalTitle ? model.definition.title : t(model.definition.title) }}</h1>
        <p v-if="summary">{{ t(summary) }}</p>
      </div>
    </header>
    <section class="filter-panel">
      <div v-if="hasFilters || $slots['query-extra']" v-show="filtersOpen" class="filter-row">
        <AdminFields filter :model="model.state.query" :fields="model.definition.filters"
          :dictionaries="model.state.dictionaries" :options="options" @submit.prevent="model.search" />
        <slot name="query-extra" />
        <el-date-picker v-if="model.definition.dates" v-model="model.state.dates" type="daterange"
          value-format="YYYY-MM-DD" :start-placeholder="t('admin.beginTime')" :end-placeholder="t('admin.endTime')" />
        <div class="query-actions">
          <el-button type="primary" plain :icon="Search" @click="model.search">{{ t('admin.search') }}</el-button>
          <el-button text :icon="RefreshLeft" @click="model.reset">{{ t('admin.reset') }}</el-button>
        </div>
      </div>
      <div class="admin-toolbar">
        <div class="action-group">
          <el-button v-if="model.definition.add && model.permitted('add')" :icon="Plus" type="primary" @click="model.edit()">{{ t('admin.add') }}</el-button>
          <el-button v-if="model.definition.selection!==false && model.definition.update && model.permitted(model.definition.editPermission??'edit')"
            :icon="Edit" :disabled="model.state.selected.length!==1"
            @click="model.edit(model.state.rows.find(row=>String(row[model.definition.pk])===String(model.state.selected[0])))">{{ t('admin.edit') }}</el-button>
          <el-button v-if="model.definition.selection!==false && model.definition.remove && model.permitted('remove')"
            type="danger" plain :icon="Delete" :disabled="!model.state.selected.length" @click="model.remove()">{{ t('admin.remove') }}</el-button>
          <el-button v-if="model.definition.exportUrl && model.permitted('export')" :icon="Download" @click="model.exportData">{{ t('admin.export') }}</el-button>
          <el-button v-if="model.definition.treeParent" @click="model.state.expanded=!model.state.expanded">{{ t('admin.expand') }}</el-button>
          <slot name="toolbar" />
        </div>
        <div class="query-actions">
          <el-popover trigger="click" width="210">
            <template #reference>
              <el-button circle :icon="Setting" :title="t('admin.columnSettings')" :aria-label="t('admin.columnSettings')" />
            </template>
            <el-checkbox-group v-model="columnKeys" class="column-options">
              <el-checkbox v-for="column in model.definition.columns" :key="column.key" :value="column.key">
                {{ column.rawLabel ? column.label : t(column.label) }}
              </el-checkbox>
            </el-checkbox-group>
          </el-popover>
          <el-button v-if="hasFilters || $slots['query-extra']" circle :icon="filtersOpen ? ArrowUp : ArrowDown"
            :title="t('app.filter')" :aria-label="t('app.filter')" :aria-expanded="filtersOpen" @click="filtersOpen=!filtersOpen" />
          <el-button circle :icon="Refresh" :title="t('app.refresh')" :aria-label="t('app.refresh')" @click="model.load" />
        </div>
      </div>
    </section>
    <section class="page-card table-panel">
<el-alert v-if="model.state.error" :title="model.state.error" type="error" :closable="false" show-icon />
<el-table :key="String(model.state.expanded)" v-loading="model.state.loading" :data="data" :row-key="model.definition.pk" :default-expand-all="model.state.expanded" @selection-change="model.select" @sort-change="model.sort" :tree-props="{children:'children'}"><el-table-column v-if="model.definition.selection!==false" type="selection" width="48" :selectable="(row:Entity)=>!model.definition.protectAdmin||String(row[model.definition.pk])!=='1'" /><el-table-column v-for="column in shownColumns" :key="column.key" :prop="column.key" :label="column.rawLabel?column.label:t(column.label)" :width="column.width" :sortable="column.sortable?'custom':false" min-width="120" show-overflow-tooltip><template #default="{row}"><slot :name="'column-'+column.key" :row="row"><ImagePreview v-if="column.kind==='image'" :value="at(row,column.key)" /><template v-else>{{display(row,column.key,column.dict)}}</template></slot></template></el-table-column><el-table-column :label="t('app.actions')" min-width="220" fixed="right"><template #default="{row}"><el-button v-if="model.definition.update&&model.canModify(row)&&model.permitted(model.definition.editPermission??'edit')" link type="primary" @click="model.edit(row)">{{t('admin.edit')}}</el-button><el-button v-if="model.definition.remove&&model.canModify(row)&&model.permitted('remove')" link type="danger" :disabled="model.definition.protectAdmin&&String(row[model.definition.pk])==='1'" @click="model.remove(row)">{{t('admin.remove')}}</el-button><slot name="actions" :row="row" /></template></el-table-column></el-table>
<Pagination v-if="model.definition.paged!==false" :total="model.state.total" v-model:page="model.state.query.pageNum" v-model:limit="model.state.query.pageSize" @pagination="()=>model.definition.localPage?undefined:model.load()" /></section>
  </template>
  <EditorDrawer v-model="model.state.open" :title="editorTitle" :size="editorSize(model.definition)"
    :busy="model.state.saving">
    <div ref="editor">
      <el-alert v-if="model.state.formError && !model.state.invalidKey" :title="model.state.formError"
        type="error" :closable="false" show-icon />
      <section v-for="group in groups" :key="group.label || 'fields'" class="editor-group">
        <EditorSection v-if="group.label" :icon="group.icon">{{ t(group.label) }}</EditorSection>
        <AdminFields :model="model.state.form" :fields="group.fields" :dictionaries="model.state.dictionaries"
          :options="options" :invalid-key="model.state.invalidKey" :error="model.state.formError">
          <template v-for="name in fieldSlots" :key="name" #[name]="slotProps">
            <slot :name="name" :form="model.state.form" v-bind="slotProps" />
          </template>
        </AdminFields>
      </section>
      <div v-if="$slots.form" class="editor-group">
        <slot name="form" :form="model.state.form" />
      </div>
    </div>
    <template #footer>
      <el-button :disabled="model.state.saving" @click="model.state.open=false">{{ t('app.cancel') }}</el-button>
      <el-button type="primary" :loading="model.state.saving" :disabled="model.definition.formReadonly"
        @click="saveEditor">{{ t('app.save') }}</el-button>
    </template>
  </EditorDrawer>
  <slot />
</div>
</template>

<style scoped>
.column-options { display:grid; max-height:50vh; overflow:auto }
</style>
