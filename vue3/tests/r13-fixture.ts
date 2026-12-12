import assert from 'node:assert/strict';
import {isVNode,type VNode,type Component} from 'vue';
import {compileClient,settle,type MemoryNode} from './memory-renderer';
import {all,buttons,click} from './r09-fixture';
export {settle,all,click};
const compiled=new Map<string,Promise<Component>>();
export function component(path:string){let value=compiled.get(path);if(!value){value=compileClient(path);compiled.set(path,value);}return value;}
export function deferred<T>(){let resolve!:(value:T)=>void;const promise=new Promise<T>(done=>{resolve=done;});return{promise,resolve};}
export function button(root:MemoryNode,label:string){const matches=buttons(root,label).filter(node=>node.props.disabled!==true);assert.ok(matches.length,'实际按钮 '+label);return matches.at(-1)!;}
export async function press(root:MemoryNode,label:string){await click(button(root,label));}
export function update(node:MemoryNode,value:unknown){const handler=node.props['onUpdate:modelValue'];assert.equal(typeof handler,'function');(handler as (value:unknown)=>void)(value);}
export function componentNodes(view:unknown){
 const found:VNode[]=[],seen=new Set<VNode>();function visit(node:VNode){if(seen.has(node))return;seen.add(node);if(node.component){found.push(node);visit(node.component.subTree);}if(Array.isArray(node.children))for(const child of node.children)if(isVNode(child))visit(child);}
 visit((view as {$:{subTree:VNode}}).$.subTree);return found;
}
export function componentNode(view:unknown,name:string){const found=componentNodes(view).find(node=>{const t=node.component!.type;return t.name===name||(t as {__name?:string}).__name===name;});assert.ok(found,'实际组件 '+name);return found;}
export function frameNodes(root:MemoryNode){return all(root).filter(node=>node.type==='iframe');}
export function visible(node:MemoryNode):boolean{return node.style.display!=='none'&&(!node.parent||visible(node.parent));}
