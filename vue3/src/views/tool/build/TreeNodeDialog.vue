<script setup lang="ts">
import EditorDrawer from '../../../components/EditorDrawer.vue';
import { ref,watch } from 'vue';
import { useServices } from '../../../core/services';
import type { Entity } from '../../../types/admin';
const props=defineProps<{modelValue:boolean}>(),emit=defineEmits<{'update:modelValue':[value:boolean];confirm:[value:Entity]}>(),s=useServices(),label=ref(''),value=ref(''),dataType=ref('string'),error=ref('');
watch(()=>props.modelValue,open=>{if(open){label.value='';value.value='';error.value='';}});
function save(){if(!label.value||!value.value||(dataType.value==='number'&&!Number.isFinite(Number(value.value)))){error.value=s.t('validation.required');return;}emit('confirm',{label:label.value,value:dataType.value==='number'?Number(value.value):value.value,children:[]});emit('update:modelValue',false);}
</script>
<template>
  <EditorDrawer :model-value="modelValue" :size="480" :title="s.t('admin.addNode')" @update:model-value="emit('update:modelValue',$event)">
    <el-alert v-if="error" :title="error" type="error" :closable="false" />
    <el-form label-position="top" @submit.prevent="save">
      <el-form-item required :label="s.t('fields.label')">
        <el-input v-model="label" :placeholder="s.t('fields.label')" />
      </el-form-item>
      <el-form-item required :label="s.t('fields.value')">
        <el-input v-model="value" :placeholder="s.t('fields.value')" />
      </el-form-item>
      <el-form-item :label="s.t('iot.field.datatype')">
        <el-select v-model="dataType">
          <el-option value="string" :label="s.t('admin.text')" />
          <el-option value="number" :label="s.t('admin.number')" />
        </el-select>
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="emit('update:modelValue',false)">{{ s.t('app.cancel') }}</el-button>
      <el-button type="primary" @click="save">{{ s.t('app.confirm') }}</el-button>
    </template>
  </EditorDrawer>
</template>
