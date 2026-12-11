<script setup lang="ts">
import draggable from 'vuedraggable';
import type { DesignerNode } from '../../../core/designer';
import { useServices } from '../../../core/services';
import DesignerControl from '../../../components/DesignerControl.vue';
defineOptions({name:'DraggableItem'});
defineProps<{element:DesignerNode;index:number;parent:DesignerNode[];activeId:number}>();
const emit=defineEmits<{active:[value:DesignerNode];copy:[value:DesignerNode,parent:DesignerNode[]];remove:[index:number,parent:DesignerNode[]]}>(),s=useServices();
</script>
<template><div class="drawing-item" :class="{active:element.formId===activeId}" :style="{flexBasis:(Number(element.span??24)/24*100)+'%'}" @click.stop="emit('active',element)"><div class="drawing-actions"><el-button link @click.stop="emit('copy',element,parent)">{{s.t('admin.copy')}}</el-button><el-button link type="danger" @click.stop="emit('remove',index,parent)">{{s.t('admin.remove')}}</el-button></div>
<template v-if="element.layout==='rowFormItem'"><span>{{element.label}}</span><draggable :list="element.children" group="designer-controls" item-key="formId" class="drawing-row" :animation="150"><template #item="{element:child,index:childIndex}"><DraggableItem :element="child" :index="childIndex" :parent="element.children" :active-id="activeId" @active="emit('active',$event)" @copy="(node,parent)=>emit('copy',node,parent)" @remove="(index,parent)=>emit('remove',index,parent)" /></template></draggable></template>
<el-form-item v-else :label="element.label" :label-width="element.labelWidth?Number(element.labelWidth):undefined" :required="element.required===true"><DesignerControl :node="element" :model-value="element.defaultValue" @update:model-value="element.defaultValue=$event" /></el-form-item></div></template>
<style scoped>.drawing-item{padding:16px;border:1px dashed var(--el-border-color);box-sizing:border-box;min-width:0;position:relative}.drawing-item.active{border-color:var(--el-color-primary);background:var(--el-color-primary-light-9)}.drawing-actions{display:flex;justify-content:flex-end;gap:12px;margin-bottom:8px}.drawing-row{display:flex;flex-wrap:wrap;min-height:100px;gap:0}</style>
