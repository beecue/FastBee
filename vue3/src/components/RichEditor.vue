<script setup lang="ts">
import { onMounted,onBeforeUnmount,ref,watch } from 'vue';
import type Quill from 'quill';
import { useServices } from '../core/services';
import { sanitizeRichText } from '../utils/sanitize';
import { entity,text } from '../types/admin';
import 'quill/dist/quill.snow.css';
const props=withDefaults(defineProps<{modelValue:string;readonly?:boolean;minHeight?:number}>(),{minHeight:220}),emit=defineEmits<{'update:modelValue':[value:string]}>(),s=useServices(),element=ref<HTMLElement>(),fileInput=ref<HTMLInputElement>(),error=ref('');
let editor:Quill|undefined,active=true,updating=false;
function write(value:string){if(editor){updating=true;editor.clipboard.dangerouslyPasteHTML(sanitizeRichText(value),'silent');updating=false;}}
function changed(){if(editor&&!updating){const clean=sanitizeRichText(editor.root.innerHTML);if(clean!==editor.root.innerHTML)write(clean);emit('update:modelValue',clean);}}
function paste(event:ClipboardEvent){const html=event.clipboardData?.getData('text/html');if(!html||!editor)return;event.preventDefault();event.stopImmediatePropagation();const selection=editor.getSelection(true);editor.clipboard.dangerouslyPasteHTML(selection?.index??editor.getLength(),sanitizeRichText(html),'user');}
/** 图片通过同一认证工厂上传，不预存令牌或绕过改密/会话门禁。 */
async function upload(event:Event){const file=(event.target as HTMLInputElement).files?.[0];if(!file)return;try{if(!/^image\/(png|jpeg|gif|webp)$/.test(file.type)||file.size>5*1024*1024)throw Error(s.t('validation.fileImage'));const data=new FormData();data.append('file',file);const result=await s.http.request<{code:number;fileName?:string}>({url:'/common/upload',method:'POST',data});if(!active||!editor)return;const path=text(entity(result).fileName);if(!path.startsWith('/profile/'))throw Error(s.t('request.failed'));const index=editor.getSelection(true)?.index??editor.getLength();editor.insertEmbed(index,'image',s.http.baseURL.replace(/\/$/,'')+path,'user');editor.setSelection(index+1,0,'silent');}catch(cause){error.value=cause instanceof Error?cause.message:s.t('request.failed');}finally{if(fileInput.value)fileInput.value.value='';}}
onMounted(async()=>{try{const {default:Editor}=await import('quill');if(!active||!element.value)return;editor=new Editor(element.value,{theme:'snow',readOnly:props.readonly,placeholder:s.t('admin.content'),modules:{toolbar:[['bold','italic','underline','strike'],['blockquote','code-block'],[{list:'ordered'},{list:'bullet'}],[{indent:'-1'},{indent:'+1'}],[{size:['small',false,'large','huge']}],[{header:[1,2,3,4,5,6,false]}],[{color:[]},{background:[]}],[{align:[]}],['clean'],['link','image']]}});editor.root.addEventListener('paste',paste,true);write(props.modelValue);editor.on('text-change',changed);const toolbar=editor.getModule('toolbar') as {addHandler(name:string,handler:()=>void):void};toolbar.addHandler('image',()=>fileInput.value?.click());}catch{error.value=s.t('request.failed');}});
watch(()=>props.modelValue,value=>{if(editor&&sanitizeRichText(editor.root.innerHTML)!==value)write(value);});watch(()=>props.readonly,value=>editor?.enable(!value));
onBeforeUnmount(()=>{active=false;editor?.root.removeEventListener('paste',paste,true);editor?.off('text-change',changed);editor=undefined;});
</script>
<template><div class="rich-editor"><el-alert v-if="error" :title="error" type="error" :closable="false" /><input ref="fileInput" type="file" accept="image/png,image/jpeg,image/gif,image/webp" hidden @change="upload" /><div ref="element" :style="{minHeight:minHeight+'px'}" /></div></template>
