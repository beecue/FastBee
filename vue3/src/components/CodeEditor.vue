<script setup lang="ts">
import {ref,inject,watch,onMounted,onActivated,onDeactivated,onBeforeUnmount} from 'vue';
import {CODE_EDITOR,defaultCodeEditor,type CodeEditorPort} from '../core/iot-sdk';
import {useServices} from '../core/services';
const props=withDefaults(defineProps<{modelValue:string;json?:boolean;language?:'javascript'|'groovy';readonly?:boolean;label?:string}>(),{json:false,readonly:false}),emit=defineEmits<{ 'update:modelValue':[value:string] }>(),s=useServices(),host=ref<HTMLTextAreaElement>(),factory=inject(CODE_EDITOR,defaultCodeEditor);
let editor:CodeEditorPort|undefined,active=false,version=0;
async function start(){if(active)return;active=true;const ticket=++version;try{if(!host.value)return;const created=await factory(host.value,{value:props.modelValue,json:props.json,language:props.language,readonly:props.readonly,change(value){if(active&&!props.readonly)emit('update:modelValue',value);}});if(!active||ticket!==version){created.destroy();return;}editor=created;editor.setValue(props.modelValue);editor.readonly(props.readonly);}catch{if(active)s.ui.error(s.t('iot.editorFailed'));}}
function stop(){active=false;version++;editor?.destroy();editor=undefined;}
watch(()=>props.modelValue,value=>editor?.setValue(value));watch(()=>props.readonly,value=>editor?.readonly(value));watch(()=>props.json,()=>{stop();void start();});onMounted(start);onActivated(start);onDeactivated(stop);onBeforeUnmount(stop);
</script>
<template><div class="code-editor"><textarea ref="host" :aria-label="label??s.t('iot.code')" :value="modelValue" readonly /></div></template>
<style scoped>.code-editor{min-width:0;width:100%;border:1px solid var(--el-border-color);border-radius:var(--radius-sm);overflow:hidden}.code-editor :deep(.CodeMirror){height:320px;color:var(--el-text-color-primary);background:var(--el-fill-color-blank);font-size:13px}.code-editor :deep(.CodeMirror-gutters){background:var(--el-fill-color-light);border-color:var(--el-border-color)}.code-editor :deep(.CodeMirror-cursor){border-left-color:var(--el-text-color-primary)}textarea{width:100%;min-height:260px}</style>
