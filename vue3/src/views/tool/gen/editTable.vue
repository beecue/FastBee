<script setup lang="ts">
import { Back, Check, Rank } from '@element-plus/icons-vue';
import { onMounted,ref } from 'vue';
import { useRoute } from 'vue-router';
import draggable from 'vuedraggable';
import { useServices } from '../../../core/services';
import { createToolGenApi } from '../../../api/admin/tool/gen';
import { createSystemDictTypeApi } from '../../../api/admin/system/dict/type';
import { createSystemMenuApi } from '../../../api/admin/system/menu';
import { treeRows,treeChoices } from '../../../core/admin';
import { entities,entity,text,identifier,type Entity } from '../../../types/admin';
import { errorText } from '../../../types';
import { hasAnyPermission } from '../../../utils/security';
import BasicInfo from './basicInfoForm.vue';
import GenInfo from './genInfoForm.vue';
const s=useServices(),route=useRoute(),api=createToolGenApi(s.http),info=ref<Entity>({}),columns=ref<Entity[]>([]),tables=ref<Entity[]>([]),dicts=ref<Entity[]>([]),menus=ref<Entity[]>([]),tab=ref('basic'),loading=ref(false),error=ref(''),basic=ref<InstanceType<typeof BasicInfo>>(),gen=ref<InstanceType<typeof GenInfo>>();
function parseOptions(value:unknown):Entity{try{return entity(JSON.parse(text(value)||'{}'));}catch{return {};}}
const javaTypes=['Long','String','Integer','Double','BigDecimal','Date','Boolean'],queryTypes=['EQ','NE','GT','GTE','LT','LTE','LIKE','BETWEEN'],htmlTypes=['input','textarea','select','radio','checkbox','datetime','imageUpload','fileUpload','editor'];
onMounted(async()=>{loading.value=true;try{const [result,dictionaries,menu]=await Promise.all([api.getGenTable(identifier(route.params.tableId)),createSystemDictTypeApi(s.http).optionselect(),createSystemMenuApi(s.http).listMenu({})]);const data=entity(result.data);info.value={...entity(data.info),...entity(entity(data.info).params),tplWebType:'element-plus'};Object.assign(info.value,entity(parseOptions(entity(data.info).options)));columns.value=entities(data.rows);info.value.columns=columns.value;tables.value=entities(data.tables);dicts.value=entities(dictionaries.data);menus.value=[{id:0,label:s.t('admin.root'),children:treeChoices(treeRows(entities(menu.data),'menuId'),'menuId','menuName')}];}catch(cause){error.value=errorText(cause);}finally{loading.value=false;}});
async function save(){error.value='';if(!hasAnyPermission(s.user.permissions,['tool:gen:edit'])){error.value=s.t('request.forbidden');return;}if(!basic.value?.validate(info.value)||!gen.value?.validate(info.value)||columns.value.some(column=>!/^[A-Za-z_$][\w$]*$/.test(text(column.javaField)))){error.value=s.t('validation.required');return;}try{const fields=columns.value.map((column,index)=>({...column,sort:index+1}));const params={...entity(info.value.params),treeCode:info.value.treeCode,treeParentCode:info.value.treeParentCode,treeName:info.value.treeName,parentMenuId:info.value.parentMenuId};await api.updateGenTable({...info.value,columns:fields,params});s.ui.success(s.t('admin.saved'));s.tags.close(route.path);await s.router.push('/tool/gen');}catch(cause){error.value=errorText(cause);}}

const flags = ['isInsert', 'isEdit', 'isList', 'isQuery', 'isRequired'];
const headers = ['columnName', 'columnComment', 'columnType', 'javaType', 'javaField', ...flags, 'queryType', 'htmlType', 'dictType'];

function move(index: number, offset: number) {
  const next = index + offset;
  if (next < 0 || next >= columns.value.length) return;
  const [column] = columns.value.splice(index, 1);
  columns.value.splice(next, 0, column);
}
</script>

<template>
  <div v-loading="loading" class="page-grid">
    <div class="page-heading">
      <div>
        <h1>{{ s.t('admin.genEdit') }}</h1>
        <p>{{ s.t('toolsUi.genHint') }}</p>
      </div>
      <div class="toolbar">
        <el-button :icon="Back" @click="s.router.push('/tool/gen')">{{ s.t('app.back') }}</el-button>
        <el-button type="primary" :icon="Check" @click="save">{{ s.t('app.save') }}</el-button>
      </div>
    </div>
    <el-alert v-if="error" :title="error" type="error" @close="error = ''" />
    <section class="page-card generator">
      <el-tabs v-model="tab">
        <el-tab-pane :label="s.t('admin.basicInfo')" name="basic">
          <BasicInfo ref="basic" :info="info" />
        </el-tab-pane>
        <el-tab-pane :label="s.t('admin.columns')" name="columns">
          <p class="column-hint">{{ s.t('toolsUi.sortHint') }}</p>
          <div class="column-workspace">
            <table>
              <thead>
                <tr>
                  <th scope="col">{{ s.t('admin.sort') }}</th>
                  <th v-for="key in headers" :key="key" scope="col">{{ s.t('fields.' + key) }}</th>
                </tr>
              </thead>
              <draggable v-model="columns" tag="tbody" item-key="columnId" handle=".column-drag">
                <template #item="{ element: column, index }">
                  <tr>
                    <td>
                      <button type="button" class="column-drag" :aria-label="s.t('admin.sort') + ' ' + text(column.columnName)"
                        @keydown.up.prevent="move(index, -1)" @keydown.down.prevent="move(index, 1)">
                        <el-icon><Rank /></el-icon>{{ index + 1 }}
                      </button>
                    </td>
                    <th scope="row">{{ column.columnName }}</th>
                    <td>
                      <el-input :model-value="text(column.columnComment)" :aria-label="s.t('fields.columnComment')"
                        @update:model-value="column.columnComment = $event" />
                    </td>
                    <td>{{ column.columnType }}</td>
                    <td>
                      <el-select :model-value="text(column.javaType)" :aria-label="s.t('fields.javaType')"
                        @update:model-value="column.javaType = $event">
                        <el-option v-for="value in javaTypes" :key="value" :label="value" :value="value" />
                      </el-select>
                    </td>
                    <td>
                      <el-input :model-value="text(column.javaField)" :aria-label="s.t('fields.javaField')"
                        @update:model-value="column.javaField = $event" />
                    </td>
                    <td v-for="flag in flags" :key="flag" class="flag">
                      <el-checkbox :model-value="column[flag] === '1'" :aria-label="s.t('fields.' + flag)"
                        @update:model-value="column[flag] = $event ? '1' : '0'" />
                    </td>
                    <td>
                      <el-select :model-value="text(column.queryType)" :aria-label="s.t('fields.queryType')"
                        @update:model-value="column.queryType = $event">
                        <el-option v-for="value in queryTypes" :key="value" :label="value" :value="value" />
                      </el-select>
                    </td>
                    <td>
                      <el-select :model-value="text(column.htmlType)" :aria-label="s.t('fields.htmlType')"
                        @update:model-value="column.htmlType = $event">
                        <el-option v-for="value in htmlTypes" :key="value" :label="s.t('admin.html_' + value)" :value="value" />
                      </el-select>
                    </td>
                    <td>
                      <el-select :model-value="text(column.dictType)" :aria-label="s.t('fields.dictType')" filterable clearable
                        @update:model-value="column.dictType = $event">
                        <el-option v-for="dict in dicts" :key="text(dict.dictId)" :label="text(dict.dictName)" :value="text(dict.dictType)" />
                      </el-select>
                    </td>
                  </tr>
                </template>
              </draggable>
            </table>
            <el-empty v-if="!columns.length" :description="s.t('app.empty')" />
          </div>
        </el-tab-pane>
        <el-tab-pane :label="s.t('admin.genInfo')" name="gen">
          <GenInfo ref="gen" :info="info" :tables="tables" :menus="menus" />
        </el-tab-pane>
      </el-tabs>
    </section>
  </div>
</template>

<style scoped>
.generator :deep(.el-tabs__header) { margin-bottom: 20px; }
.generator :deep(.admin-form) { max-width: 1040px; gap: 2px 24px; }
.generator :deep(.el-form-item:has(.el-textarea)) { grid-column: 1 / -1; }
.column-hint { margin: 0 0 12px; font-size: 13px; color: var(--fb-muted); }
.column-workspace {
  overflow: auto;
  max-height: max(320px, calc(100dvh - 316px));
  border: 1px solid var(--fb-border);
  border-radius: 8px;
}
table {
  width: 100%;
  min-width: 1540px;
  border-collapse: separate;
  border-spacing: 0;
  font-size: 13px;
  line-height: 20px;
  text-align: left;
}
td, th {
  padding: 9px 8px;
  border-bottom: 1px solid var(--fb-border);
  font-weight: 400;
  background: var(--fb-surface);
}
thead th {
  position: sticky;
  top: 0;
  z-index: 3;
  color: var(--fb-ink);
  font-weight: 600;
  padding-block: 11px;
  background: var(--fb-panel);
}
tbody tr:hover > * { background: var(--fb-panel); }
tr > :first-child { width: 70px; text-align: center; }
tr > :nth-child(2) { min-width: 140px; max-width: 210px; }
tr > :nth-child(7), tr > :nth-child(8), tr > :nth-child(9), tr > :nth-child(10), tr > :nth-child(11) {
  min-width: 60px;
  text-align: center;
}
td :deep(.el-input), td :deep(.el-select) { min-width: 120px; }
td:last-child :deep(.el-select) { min-width: 152px; }
.column-drag {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  color: var(--fb-muted);
  background: transparent;
  border: none;
  cursor: grab;
  padding: 7px 4px;
}
.column-drag:hover { color: var(--fb-accent); }
@media (min-width: 769px) {
  tr > :first-child, tr > :nth-child(2) { position: sticky; left: 0; }
  tr > :nth-child(2) { left: 70px; box-shadow: 1px 0 var(--fb-border); }
  tbody tr > :nth-child(-n+2) { z-index: 2; }
  thead tr > :nth-child(-n+2) { z-index: 4; }
}
</style>
