import { createRequire } from 'node:module';
import { defineComponent,h,watch,onBeforeUnmount,type App } from 'vue';
import type TreeStoreType from 'element-plus/es/components/tree/src/model/tree-store';
import type { Entity } from '../src/types/admin';
import type { Id } from '../src/types';
const {default:TreeStore}=createRequire(import.meta.url)('element-plus/lib/components/tree/src/model/tree-store.js') as {default:typeof TreeStoreType};
export interface TreeHandle {store:TreeStoreType;disposed:boolean;check(key:Id,value:boolean):void;}
/** 仅替换树的DOM外壳；选择、半选、回写、数据重建全部调用当前锁定Element Plus的真实TreeStore。 */
export function installTreeState(app:App){
  const handles:TreeHandle[]=[];
  app.component('ElTree',defineComponent({props:['data','checkStrictly','defaultCheckedKeys','defaultExpandAll'],emits:['check'],setup(props,{emit,expose,attrs}){
    const store=new TreeStore({key:'id',data:props.data??[],props:{children:'children',label:'label',disabled:'disabled'},lazy:false,checkStrictly:Boolean(props.checkStrictly),checkDescendants:false,autoExpandParent:false,defaultExpandAll:Boolean(props.defaultExpandAll),defaultCheckedKeys:props.defaultCheckedKeys??[]});store.initialize();
    const handle:TreeHandle={store,disposed:false,check(key,value){store.setChecked(key,value,!store.checkStrictly);emit('check',store.getNode(key)?.data,{checkedKeys:store.getCheckedKeys(),halfCheckedKeys:store.getHalfCheckedKeys()});}};handles.push(handle);
    watch(()=>props.data,value=>store.setData(value??[]));watch(()=>props.checkStrictly,value=>{store.checkStrictly=Boolean(value);},{flush:'sync'});watch(()=>props.defaultCheckedKeys,value=>store.setDefaultCheckedKey(value??[]));
    expose({setCheckedKeys:store.setCheckedKeys.bind(store),setChecked:store.setChecked.bind(store),getCheckedKeys:store.getCheckedKeys.bind(store),getHalfCheckedKeys:store.getHalfCheckedKeys.bind(store),getNode:store.getNode.bind(store),filter:store.filter.bind(store)});
    onBeforeUnmount(()=>{handle.disposed=true;});
    return()=>h('div',attrs,store._getAllNodes().map(node=>h('span',String((node.data as Entity).label??''))));
  }}));
  return {handles,current(){const value=handles.filter(handle=>!handle.disposed).at(-1);if(!value)throw Error('Tree not mounted');return value;}};
}
