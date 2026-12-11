import {test} from 'node:test';
import assert from 'node:assert/strict';
import {isVNode,type VNode,type Component} from 'vue';
import {fixture,reply,route,controlledDevice,all,buttons,click} from './r09-fixture';
import {compileClient,settle,type MemoryNode} from './memory-renderer';
import type {Entity} from '../src/types/admin';
import type {DeviceContext} from '../src/core/iot-mqtt';
import type {Reply} from './harness';

const ordinaryTabs=[
 {name:'deviceMonitor',component:'device-monitor',request:undefined},
 {name:'deviceTimer',component:'device-timer',request:'/iot/job/list'},
 {name:'deviceLog',component:'device-log',request:'/iot/event/list'},
 {name:'deviceFunction',component:'device-functionlog',request:'/iot/log/list'},
] as const;
const sip:Entity={...controlledDevice,deviceType:3,transport:'GB28181',status:1,serialNumber:'11010100002000000001'};
let compiled:Promise<Component>|undefined;
interface View {active:string;form:Entity;context:DeviceContext;$:{subTree:VNode};chooseProduct(row:Entity):void;}
function names(v:View){
 const result=new Set<string>(),visited=new Set<VNode>();
 function visit(node:VNode){if(visited.has(node))return;visited.add(node);if(node.component){const type=node.component.type as {name?:string;__name?:string};result.add(type.name??type.__name??'');visit(node.component.subTree);}if(Array.isArray(node.children))for(const child of node.children)if(isVNode(child))visit(child);}
 visit(v.$.subTree);return result;
}
function panes(container:MemoryNode){return all(container).map(node=>node.props.name).filter((name):name is string=>typeof name==='string');}
function uiTab(view:View,name:string){
 let handler:((value:string)=>void)|undefined;const seen=new Set<VNode>();
 function visit(node:VNode){if(seen.has(node))return;seen.add(node);const props=node.component?.type.props;if(Array.isArray(props)&&props.length===1&&props[0]==='modelValue'&&typeof node.props?.['onUpdate:modelValue']==='function')handler=node.props['onUpdate:modelValue'] as (value:string)=>void;if(node.component)visit(node.component.subTree);if(Array.isArray(node.children))for(const child of node.children)if(isVNode(child))visit(child);}
 visit(view.$.subTree);assert.ok(handler,'缺少生产ElTabs VNode事件');handler(name);
}
function forbidden(f:ReturnType<typeof fixture>){return f.calls.filter(call=>/^\/iot\/(job|event|log)\//.test(call.url??''));}
function setup(device:Entity=sip,permissions=['*:*:*']){
 const f=fixture(permissions,['general']);
 f.handlers.set('GET /iot/device/7',()=>reply(device));
 f.handlers.set('GET /iot/deviceUser/7/1',()=>reply({userId:1,perms:'timer,log,monitor,share'}));
 f.handlers.set('GET /iot/deviceUser/8/1',()=>reply({userId:1,perms:'timer,log,monitor,share'}));
 f.handlers.set('GET /iot/deviceUser/9/1',()=>reply({userId:1,perms:'timer,log,monitor,share'}));
 return f;
}
async function mount(f:ReturnType<typeof setup>,query=''){
 await route(f,'/fixture?deviceId=7'+query);
 const m=await f.mount(await (compiled??=compileClient('views/iot/device/device-edit.vue','')));
 const v=m.mount() as unknown as View;await settle();return{m,v};
}
function noOrdinary(v:View,f:ReturnType<typeof setup>){for(const tab of ordinaryTabs)assert.equal(names(v).has(tab.component),false,tab.component+'不应挂载');assert.equal(names(v).has('running-status'),false);assert.equal(forbidden(f).length,0,'SIP不应发普通任务/事件/功能日志请求');assert.equal(f.connections.length,0,'SIP不应启动MQTT');}

for(const owner of [1,0])for(const tab of ordinaryTabs){
 test('R12-RV01 SIP '+(owner?'owner':'shared')+'深链接拒绝普通页签 '+tab.name,async()=>{
  const f=setup({...sip,isOwner:owner}),{m,v}=await mount(f,'&activeName='+tab.name);
  try{assert.equal(f.router.currentRoute.value.query.activeName,tab.name);assert.equal(v.active,'basic');assert.equal(panes(m.container).includes(tab.name),false);noOrdinary(v,f);}finally{m.unmount();}
 });
}
for(const owner of [1,0])test('R12-RV01 SIP '+(owner?'owner':'shared')+'旧deviceFuncLog查询保持原值且拒绝普通组件',async()=>{
 const f=setup({...sip,isOwner:owner}),{m,v}=await mount(f,'&activeName=deviceFuncLog');
 try{assert.equal(f.router.currentRoute.value.query.activeName,'deviceFuncLog');assert.equal(v.active,'basic');noOrdinary(v,f);}finally{m.unmount();}
});
for(const tab of ordinaryTabs)test('R12-RV01 SIP旧ElTabs事件不能绕过类型边界 '+tab.name,async()=>{
 const f=setup(),{m,v}=await mount(f);
 try{uiTab(v,tab.name);await settle();assert.equal(v.active,'basic');noOrdinary(v,f);}finally{m.unmount();}
});
for(const tab of ordinaryTabs)test('R12-RV01 SIP活动状态异常值仍不能挂载 '+tab.name,async()=>{
 const f=setup(),{m,v}=await mount(f);
 try{v.active=tab.name;await settle();noOrdinary(v,f);}finally{m.unmount();}
});
for(const name of ['runningStatus',...ordinaryTabs.map(tab=>tab.name),'deviceFuncLog'])test('R12-RV01 普通设备原深链接及生产子组件保持 '+name,async()=>{
 const f=setup({...controlledDevice,deviceType:1,transport:'MQTT'}),{m,v}=await mount(f,'&activeName='+name);
 try{const canonical=name==='deviceFuncLog'?'deviceFunction':name;assert.equal(v.active,canonical);assert.equal(f.router.currentRoute.value.query.activeName,name);const expected=canonical==='runningStatus'?'running-status':ordinaryTabs.find(tab=>tab.name===canonical)!.component;assert.equal(names(v).has(expected),true);assert.equal(f.connections.length,1);const endpoint=ordinaryTabs.find(tab=>tab.name===canonical)?.request;if(endpoint)assert.ok(f.calls.some(call=>call.url===endpoint));}finally{m.unmount();assert.ok(f.clients.every(client=>client.closed));}
});
test('R12-RV01 普通监测实际开始和停止沿当前MQTT Topic，SIP不存在该控件',async()=>{
 const f=setup({...controlledDevice,deviceType:1,transport:'MQTT'}),{m,v}=await mount(f,'&activeName=deviceMonitor');
 try{await click(buttons(m.container,f.s.t('iot.startMonitor'))[0]!);assert.match(f.clients[0]!.published[0]!.topic,/^\/9\/SERIAL7\/monitor\/get$/);assert.ok(JSON.parse(f.clients[0]!.published[0]!.payload).count>0);await click(buttons(m.container,f.s.t('iot.stopMonitor'))[0]!);assert.equal(JSON.parse(f.clients[0]!.published.at(-1)!.payload).count,0);assert.equal(v.active,'deviceMonitor');}finally{m.unmount();}
});
test('R12-RV01 同一父实例普通到SIP再到普通，不产生SIP普通任务请求或残留MQTT',async()=>{
 const f=setup({...controlledDevice,deviceType:1,transport:'MQTT'});f.handlers.set('GET /iot/device/8',()=>reply({...sip,deviceId:8}));f.handlers.set('GET /iot/device/9',()=>reply({...controlledDevice,deviceId:9,deviceType:1,transport:'MQTT'}));
 const {m,v}=await mount(f,'&activeName=deviceTimer');
 try{assert.ok(names(v).has('device-timer'));assert.equal(f.connections.length,1);await f.router.push('/fixture?deviceId=8&activeName=deviceTimer');await settle();assert.equal(v.form.deviceId,8);assert.equal(v.active,'basic');assert.equal(names(v).has('device-timer'),false);assert.ok(f.clients.every(client=>client.closed));assert.equal(f.connections.length,1);assert.equal(f.calls.some(call=>call.url==='/iot/job/list'&&Number(call.params.deviceId)===8),false);await f.router.push('/fixture?deviceId=9&activeName=deviceTimer');await settle();assert.equal(v.form.deviceId,9);assert.equal(v.active,'deviceTimer');assert.ok(names(v).has('device-timer'));assert.equal(f.connections.length,2);assert.ok(f.calls.some(call=>call.url==='/iot/job/list'&&Number(call.params.deviceId)===9));}finally{m.unmount();assert.ok(f.clients.every(client=>client.closed));}
});
test('R12-RV01 SIP合法分享列表和基本资料入口保留',async()=>{
 const f=setup(),{m,v}=await mount(f,'&activeName=deviceUser');
 try{assert.equal(v.active,'deviceUser');assert.ok(panes(m.container).includes('deviceUser'));assert.ok(names(v).has('device-user'));assert.ok(f.calls.some(call=>call.url==='/iot/deviceUser/list'&&Number(call.params.deviceId)===7));noOrdinary(v,f);uiTab(v,'basic');await settle();assert.equal(v.active,'basic');assert.ok(buttons(m.container,f.s.t('iot.connection')).length);assert.ok(buttons(m.container,f.s.t('iot.generateSerial')).length);}finally{m.unmount();}
});
test('R12-RV01 普通共享设备保持monitor/timer/log原权限，SIP只保留合法分享',async()=>{
 const f=setup({...controlledDevice,deviceType:1,isOwner:0,transport:'MQTT'});f.handlers.set('GET /iot/deviceUser/7/1',()=>reply({userId:1,perms:'log,share'}));f.handlers.set('GET /iot/device/8',()=>reply({...sip,deviceId:8,isOwner:0}));const {m,v}=await mount(f,'&activeName=deviceTimer');
 try{assert.equal(v.active,'basic');assert.equal(panes(m.container).includes('deviceTimer'),false);assert.equal(panes(m.container).includes('deviceMonitor'),false);uiTab(v,'deviceFuncLog');await settle();assert.equal(v.active,'deviceFunction');assert.ok(names(v).has('device-functionlog'));await f.router.push('/fixture?deviceId=8&activeName=deviceUser');await settle();assert.equal(v.active,'deviceUser');assert.ok(names(v).has('device-user'));assert.equal(f.calls.some(call=>/^\/iot\/(job|event|log)\//.test(call.url??'')&&Number(call.params.deviceId)===8),false);assert.equal(panes(m.container).includes('deviceLog'),false);}finally{m.unmount();}
});
test('R12-RV01 撤回查询权限后移除活动普通子页，旧分享或请求不得重新挂载',async()=>{
 const f=setup({...controlledDevice,deviceType:1,transport:'MQTT'}),{m,v}=await mount(f,'&activeName=deviceTimer');
 try{assert.ok(names(v).has('device-timer'));f.s.user.permissions=['iot:device:list'];await settle();assert.equal(v.active,'basic');assert.equal(names(v).has('device-timer'),false);assert.ok(f.clients.every(client=>client.closed));uiTab(v,'deviceTimer');await settle();assert.equal(names(v).has('device-timer'),false);}finally{m.unmount();}
});
test('R12-RV01 详情读取失败或未保存上下文均不挂普通子页',async()=>{
 const f=setup();f.handlers.set('GET /iot/device/7',()=>({body:{code:500,msg:'CONTROLLED-DEVICE-FAILURE'}}));const {m,v}=await mount(f,'&activeName=deviceTimer');
 try{assert.equal(v.active,'basic');noOrdinary(v,f);assert.ok(f.errors.some(value=>value.includes('CONTROLLED-DEVICE-FAILURE')));await f.router.push('/fixture?deviceId=0&activeName=deviceLog');await settle();assert.equal(v.form.deviceId,0);assert.equal(v.active,'basic');noOrdinary(v,f);}finally{m.unmount();}
});
test('R12-RV01 SDK冻结深链接仍有说明且不启动播放器或PTZ',async()=>{
 const f=setup(),{m,v}=await mount(f,'&activeName=videoLive');
 try{assert.equal(f.router.currentRoute.value.query.activeName,'videoLive');assert.equal(v.active,'basic');assert.ok(m.text().includes(f.s.t('sipUi.playerDeferred')));assert.equal(f.calls.some(call=>/\/(player|ptz)\//.test(call.url??'')),false);assert.equal(names(v).has('player'),false);noOrdinary(v,f);}finally{m.unmount();}
});
test('R12-RV01 当前普通设备切换为SIP产品立即停MQTT并卸载普通业务组件',async()=>{
 const f=setup({...controlledDevice,deviceType:1,status:1,transport:'MQTT'}),{m,v}=await mount(f,'&activeName=deviceTimer');
 try{assert.ok(names(v).has('device-timer'));assert.equal(f.clients[0]!.closed,false);v.chooseProduct({productId:10,productName:'原SIP产品',deviceType:3,transport:'GB28181'});await settle();assert.equal(v.form.deviceType,3);assert.equal(v.active,'basic');assert.ok(f.clients.every(client=>client.closed));assert.equal(names(v).has('device-timer'),false);const before=f.calls.length;uiTab(v,'deviceTimer');await settle();assert.equal(f.calls.length,before);}finally{m.unmount();}
});

test('R12-RV01 SIP共享读取者没有share写权限仍可查看原分享列表',async()=>{const f=setup({...sip,isOwner:0});f.handlers.set('GET /iot/deviceUser/7/1',()=>reply({userId:1,perms:'temperature'}));const {m,v}=await mount(f,'&activeName=deviceUser');try{assert.equal(v.active,'deviceUser');assert.ok(names(v).has('device-user'));assert.ok(f.calls.some(call=>call.url==='/iot/deviceUser/list'));noOrdinary(v,f);}finally{m.unmount();}});
