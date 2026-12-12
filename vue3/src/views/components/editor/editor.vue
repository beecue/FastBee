<script setup lang="ts">
import {computed,ref} from 'vue';
import CodeEditor from '../../../components/CodeEditor.vue';
import type {CodeLanguage} from '../../../core/iot-sdk';
const props=withDefaults(defineProps<{content:string;lang?:string;readOnly?:boolean;width?:string;height?:string;codeStyle?:string}>(),{lang:'groovy',readOnly:false,width:'100%',height:'500px',codeStyle:'chrome'});
const emit=defineEmits<{'update:content':[value:string]}>(),editor=ref<InstanceType<typeof CodeEditor>>(),language=computed<CodeLanguage>(()=>props.lang==='mysql'?'mysql':props.lang==='sql'?'sql':props.lang==='json'?'json':props.lang==='groovy'?'groovy':'javascript');
defineExpose({format:()=>editor.value?.format(),getValue:()=>editor.value?.getValue()??props.content});
</script>
<template><CodeEditor ref="editor" :model-value="content" :language="language" :readonly="readOnly" :width="width" :height="height" @update:model-value="emit('update:content',$event)"/></template>
