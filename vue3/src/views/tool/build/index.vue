<script setup lang="ts">
import { ref,reactive,computed } from 'vue';
import {
  Brush, Calendar, Checked, Clock, CopyDocument, Delete, Document, Download, EditPen,
  Expand, Grid, Lock, Menu, Mouse, Odometer, Operation, Plus, Rank,
  Star, Switch, Tickets, Upload, View,
} from '@element-plus/icons-vue';
import draggable from 'vuedraggable';
import { useServices } from '../../../core/services';
import { controlCatalog,formDefaults,makeDesignerNode,copyDesignerNode,cloneJson,flattenDesigner,generateDesignerCode,validateDesigner,type DesignerNode } from '../../../core/designer';
import { text,type Entity } from '../../../types/admin';
import DesignerForm from '../../../components/DesignerForm.vue';
import DraggableItem from './DraggableItem.vue';
import RightPanel from './RightPanel.vue';
import CodeTypeDialog from './CodeTypeDialog.vue';
const s=useServices(),nodes=ref<DesignerNode[]>([]),settings=reactive({...formDefaults}),activeId=ref(0),previewOpen=ref(false),previewNodes=ref<DesignerNode[]>([]),codeDialog=ref(false),output=ref('download'),error=ref(''),previewResult=ref('');
const active=computed(()=>flattenDesigner(nodes.value).find(node=>node.formId===activeId.value));
function clone(definition:Entity){const node=makeDesignerNode(definition,s.t);activeId.value=node.formId;return node;}
function add(definition:Entity){const node=clone(definition);nodes.value.push(node);}
function copy(node:DesignerNode,parent:DesignerNode[]){const duplicate=copyDesignerNode(node);parent.push(duplicate);activeId.value=duplicate.formId;}
function remove(index:number,parent:DesignerNode[]){parent.splice(index,1);if(!active.value)activeId.value=nodes.value[0]?.formId??0;}
async function clear(){if(await s.confirm(s.t('admin.confirmAction'))){nodes.value=[];activeId.value=0;}}
function preview(){try{if(!validateDesigner(nodes.value))throw Error(s.t('admin.duplicateField'));previewNodes.value=cloneJson(nodes.value);previewResult.value='';previewOpen.value=true;}catch(cause){error.value=cause instanceof Error?(cause.message.startsWith('admin.')?s.t(cause.message):cause.message):s.t('request.failed');}}
function changeTag(icon:string){if(!active.value)return;const definition=controlCatalog.find(control=>control.tagIcon===icon);if(!definition)return;const previous=active.value,replacement=makeDesignerNode(definition,s.t);Object.assign(previous,replacement,{formId:previous.formId,vModel:previous.vModel,label:previous.label});}
async function exportCode(value:{type:'file'|'dialog';fileName:string}){try{const code=generateDesignerCode(nodes.value,settings,value.type);if(output.value==='copy'){await navigator.clipboard.writeText(code);s.ui.success(s.t('admin.copied'));}else await s.ui.save(new Blob([code],{type:'text/plain;charset=utf-8'}),value.fileName);}catch(cause){error.value=cause instanceof Error?cause.message:s.t('request.failed');}}
async function json(){await s.ui.save(new Blob([JSON.stringify({fields:nodes.value,...settings},null,2)],{type:'application/json'}),'form.json');}

const icons: Record<string, typeof EditPen> = {
  input: EditPen, textarea: Tickets, password: Lock, number: Plus, select: Expand, cascader: Menu,
  radio: Odometer, checkbox: Checked, switch: Switch, slider: Operation, time: Clock, 'time-range': Clock,
  date: Calendar, 'date-range': Calendar, rate: Star, color: Brush, upload: Upload, row: Grid, button: Mouse,
};
</script>

<template>
  <div class="page-grid">
    <div class="page-heading">
      <div>
        <h1>{{ s.t('admin.formBuilder') }}</h1>
        <p>{{ s.t('toolsUi.buildHint') }}</p>
      </div>
      <div class="toolbar">
        <el-button type="primary" :icon="View" @click="preview">{{ s.t('app.preview') }}</el-button>
        <el-button :icon="Download" @click="output = 'download'; codeDialog = true">{{ s.t('admin.download') }}</el-button>
        <el-button :icon="CopyDocument" @click="output = 'copy'; codeDialog = true">{{ s.t('admin.copy') }}</el-button>
        <el-button :icon="Document" @click="json">JSON</el-button>
        <el-button type="danger" plain :icon="Delete" @click="clear">{{ s.t('admin.clean') }}</el-button>
      </div>
    </div>
    <el-alert v-if="error" :title="error" type="error" @close="error = ''" />
    <div class="builder-workspace" :style="{ '--pick': JSON.stringify(s.t('toolsUi.pick')) }">
      <aside class="page-card control-palette">
        <h2><el-icon><Grid /></el-icon>{{ s.t('admin.controls') }}</h2>
        <draggable class="palette-list" :list="controlCatalog" :group="{ name: 'designer-controls', pull: 'clone', put: false }"
          :clone="clone" :sort="false" item-key="tagIcon">
          <template #item="{ element }">
            <el-button class="palette-item" :icon="icons[text(element.tagIcon)]" @click="add(element)">
              {{ s.t('designer.' + text(element.tagIcon)) }}
            </el-button>
          </template>
        </draggable>
      </aside>
      <section class="page-card canvas">
        <h2><el-icon><EditPen /></el-icon>{{ s.t('toolsUi.canvas') }}</h2>
        <el-form :label-width="Number(settings.labelWidth ?? 100)">
          <draggable v-model="nodes" group="designer-controls" item-key="formId" class="drawing-list" :animation="150">
            <template #item="{ element, index }">
              <DraggableItem :element="element" :index="index" :parent="nodes" :active-id="activeId"
                @active="activeId = $event.formId" @copy="copy" @remove="remove" />
            </template>
          </draggable>
          <p v-if="!nodes.length" class="placeholder"><el-icon><Rank /></el-icon>{{ s.t('toolsUi.drop') }}</p>
        </el-form>
      </section>
      <RightPanel :active="active" :settings="settings" @change-tag="changeTag" />
    </div>
    <CodeTypeDialog v-model="codeDialog" :show-file-name="output === 'download'" @confirm="exportCode" />
    <el-dialog v-model="previewOpen" :title="s.t('admin.formPreview')" width="min(1100px,96vw)" destroy-on-close>
      <DesignerForm :nodes="previewNodes" :settings="settings" @submit="previewResult = JSON.stringify($event, null, 2)" />
      <pre v-if="previewResult">{{ previewResult }}</pre>
    </el-dialog>
  </div>
</template>

<style scoped>
.builder-workspace {
  --workspace-height: max(420px, calc(100dvh - 188px));
  display: grid;
  grid-template-columns: minmax(220px, 21%) minmax(0, 1fr) minmax(314px, 28%);
  gap: 12px;
}
h2 { display: flex; align-items: center; gap: 8px; margin: 0 0 14px; }
h2 .el-icon { color: var(--fb-accent); }
.control-palette, .canvas, .builder-workspace :deep(.right-panel) { max-height: var(--workspace-height); overflow: auto; }
.palette-list { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 7px; }
.palette-list .palette-item.el-button {
  margin: 0;
  padding: 8px;
  min-height: 38px;
  height: auto;
  min-width: 0;
  line-height: 18px;
  text-align: left;
  justify-content: flex-start;
  white-space: normal;
  cursor: grab;
  font-size: 12px;
  background: var(--fb-panel);
  border-color: var(--fb-border);
}
.palette-list .palette-item:hover { border-color: var(--fb-accent); color: var(--fb-accent); }
.palette-list :deep(.el-icon) { color: var(--fb-accent); font-size: 15px; }
.palette-list :deep(.el-icon + span) { margin-left: 5px; }
.canvas { display: flex; flex-direction: column; }
.canvas > .el-form { position: relative; display: flex; flex: 1; flex-direction: column; }
.drawing-list {
  flex: 1;
  display: flex;
  flex-wrap: wrap;
  align-content: flex-start;
  min-height: 300px;
  padding: 8px;
  background: radial-gradient(var(--fb-border) 1px, transparent 1px) 0 0 / 16px 16px var(--fb-panel);
  border: 1px dashed var(--fb-border);
  border-radius: 8px;
}
.placeholder {
  position: absolute;
  inset: 0;
  pointer-events: none;
  display: flex;
  flex-direction: column;
  gap: 12px;
  align-items: center;
  justify-content: center;
  text-align: center;
  font-size: 13px;
  color: var(--fb-muted);
}
.placeholder .el-icon { font-size: 32px; color: var(--fb-accent); }
.canvas :deep(.drawing-item) { padding: 12px; background: var(--fb-surface); border-radius: 6px; margin-bottom: 8px; }
.canvas :deep(.drawing-item.active) { background: var(--el-color-primary-light-9); border-style: solid; }
.canvas :deep(.el-form-item) { margin-bottom: 4px; }
.builder-workspace :deep(.right-panel .el-tab-pane[id="pane-component"]:empty)::before {
  content: var(--pick);
  display: block;
  text-align: center;
  color: var(--fb-muted);
  font-size: 13px;
  padding: 30px 0;
}
.builder-workspace :deep(.right-panel .admin-form) { margin-top: 12px; }
pre { white-space: pre-wrap; overflow-wrap: anywhere; background: var(--fb-panel); border-radius: 6px; padding: 12px; }
@media (max-width: 1200px) {
  .builder-workspace { grid-template-columns: 220px minmax(0, 1fr); }
  .builder-workspace > :last-child { grid-column: 1 / -1; }
}
@media (max-width: 768px) {
  .builder-workspace { grid-template-columns: minmax(0, 1fr); }
  .control-palette { max-height: 300px; }
  .palette-list { grid-template-columns: repeat(auto-fit, minmax(108px, 1fr)); }
  .palette-list .palette-item.el-button { min-height: 44px; }
}
</style>
