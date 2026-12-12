import {test} from 'node:test';
import assert from 'node:assert/strict';
import {defineComponent,h,ref,type Component} from 'vue';
import {RouterView} from 'vue-router';
import {fixture,route,all,reply} from './r09-fixture';
import {harness,type Reply} from './harness';
import {compileClient,mountMemory,settle,controlledGlobals,type MemoryNode} from './memory-renderer';
import {CODE_EDITOR,type CodeEditorFactory} from '../src/core/iot-sdk';

const Root=defineComponent({setup:()=>()=>h(RouterView)});
const compiled=new Map<string,Promise<Component>>();
function component(path:string){let result=compiled.get(path);if(!result){result=compileClient(path);compiled.set(path,result);}return result;}
function deferred<T>(){let resolve!:(value:T)=>void;const promise=new Promise<T>(done=>{resolve=done;});return{promise,resolve};}
async function editorFixture(){
 const f=fixture();await route(f);const language=ref<'javascript'|'groovy'>('javascript'),value=ref('original'),events:string[]=[],options:Parameters<CodeEditorFactory>[1][]=[],ports:typeof f.editors=[];
 const factory:CodeEditorFactory=async(host,option)=>{options.push(option);const port=await f.editorFactory(host,option);ports.push(port as typeof f.editors[number]);return port;};
 const Editor=await component('components/CodeEditor.vue'),m=await f.mount(defineComponent({setup:()=>()=>h(Editor,{modelValue:value.value,language:language.value,'onUpdate:modelValue':(v:string)=>{events.push(v);value.value=v;}})}));
 m.app.provide(CODE_EDITOR,factory);m.mount();await settle();return{f,m,language,value,events,options,ports};
}
test('R13回归：代码语言切换重建实际编辑器并释放原实例',async()=>{
 const c=await editorFixture();try{assert.equal(c.options[0]?.language,'javascript');c.language.value='groovy';await settle();assert.equal(c.options.at(-1)?.language,'groovy');assert.equal(c.ports[0]?.destroyed,true);assert.equal(c.ports.at(-1)?.content,'original');}finally{c.m.unmount();}
});
test('R13回归：已释放编辑器的迟到change不能写入新语言上下文',async()=>{
 const c=await editorFixture();try{const old=c.ports[0]!;c.language.value='groovy';await settle();old.change('late-old-context');await settle();assert.equal(c.value.value,'original');assert.deepEqual(c.events,[]);c.ports.at(-1)!.change('current-context');await settle();assert.equal(c.value.value,'current-context');}finally{c.m.unmount();}
});
type QuillProbe={image?:string;root:{innerHTML:string};listeners:Map<string,()=>void>};
function quill(){return (globalThis as unknown as {__r07Quill:QuillProbe[]}).__r07Quill.at(-1)!;}
function uploadInput(m:{container:MemoryNode}){const input=all(m.container).find(n=>n.type==='input'&&n.props.type==='file');assert.ok(input);return input;}
const fileEvent=()=>({target:{files:[new File(['image'],'original.png',{type:'image/png'})]}});
test('R13回归：富文本上传跨会话迟到不能插入旧用户图片',async()=>{
 const restore=controlledGlobals(),f=fixture(),pending=deferred<Reply>();await route(f);f.handlers.set('POST /common/upload',()=>pending.promise);const m=await f.mount(await component('components/RichEditor.vue'),{modelValue:'<p>original</p>'});m.mount();await settle();
 try{const editor=quill(),request=(uploadInput(m).props.onChange as (event:unknown)=>Promise<void>)(fileEvent());await settle();assert.equal(f.calls.filter(c=>c.url==='/common/upload').length,1);f.s.user.begin('next-session',f.storage);pending.resolve({body:{code:200,fileName:'/profile/old-session.png'}});await request;await settle();assert.equal(editor.image,undefined);}finally{pending.resolve(reply());m.unmount();restore();}
});
test('R13回归：富文本切只读后旧文件选择事件不能发上传请求',async()=>{
 const restore=controlledGlobals(),f=fixture(),readonly=ref(false);await route(f);f.handlers.set('POST /common/upload',()=>({body:{code:200,fileName:'/profile/image.png'}}));const Editor=await component('components/RichEditor.vue'),m=await f.mount(defineComponent({setup:()=>()=>h(Editor,{modelValue:'<p>original</p>',readonly:readonly.value})}));m.mount();await settle();
 try{const input=uploadInput(m);readonly.value=true;await settle();await (input.props.onChange as (event:unknown)=>Promise<void>)(fileEvent());assert.equal(f.calls.filter(c=>c.url==='/common/upload').length,0);}finally{m.unmount();restore();}
});
function passwordInputs(root:MemoryNode){return all(root).filter(n=>n.props.type==='password'&&typeof n.props['onUpdate:modelValue']==='function');}
function fillPassword(root:MemoryNode){const inputs=passwordInputs(root);assert.equal(inputs.length,3);['Old-123','New-456','New-456'].forEach((value,i)=>(inputs[i]!.props['onUpdate:modelValue'] as (value:string)=>void)(value));}
function submitPassword(root:MemoryNode){const form=all(root).find(n=>typeof n.props.onSubmit==='function');assert.ok(form);return (form.props.onSubmit as (event:unknown)=>Promise<void>)({preventDefault(){}});}
test('R13回归：强制改密表单连续提交只产生一个原API请求',async()=>{
 const f=fixture(),pending=deferred<Reply>();await route(f);f.s.user.requirePassword(f.storage);f.handlers.set('PUT /system/user/profile/updatePwd',()=>pending.promise);const m=await f.mount(await component('components/PasswordForm.vue'));m.mount();await settle();
 try{fillPassword(m.container);const first=submitPassword(m.container),second=submitPassword(m.container);await settle();const count=f.calls.filter(c=>c.url==='/system/user/profile/updatePwd').length;pending.resolve({body:{code:500,msg:'controlled refusal'}});await Promise.all([first,second]);assert.equal(count,1);}finally{pending.resolve(reply());m.unmount();}
});
test('R13回归：强制改密旧会话失败不污染新会话表单',async()=>{
 const f=fixture(),pending=deferred<Reply>();await route(f);f.s.user.requirePassword(f.storage);f.handlers.set('PUT /system/user/profile/updatePwd',()=>pending.promise);const m=await f.mount(await component('components/PasswordForm.vue'));m.mount();await settle();
 try{fillPassword(m.container);const request=submitPassword(m.container);await settle();f.s.user.begin('next-session',f.storage);await settle();pending.resolve({body:{code:500,msg:'old-session-refusal'}});await request;await settle();assert.equal(m.text().includes('old-session-refusal'),false);assert.ok(passwordInputs(m.container).every(n=>n.props.modelValue===''));}finally{pending.resolve(reply());m.unmount();}
});
test('R13回归：实际布局顶部开关展示动态父菜单而非固定入口',async()=>{
 const restore=controlledGlobals(),Layout=await component('layout/index.vue'),f=harness({token:'controlled-r13',components:{layout:Layout},menus:[{path:'/lab',component:'Layout',meta:{title:'Original group'},children:[{path:'work',component:'fixture/index',meta:{title:'Original child'}}]}]});await f.router.push('/lab/work');
 (f.s.preferences as unknown as {topNav:boolean}).topNav=true;const m=mountMemory(Root,f.s);try{m.mount();await settle();const nav=all(m.container).find(n=>n.type==='nav'&&String(n.props.class).includes('primary-nav'));assert.ok(nav);assert.ok(JSON.stringify(nav,(key,value)=>key==='parent'?undefined:value).includes('Original group'));}finally{m.unmount();restore();}
});
test('R13回归：实际外链标签切换持续保留同一iframe节点',async()=>{
 const restore=controlledGlobals(),Layout=await component('layout/index.vue'),Inner=await component('layout/InnerLink.vue'),f=harness({token:'controlled-r13',components:{layout:Layout},external:Inner,menus:[{path:'/frames',component:'Layout',children:[{path:'one',name:'One',component:'InnerLink',meta:{title:'One',link:'https://controlled.invalid/one?x=1#part'}},{path:'two',name:'Two',component:'InnerLink',meta:{title:'Two',link:'https://controlled.invalid/two'}}]}]});await f.router.push('/external/One');
 const m=mountMemory(Root,f.s);try{m.mount();await settle();const first=all(m.container).find(n=>n.type==='iframe');assert.ok(first);first.props.controlledState=37;await f.router.push('/external/Two');await settle();const frames=all(m.container).filter(n=>n.type==='iframe');assert.equal(frames.length,2);assert.ok(frames.includes(first));await f.router.push('/external/One');await settle();assert.equal(all(m.container).find(n=>n.type==='iframe'&&n.props.src==='https://controlled.invalid/one?x=1#part'),first);assert.equal(first.props.controlledState,37);}finally{m.unmount();restore();}
});
