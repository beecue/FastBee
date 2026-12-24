<script setup lang="ts">
import { computed } from 'vue';
import { useServices } from '../core/services';
import type { Dictionary, Entity, Field, Choice } from '../types/admin';
import { text, ids } from '../types/admin';
import RichEditor from './RichEditor.vue';
import ResourceUpload from './ResourceUpload.vue';
const props=defineProps<{model:Entity;filter?:boolean;invalidKey?:string;error?:string;fields:Field[];dictionaries?:Dictionary;options?:Record<string,Entity[]>}>(),s=useServices();
function label(field: Field) { return field.rawLabel ? field.label : s.t(field.label); }
function placeholder(field: Field) {
  if (props.filter) return label(field);
  if (field.readonly) return undefined;
  const pick = ['select', 'tree', 'date'].includes(field.kind ?? '');
  return s.t(pick ? 'editorUi.pick' : 'editorUi.input', { field: label(field) });
}
function wide(field: Field) {
  return ['textarea','rich','image','upload','dateRange'].includes(field.kind ?? '')
    || ['configValue','invokeTarget','cronExpression','perms','noticeTitle','formula'].includes(field.key);
}
const visible=computed(()=>props.fields.filter(field=>!field.hidden?.(props.model)));
function optionValue(field:Field,value:unknown):string|number|boolean{if(value===null||value===undefined||value==='')return '';if(field.valueType==='string')return text(value);if(field.valueType==='number'){const parsed=Number(value);if(Number.isFinite(parsed)&&(!Number.isInteger(parsed)||Number.isSafeInteger(parsed)))return parsed;return text(value);}return typeof value==='number'||typeof value==='boolean'?value:text(value);}
function selected(field:Field){const current=props.model[field.key];return field.multiple?(Array.isArray(current)?ids(current):text(current).split(',').filter(Boolean)).map(value=>optionValue(field,value)):optionValue(field,current);}
function choices(field:Field):Choice[]{return field.choices?.map(choice=>({...choice,label:choice.labelKey?s.t(choice.labelKey):choice.label}))??props.dictionaries?.[field.dict??'']?.map(item=>({label:item.dictLabel,value:optionValue(field,item.dictValue),disabled:false}))??props.options?.[field.key]?.map(item=>({label:text(item.label??item.roleName??item.postName??item.deptName??item.menuName),value:typeof (item.id??item.roleId??item.postId??item.deptId??item.menuId)==='number'?Number(item.id??item.roleId??item.postId??item.deptId??item.menuId):text(item.id??item.roleId??item.postId??item.deptId??item.menuId),disabled:item.status==='1'}))??[];}
</script>
<template><el-form @submit.prevent label-position="top" class="admin-form" :class="{ 'filter-fields': filter }"  :model="model"><el-form-item v-for="field in visible" :key="field.key" :label="label(field)" :required="field.required"
  :class="{ 'editor-wide': !filter && (wide(field) || $slots['after-' + field.key]), 'editor-invalid': invalidKey === field.key }"
  :error="invalidKey === field.key ? error : undefined">
<ResourceUpload class="editor-upload" v-if="field.kind==='upload'||field.kind==='image'" :model-value="model[field.key]" :image="field.kind==='image'" :readonly="field.readonly" :limit="field.fileLimit" :file-size="field.fileSize" @update:model-value="model[field.key]=$event" />
<el-date-picker :placeholder="placeholder(field)" v-else-if="field.kind==='date'||field.kind==='dateRange'" :model-value="model[field.key] as string | string[]" @update:model-value="model[field.key]=$event" :type="field.kind==='dateRange'?'daterange':'date'" value-format="YYYY-MM-DD" clearable />
<RichEditor v-else-if="field.kind==='rich'" :model-value="text(model[field.key])" :readonly="field.readonly" :context-key="model" @update:model-value="model[field.key]=$event" />
<el-tree-select :placeholder="placeholder(field)" v-else-if="field.kind==='tree'" :data="options?.[field.key]??[]" :model-value="model[field.key]" @update:model-value="model[field.key]=$event" check-strictly :render-after-expand="false" :props="{label:'label',value:'id',children:'children'}" style="width:100%" />
<el-select :placeholder="placeholder(field)" v-else-if="field.kind==='select'" :model-value="selected(field)" @update:model-value="model[field.key]=$event" :multiple="field.multiple" :disabled="field.readonly" clearable style="width:100%"><el-option v-for="choice in choices(field)" :key="String(choice.value)" :label="choice.label" :value="choice.value" :disabled="choice.disabled" /></el-select>
<el-input-number v-else-if="field.kind==='number'" :model-value="Number(model[field.key]??0)" @update:model-value="model[field.key]=$event" :min="field.minimum??(/Sort$|orderNum/.test(field.key)?0:undefined)" :max="field.maximum" :disabled="field.readonly" />
<el-input :rows="field.kind === 'textarea' ? 3 : undefined" :placeholder="placeholder(field)" v-else :model-value="text(model[field.key])" @update:model-value="model[field.key]=$event" :type="field.kind==='textarea'?'textarea':field.kind==='password'?'password':'text'" :show-password="field.kind==='password'" :maxlength="field.max" :readonly="field.readonly" :autocomplete="field.kind==='password'?'new-password':'off'" clearable />
<slot :name="'after-' + field.key" :field="field" />
</el-form-item></el-form></template>
<style scoped>.admin-form{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:0 20px}.admin-form:deep(.el-form-item:has(.rich-editor)){grid-column:1/-1}@media(max-width:768px){.admin-form{grid-template-columns:1fr}}</style>
