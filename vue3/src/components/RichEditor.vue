<script setup lang="ts">
import { onMounted,onActivated,onDeactivated,onBeforeUnmount,ref,watch,computed } from 'vue';
import type Quill from 'quill';
import { useServices } from '../core/services';
import { sanitizeRichText } from '../utils/sanitize';
import { entity,text } from '../types/admin';
import 'quill/dist/quill.snow.css';
const props=withDefaults(defineProps<{modelValue:string;readonly?:boolean;minHeight?:number;contextKey?:unknown}>(),{minHeight:220}),emit=defineEmits<{'update:modelValue':[value:string]}>(),s=useServices(),element=ref<HTMLElement>(),fileInput=ref<HTMLInputElement>(),error=ref('');
let editor:Quill|undefined,active=true,updating=false,version=0,starting=false;
const loading=ref(false),canWrite=computed(()=>!props.readonly&&!!s.user.token&&s.user.ready&&!s.user.needChangePwd);
function write(value:string){if(editor){updating=true;editor.clipboard.dangerouslyPasteHTML(sanitizeRichText(value),'silent');updating=false;}}
function changed(){if(editor&&!updating&&active&&canWrite.value){const clean=sanitizeRichText(editor.root.innerHTML);if(clean!==editor.root.innerHTML)write(clean);emit('update:modelValue',clean);}}
function paste(event:ClipboardEvent){const html=event.clipboardData?.getData('text/html');if(!active||!html||!editor||!canWrite.value)return;event.preventDefault();event.stopImmediatePropagation();const selection=editor.getSelection(true);editor.clipboard.dangerouslyPasteHTML(selection?.index??editor.getLength(),sanitizeRichText(html),'user');}
/** 图片通过同一认证工厂上传，不预存令牌或绕过改密/会话门禁。 */
async function upload(event:Event){
 const input=event.target as HTMLInputElement,file=input.files?.[0];if(!active||!file||!canWrite.value||!editor)return;
 const epoch=s.user.epoch,ticket=version,owner=editor,context=props.contextKey;error.value='';
 const current=()=>active&&canWrite.value&&epoch===s.user.epoch&&ticket===version&&owner===editor&&context===props.contextKey;
 try{
  if(!/^image\/(png|jpeg|gif|webp)$/.test(file.type)||file.size>5*1024*1024)throw Error(s.t('validation.fileImage'));
  const data=new FormData();data.append('file',file);
  const result=await s.http.request<{code:number;fileName?:string}>({url:'/common/upload',method:'POST',data});
  if(!current())return;
  const path=text(entity(result).fileName);if(!path.startsWith('/profile/'))throw Error(s.t('request.failed'));
  const index=owner.getSelection(true)?.index??owner.getLength();owner.insertEmbed(index,'image',s.http.baseURL.replace(/\/$/,'')+path,'user');owner.setSelection(index+1,0,'silent');
 }catch(cause){if(current())error.value=cause instanceof Error?cause.message:s.t('request.failed');}
 finally{input.value='';}
}
async function start(){if(!active||editor||starting||!element.value||!s.user.token||!s.user.ready||s.user.needChangePwd)return;const ticket=++version;starting=true;loading.value=true;error.value='';try{const {default:Editor}=await import('quill');if(!active||ticket!==version||!element.value)return;editor=new Editor(element.value,{theme:'snow',readOnly:props.readonly,placeholder:s.t('admin.content'),modules:{toolbar:[['bold','italic','underline','strike'],['blockquote','code-block'],[{list:'ordered'},{list:'bullet'}],[{indent:'-1'},{indent:'+1'}],[{size:['small',false,'large','huge']}],[{header:[1,2,3,4,5,6,false]}],[{color:[]},{background:[]}],[{align:[]}],['clean'],['link','image']]}});editor.root.addEventListener('paste',paste,true);write(props.modelValue);editor.on('text-change',changed);const toolbar=editor.getModule('toolbar') as {addHandler(name:string,handler:()=>void):void};toolbar.addHandler('image',()=>{if(canWrite.value&&ticket===version)fileInput.value?.click();});}catch{if(active&&ticket===version)error.value=s.t('request.failed');}finally{if(ticket===version){starting=false;loading.value=false;}}}
watch(()=>props.modelValue,value=>{if(editor&&sanitizeRichText(editor.root.innerHTML)!==value)write(value);});watch(()=>props.readonly,value=>editor?.enable(!value&&canWrite.value));
function dispose(){
 version++;starting=false;loading.value=false;
 if(editor){editor.root.removeEventListener('paste',paste,true);editor.off('text-change',changed);editor.enable(false);const toolbar=editor.getModule('toolbar') as {container?:HTMLElement};toolbar.container?.remove();editor=undefined;if(element.value)element.value.textContent='';}
}
function stop(){active=false;dispose();}
watch(()=>[s.user.epoch,s.user.ready,s.user.needChangePwd,props.contextKey],()=>{dispose();error.value='';void start();},{flush:'sync'});
onMounted(start);onActivated(()=>{active=true;void start();});onDeactivated(stop);onBeforeUnmount(stop);
</script>
<template><div class="rich-editor" :aria-busy="loading"><el-alert v-if="error" :title="error" type="error" :closable="false" /><input ref="fileInput" type="file" accept="image/png,image/jpeg,image/gif,image/webp" hidden :disabled="!canWrite" @change="upload" /><div ref="element" :style="{minHeight:minHeight+'px'}" /></div></template>
