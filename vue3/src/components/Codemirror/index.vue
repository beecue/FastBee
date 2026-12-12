<script setup lang="ts">
import {computed,ref,watch} from 'vue';
import CodeEditor from '../CodeEditor.vue';
import type {CodeLanguage} from '../../core/iot-sdk';
const props=withDefaults(defineProps<{value?:string;modelValue?:string;height:string;myMode:string;readOnly?:boolean}>(),{value:'',readOnly:false}),emit=defineEmits<{'update:modelValue':[value:string];input:[value:string];change:[value:string]}>(),draft=ref(props.modelValue??props.value),editor=ref<InstanceType<typeof CodeEditor>>();
const language=computed<CodeLanguage>(()=>/json/i.test(props.myMode)?'json':/mysql/i.test(props.myMode)?'mysql':/sql/i.test(props.myMode)?'sql':/groovy/i.test(props.myMode)?'groovy':'javascript');
watch(()=>props.modelValue??props.value,value=>{draft.value=value;});
function changed(value:string){draft.value=value;emit('update:modelValue',value);emit('input',value);emit('change',value);}
defineExpose({getValue:()=>editor.value?.getValue()??draft.value,format:()=>editor.value?.format()});
</script>
<template><CodeEditor ref="editor" :model-value="draft" :language="language" :height="height" :readonly="readOnly" @update:model-value="changed"/></template>
