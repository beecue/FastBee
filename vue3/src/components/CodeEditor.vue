<script setup lang="ts">
import {inject,onMounted,onActivated,onDeactivated,onBeforeUnmount,ref,watch} from 'vue';
import {CODE_EDITOR,defaultCodeEditor,type CodeEditorPort,type CodeLanguage} from '../core/iot-sdk';
import {useServices} from '../core/services';
const props=withDefaults(defineProps<{modelValue:string;json?:boolean;language?:CodeLanguage;readonly?:boolean;label?:string;height?:string;width?:string}>(),{json:false,readonly:false,height:'320px',width:'100%'});
const emit=defineEmits<{'update:modelValue':[value:string];change:[value:string]}>(),s=useServices(),factory=inject(CODE_EDITOR,defaultCodeEditor),host=ref<HTMLTextAreaElement>(),loading=ref(false),error=ref('');
let editor:CodeEditorPort|undefined,active=true,version=0,writing=false;
function write(value:string){writing=true;try{editor?.setValue(value);}finally{writing=false;}}
async function start(){
 if(!active||!host.value||editor||loading.value)return;
 const ticket=++version;loading.value=true;error.value='';
 try{
  const created=await factory(host.value,{value:props.modelValue,json:props.json||props.language==='json',language:props.language,readonly:props.readonly,width:props.width,height:props.height,change(value){
   // SDK回调属于创建时的实例；切模式后原实例的迟到事件不能写回新上下文。
   if(active&&ticket===version&&!writing&&!props.readonly&&value!==props.modelValue){emit('update:modelValue',value);emit('change',value);}
  }});
  if(!active||ticket!==version){created.destroy();return;}
  editor=created;write(props.modelValue);created.readonly(props.readonly);created.resize?.(props.width,props.height);
 }catch{if(active&&ticket===version)error.value=s.t('request.failed');}
 finally{if(ticket===version)loading.value=false;}
}
function dispose(){version++;editor?.destroy();editor=undefined;loading.value=false;}
function stop(){active=false;dispose();}
function restart(){dispose();if(active)void start();}
function getValue(){return editor?.value()??props.modelValue;}
function format(){
 if(props.readonly||!editor)return;
 try{if(props.json||props.language==='json'){const formatted=JSON.stringify(JSON.parse(getValue()),null,2);write(formatted);emit('update:modelValue',formatted);emit('change',formatted);}else editor.format?.();error.value='';}
 catch{error.value=s.t('app.invalidJson');}
}
watch(()=>props.modelValue,value=>write(value));watch(()=>props.readonly,value=>editor?.readonly(value));
watch(()=>[props.json,props.language],restart);watch(()=>[props.width,props.height],()=>editor?.resize?.(props.width,props.height));
onMounted(start);onActivated(()=>{active=true;void start();});onDeactivated(stop);onBeforeUnmount(stop);
defineExpose({getValue,format});
</script>
<template><div class="code-editor" :style="{width}" :aria-busy="loading"><el-alert v-if="error" :title="error" type="error" :closable="false"/><textarea ref="host" :aria-label="label??s.t('iot.code')" :value="modelValue" readonly :style="{height,width:'100%'}"/></div></template>
<style scoped>.code-editor{min-width:0;width:100%;border:1px solid var(--el-border-color);border-radius:var(--radius-sm);overflow:hidden}.code-editor textarea{box-sizing:border-box;font-family:monospace}.code-editor :deep(.CodeMirror){color:var(--el-text-color-primary);background:var(--el-fill-color-blank);font-size:13px;max-width:100%}.code-editor :deep(.CodeMirror-gutters){background:var(--el-fill-color-light);border-color:var(--el-border-color)}.code-editor :deep(.CodeMirror-cursor){border-left-color:var(--el-text-color-primary)}</style>
