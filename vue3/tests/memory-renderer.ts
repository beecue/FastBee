import { build, type Plugin } from 'esbuild';
import { parse, compileScript, compileTemplate } from '@vue/compiler-sfc';
import { createRenderer, defineComponent, h, inject, provide, nextTick, type App, type Component } from 'vue';
import { readFile, writeFile, mkdir } from 'node:fs/promises';
import { resolve, dirname, basename } from 'node:path';
import { pathToFileURL } from 'node:url';
import type { Services } from '../src/core/services';
import { SERVICES } from '../src/core/services';
import { flush } from './harness';
import '../src/utils/sanitize';
const root=resolve(import.meta.dirname,'..');
let serial=0;
/** 编译真实生产SFC；仅替换图表SDK，Vue/路由/服务使用同一真实模块实例。 */
export async function compileClient(filename:string, mapKey='controlled-key'):Promise<Component> {
  const plugin:Plugin={name:'r06-controlled-client',setup(builder){
    builder.onResolve({filter:/core\/services$/},args=>({path:pathToFileURL(resolve(args.resolveDir,args.path+'.ts')).href,external:true}));
    builder.onResolve({filter:/utils\/sanitize$/},args=>({path:pathToFileURL(resolve(args.resolveDir,args.path+'.ts')).href,external:true}));
    builder.onResolve({filter:/^element-plus$/},args=>({path:args.path,namespace:'controlled-message'}));
    builder.onLoad({filter:/.*/,namespace:'controlled-message'},()=>({contents:'export const ElMessageBox={confirm:async()=>{}};',loader:'js'}));
    builder.onResolve({filter:/^echarts\//},args=>({path:args.path,namespace:'controlled-chart'}));
    builder.onLoad({filter:/.*/,namespace:'controlled-chart'},()=>({contents:'export const PieChart={},TooltipComponent={},LegendComponent={},CanvasRenderer={}; export function use(){} export function init(){return {setOption(){},resize(){},dispose(){}}}',loader:'js'}));
    builder.onResolve({filter:/\.(css|scss)$/},args=>({path:args.path,namespace:'empty-style'}));
    builder.onLoad({filter:/.*/,namespace:'empty-style'},()=>({contents:'',loader:'js'}));
    builder.onLoad({filter:/\.(gif|jpg|png)$/},args=>({contents:'export default '+JSON.stringify('/assets/'+basename(args.path)),loader:'js'}));
    builder.onLoad({filter:/\.vue$/},async args=>{
      const {descriptor,errors}=parse(await readFile(args.path,'utf8'),{filename:args.path});if(errors.length)throw Error(String(errors));
      const id='r06-'+basename(args.path).replace(/\W/g,''),script=descriptor.script||descriptor.scriptSetup?compileScript(descriptor,{id}):undefined;
      const template=compileTemplate({source:descriptor.template?.content??'',filename:args.path,id,compilerOptions:{bindingMetadata:script?.bindings}});if(template.errors.length)throw Error(String(template.errors));
      return {contents:(script?.content.replace('export default','const __component =')??'const __component = {};')+'\n'+template.code+'\n__component.render=render;export default __component;',loader:'ts',resolveDir:dirname(args.path)};
    });
  }};
  const output=await build({entryPoints:[resolve(root,'src',filename)],bundle:true,write:false,platform:'node',format:'esm',packages:'external',plugins:[plugin],define:{'import.meta.env':JSON.stringify({VITE_APP_BASE_API:'/prod-api',VITE_APP_BAIDU_AK:mapKey})}});
  const directory=resolve(root,'.checks/r06/modules');await mkdir(directory,{recursive:true});const file=resolve(directory,'sfc-'+serial+++'.mjs');await writeFile(file,output.outputFiles[0]!.contents);
  return (await import(pathToFileURL(file).href)).default as Component;
}
export interface MemoryNode { type:string; text:string; props:Record<string,unknown>; children:MemoryNode[]; parent:MemoryNode|null; }
function node(type:string,text=''):MemoryNode{return {type,text,props:{},children:[],parent:null};}
export function textOf(value:MemoryNode):string{return value.text+value.children.map(textOf).join(' ');}
const rowKey=Symbol('controlled-table-row');
const TableRow=defineComponent({props:['row'],setup(props,{slots}){provide(rowKey,props.row);return()=>h('div',slots.default?.());}});
function installUi(app:App<MemoryNode>) {
  for(const name of ['ElForm','ElFormItem','ElButton','ElInput','ElCheckbox','ElAlert','ElEmpty','ElSkeleton','ElResult','ElDescriptions','ElDescriptionsItem','ElTag','ElPopover','ElDialog','ElDrawer','ElMenu','ElSubMenu','ElMenuItem','ElDropdown','ElDropdownMenu','ElDropdownItem','ElAvatar','ElIcon','ElBreadcrumb','ElBreadcrumbItem','ElSwitch','ElSelect','ElOption']) {
    app.component(name,defineComponent({name,inheritAttrs:false,setup(_,{attrs,slots}){return()=>h(name==='ElButton'?'button':'div',attrs,[String(attrs.label??attrs.title??attrs.description??''),slots.default?.(),slots.reference?.(),slots.extra?.()]);}}));
  }
  app.component('ElTable',defineComponent({props:['data'],setup(props,{slots}){return()=>h('div',(props.data??[]).map((row:unknown,index:number)=>h(TableRow,{row,key:index},slots)));}}));
  app.component('ElTableColumn',defineComponent({setup(_,{attrs,slots}){const row=inject<Record<string,unknown>>(rowKey,{});return()=>h('div',[String(attrs.label??''),slots.default?.({row})??String(row[String(attrs.prop)]??'')]);}}));
  app.directive('loading',{});
}
/** Vue官方内存渲染API：实际挂载/卸载/KeepAlive生命周期，不创建端口或浏览器。 */
export function mountMemory(component:Component,s:Services,props:Record<string,unknown>={}) {
  const renderer=createRenderer<MemoryNode,MemoryNode>({
    createElement:type=>node(type),createText:text=>node('#text',text),createComment:text=>node('#comment',text),
    setText:(element,text)=>{element.text=text;},setElementText:(element,text)=>{element.text=text;element.children=[];},
    parentNode:element=>element.parent,nextSibling:element=>{const list=element.parent?.children??[];return list[list.indexOf(element)+1]??null;},
    patchProp:(element,key,_previous,value)=>{element.props[key]=value;},
    insert:(element,parent,anchor)=>{if(element.parent){const siblings=element.parent.children;siblings.splice(siblings.indexOf(element),1);}element.parent=parent;const index=anchor?parent.children.indexOf(anchor):-1;parent.children.splice(index<0?parent.children.length:index,0,element);},
    remove:element=>{if(element.parent){const siblings=element.parent.children;siblings.splice(siblings.indexOf(element),1);element.parent=null;}},
  });
  const container=node('root'),app=renderer.createApp(component,props);app.use(s.i18n).use(s.router).provide(SERVICES,s);installUi(app);
  return {app,container,mount:()=>app.mount(container),unmount:()=>app.unmount(),text:()=>textOf(container)};
}
export async function settle(){for(let i=0;i<4;i++){await flush();await nextTick();}}
export function controlledGlobals(bmap?:unknown){
  const oldWindow=Object.getOwnPropertyDescriptor(globalThis,'window'),oldDocument=Object.getOwnPropertyDescriptor(globalThis,'document'),oldObserver=Object.getOwnPropertyDescriptor(globalThis,'ResizeObserver');
  Object.defineProperty(globalThis,'window',{configurable:true,value:{BMap:bmap,innerWidth:1440,addEventListener(){},removeEventListener(){}}});
  Object.defineProperty(globalThis,'document',{configurable:true,value:{documentElement:{lang:'',classList:{toggle(){}}},fullscreenElement:null}});
  Object.defineProperty(globalThis,'ResizeObserver',{configurable:true,value:class{observe(){}disconnect(){}}});
  return()=>{for(const [key,descriptor] of [['window',oldWindow],['document',oldDocument],['ResizeObserver',oldObserver]] as const){if(descriptor)Object.defineProperty(globalThis,key,descriptor);else Reflect.deleteProperty(globalThis,key);}};
}
