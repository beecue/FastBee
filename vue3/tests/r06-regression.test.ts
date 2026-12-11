import { test } from 'node:test';
import assert from 'node:assert/strict';
import { defineComponent, h, ref, onUnmounted, nextTick, KeepAlive, type Ref } from 'vue';
import { RouterView } from 'vue-router';
import { harness, info } from './harness';
import { compileClient, mountMemory, settle, controlledGlobals } from './memory-renderer';
const devices=[
  {deviceId:11,deviceName:'<img src=x onerror=alert(1)>',serialNumber:'SERIAL-11',status:1,isShadow:1,productName:'Sensor-A',firmwareVersion:1.2,activeTime:'2026-12-01',locationWay:1,networkAddress:'Lab-A',longitude:120,latitude:30},
  {deviceId:12,deviceName:'Disabled',serialNumber:'SERIAL-12',status:'2',isShadow:'0',productName:'Sensor-B',firmwareVersion:'2.3',activeTime:null,locationWay:'2',networkAddress:'Lab-B',longitude:'121',latitude:'31'},
  {deviceId:13,deviceName:'Online',status:3,locationWay:3,longitude:0,latitude:0},
  {deviceId:14,deviceName:'Offline',status:4,locationWay:0,longitude:122,latitude:32},
  {deviceId:15,deviceName:'No coordinates',status:'3',longitude:'',latitude:null},
];
function mapSdk(){
  const maps:Array<{overlays:Marker[];clears:number;scroll:boolean}>=[],markers:Marker[]=[];
  class Marker {listeners=new Map<string,Set<()=>void>>();label?:Label;title='';constructor(public point:unknown){markers.push(this);}setLabel(label:Label){this.label=label;}setTitle(title:string){this.title=title;}addEventListener(name:string,callback:()=>void){const list=this.listeners.get(name)??new Set();list.add(callback);this.listeners.set(name,list);}removeEventListener(name:string,callback:()=>void){this.listeners.get(name)?.delete(callback);}fire(name:string){for(const fn of this.listeners.get(name)??[])fn();}}
  class Label {style:Record<string,unknown>={};constructor(public content:string){}setStyle(style:Record<string,unknown>){this.style=style;}}
  const sdk={Point:class{constructor(public lng:number,public lat:number){}},Marker,Label,Map:class{overlays:Marker[]=[];clears=0;scroll=false;constructor(){maps.push(this);}centerAndZoom(){}enableScrollWheelZoom(){this.scroll=true;}disableScrollWheelZoom(){this.scroll=false;}addOverlay(marker:Marker){this.overlays.push(marker);}clearOverlays(){this.overlays=[];this.clears++;}}};
  return {sdk,maps,markers};
}
for(const language of ['zh-CN','en-US'])test('R06-01 地图真实SFC：四态、在线数、详情、原导航和清理 '+language,async()=>{
  const sdk=mapSdk(),restore=controlledGlobals(sdk.sdk),fixture=harness({token:'session',guarded:false});fixture.s.user.apply(info(),fixture.storage);await fixture.s.setLanguage(language);
  const component=await compileClient('components/DeviceMap.vue'),input=ref(devices),mounted=mountMemory(defineComponent({setup:()=>()=>h(component,{devices:input.value})}),fixture.s);
  try{
    mounted.mount();await settle();const text=mounted.text();
    for(const key of ['inactive','disabled','online','offline'])assert.ok(text.includes(fixture.s.t('home.'+key)),key);
    assert.ok(text.includes(fixture.s.t('home.onlineCount',{count:2})));assert.equal(sdk.maps.at(-1)?.overlays.length,4);
    const labels=sdk.maps.at(-1)!.overlays.map(marker=>marker.label);assert.equal(new Set(labels.map(label=>label?.content)).size,4);assert.equal(new Set(labels.map(label=>label?.style.color)).size,4);
    sdk.maps.at(-1)!.overlays[0]!.fire('mouseover');await settle();
    for(const value of ['SERIAL-11','Sensor-A','1.2','2026-12-01','Lab-A',fixture.s.t('home.enabled'),fixture.s.t('home.locationAuto')])assert.ok(mounted.text().includes(value),value);
    assert.equal(sdk.maps.at(-1)!.overlays[0]!.label?.content.includes('<img'),false);
    fixture.router.addRoute({path:'/iot/device-edit',component:defineComponent({render:()=>null})});const before=Date.now();sdk.maps.at(-1)!.overlays[0]!.fire('click');await settle();
    assert.equal(fixture.router.currentRoute.value.path,'/iot/device-edit');assert.equal(fixture.router.currentRoute.value.query.deviceId,'11');assert.ok(Number(fixture.router.currentRoute.value.query.t)>=before);
    // 清理旧状态/坐标时不能遗留叠加层或旧点击处理器。
    input.value=[];await settle();assert.equal(sdk.maps.at(-1)?.overlays.length,0);assert.ok(sdk.markers.every(marker=>[...marker.listeners.values()].every(set=>set.size===0)));
    input.value=devices;await settle();assert.equal(sdk.maps.at(-1)?.overlays.length,4);
  }finally{mounted.unmount();await nextTick();restore();}
  assert.ok(sdk.maps.every(map=>map.overlays.length===0&&!map.scroll));assert.ok(sdk.markers.every(marker=>[...marker.listeners.values()].every(set=>set.size===0)));
});
for(const language of ['zh-CN','en-US'])test('R06-01 首页实际响应和SFC保留服务器四字段 '+language,async()=>{
  const restore=controlledGlobals(),fixture=harness({token:'session',guarded:false});fixture.s.user.apply(info(),fixture.storage);await fixture.s.setLanguage(language);
  fixture.handlers.set('GET /iot/device/statistic',()=>({body:{code:200,data:{deviceCount:0}}}));fixture.handlers.set('GET /iot/device/all',()=>({body:{code:200,rows:[],total:0}}));fixture.handlers.set('GET /system/notice/list',()=>({body:{code:200,rows:[],total:0}}));fixture.handlers.set('GET /system/dict/data/type/sys_notice_type',()=>({body:{code:200,data:[]}}));
  fixture.handlers.set('GET /monitor/server',()=>({body:{code:200,data:{cpu:{cpuNum:137,used:12,sys:3,free:85},mem:{total:23.75,used:5,free:18.75},jvm:{name:'OpenJDK',version:'21',used:91.25,total:291.5},sys:{computerName:'Controlled-host'},sysFiles:[{used:'10',free:'90'}]}}}));
  const mounted=mountMemory(await compileClient('views/index.vue',''),fixture.s);
  try{mounted.mount();await settle();for(const [key,value] of [['cpuCores','137'],['totalMemory','23.75'],['jvmUsed','91.25'],['jvmTotal','291.5']]){assert.ok(mounted.text().includes(fixture.s.t('home.'+key)),key);assert.ok(mounted.text().includes(value!),value);}assert.equal(fixture.calls.filter(call=>call.url==='/monitor/server').length,1);}finally{mounted.unmount();restore();}
});
test('R06-02 无新增找回路由或可见入口，登录仅请求验证码',async()=>{
  const fixture=harness({guarded:false});await fixture.router.push('/login');fixture.handlers.set('GET /captchaImage',()=>({body:{code:200,captchaEnabled:false}}));
  const mounted=mountMemory(await compileClient('views/login.vue'),fixture.s);
  try{mounted.mount();await settle();assert.equal(fixture.router.getRoutes().some(route=>route.path==='/forgot-password'),false);for(const label of ['忘记密码','Reset password'])assert.equal(mounted.text().includes(label),false);assert.deepEqual(fixture.calls.map(call=>call.url),['/captchaImage']);assert.ok(mounted.text().includes(fixture.s.t('auth.register')));assert.ok(mounted.text().includes(fixture.s.t('auth.wechat')));}finally{mounted.unmount();}
});
test('R06-02 未消费旧API原样透传，不猜短信字段',async()=>{
  const fixture=harness({guarded:false}),payload={phoneNumber:'controlled',smsCode:'raw-field',password:'New-123',custom:'retain'};
  for(const [method,url,send] of [['PUT','/system/user/forgetPwdReset',()=>fixture.s.api.resetForgotten(payload)],['POST','/auth/sms/login',()=>fixture.s.api.smsLogin(payload)]] as const){fixture.handlers.set(method+' '+url,()=>({body:{code:200}}));await send();assert.deepEqual(JSON.parse(String(fixture.calls.at(-1)?.data)),payload);}
});
test('R06-03 真实分页SFC传数字，页码与页大小双向更新及事件',async()=>{
  const component=await compileClient('components/Pagination.vue'),fixture=harness({guarded:false}),page=ref(4),limit=ref(20);let events=0,childProps:Record<string,unknown>={},emit:(event:'update:current-page'|'update:page-size',value:number)=>void=()=>{};
  const parent=defineComponent({setup:()=>()=>h(component,{total:101,page:page.value,limit:limit.value,'onUpdate:page':(value:number)=>{page.value=value;},'onUpdate:limit':(value:number)=>{limit.value=value;},onPagination:()=>{events++;}})}),mounted=mountMemory(parent,fixture.s);
  mounted.app.component('ElPagination',defineComponent({props:['currentPage','pageSize','total'],emits:['update:current-page','update:page-size'],setup(props,context){childProps=props;emit=context.emit;return()=>h('div');}}));
  try{mounted.mount();await nextTick();assert.equal(childProps.currentPage,4);assert.equal(childProps.pageSize,20);emit('update:current-page',3);await nextTick();assert.equal(page.value,3);assert.equal(childProps.currentPage,3);assert.equal(events,1);emit('update:page-size',50);await nextTick();assert.equal(limit.value,50);assert.equal(page.value,1);assert.equal(childProps.pageSize,50);assert.equal(childProps.currentPage,1);assert.equal(events,2);}finally{mounted.unmount();}
});
async function cacheFixture(){
  const restore=controlledGlobals(),layout=await compileClient('layout/index.vue'),instances=new Map<string,Array<{state:Ref<number>;destroyed:boolean}>>();
  function page(name:string){return defineComponent({name,setup(){const state=ref(0),entry={state,destroyed:false},entries=instances.get(name)??[];entries.push(entry);instances.set(name,entries);onUnmounted(()=>{entry.destroyed=true;});return()=>h('button',{onClick:()=>{state.value++;}},name+':'+state.value);}});}
  const profile=page('Profile'),other=page('Other'),uncached=page('NoCache'),fixture=harness({token:'session',components:{layout,home:page('Home'),profile},views:{'profile-fixture':profile,'other-fixture':other,'no-cache-fixture':uncached},menus:[{path:'/lab',component:'Layout',children:[{path:'account',name:'AccountProfile',component:'profile-fixture'},{path:'other',name:'OtherAlias',component:'other-fixture'},{path:'uncached',component:'no-cache-fixture',meta:{noCache:true}}]}]});
  await fixture.router.push('/lab/account');const mounted=mountMemory(defineComponent({render:()=>h(RouterView)}),fixture.s);mounted.mount();await settle();
  return {fixture,mounted,instances,latest:(name:string)=>instances.get(name)!.at(-1)!,async go(path:string){await fixture.router.push(path);await settle();},async dispose(){mounted.unmount();await nextTick();restore();}};
}
test('R06-04 动态页名异于组件名，首次未访静态同组件页仍保留状态',async()=>{
  const c=await cacheFixture();try{assert.notEqual(c.fixture.router.currentRoute.value.name,'Profile');c.latest('Profile').state.value=37;await c.go('/lab/other');assert.equal(c.latest('Profile').destroyed,false);await c.go('/lab/account');assert.equal(c.latest('Profile').state.value,37);assert.equal(c.instances.get('Profile')?.length,1);}finally{await c.dispose();}
});
test('R06-04 noCache实际重建；关闭标签实际销毁缓存',async()=>{
  const c=await cacheFixture();try{await c.go('/lab/uncached');c.latest('NoCache').state.value=19;await c.go('/lab/account');assert.equal(c.latest('NoCache').destroyed,true);await c.go('/lab/uncached');assert.equal(c.latest('NoCache').state.value,0);await c.go('/lab/other');c.fixture.s.tags.close('/lab/account');await settle();assert.equal(c.instances.get('Profile')?.[0]?.destroyed,true);await c.go('/lab/account');assert.equal(c.latest('Profile').state.value,0);}finally{await c.dispose();}
});
test('R06-04 关闭其他/全部、刷新与退出换用户都清理实际实例',async()=>{
  const c=await cacheFixture();try{c.latest('Profile').state.value=8;await c.go('/index');await c.go('/lab/other');c.fixture.s.tags.closeOthers('/lab/other');await settle();assert.equal(c.latest('Profile').destroyed,true);assert.equal(c.latest('Home').destroyed,false);await c.go('/index');c.fixture.s.tags.closeAll();await settle();assert.equal(c.latest('Other').destroyed,true);await c.go('/lab/account');c.latest('Profile').state.value=9;c.fixture.s.tags.revision++;await settle();assert.equal(c.latest('Profile').state.value,0);assert.equal(c.instances.get('Profile')?.at(-2)?.destroyed,true);c.latest('Profile').state.value=10;await c.fixture.s.logout();await settle();assert.equal(c.latest('Profile').destroyed,true);assert.equal(c.fixture.s.tags.visited.length,0);await c.fixture.s.login({username:'new-user',password:'controlled'});await c.go('/lab/account');assert.equal(c.latest('Profile').state.value,0);}finally{await c.dispose();}
});
test('R06-04 后端同名菜单生成不同路由，两个相同组件实例独立缓存',async()=>{
  const c=await cacheFixture();try{c.fixture.s.menus.source[0]!.children!.push({path:'alias',name:'AccountProfile',component:'profile-fixture'});c.fixture.s.user.menusReady=false;c.fixture.handlers.set('GET /getRouters',()=>({body:{code:200,data:c.fixture.s.menus.source}}));await c.go('/lab/alias');c.latest('Profile').state.value=52;await c.go('/lab/account');assert.notEqual(c.fixture.router.resolve('/lab/alias').name,c.fixture.router.resolve('/lab/account').name);assert.ok(c.mounted.text().includes('Profile:0'));assert.equal(c.instances.get('Profile')?.length,2);await c.go('/lab/alias');assert.ok(c.mounted.text().includes('Profile:52'));}finally{await c.dispose();}
});
test('R06-01 实际地图缓存切离/激活复用实例并清理事件',async()=>{
  const sdk=mapSdk(),restore=controlledGlobals(sdk.sdk),fixture=harness({guarded:false}),component=await compileClient('components/DeviceMap.vue'),visible=ref(true),other=defineComponent({render:()=>h('div','away')});
  const mounted=mountMemory(defineComponent({setup:()=>()=>h(KeepAlive,null,{default:()=>visible.value?h(component,{devices}):h(other)})}),fixture.s);
  try{mounted.mount();await settle();assert.equal(sdk.maps.length,1);visible.value=false;await settle();assert.equal(sdk.maps[0]?.overlays.length,0);assert.equal(sdk.maps[0]?.scroll,false);assert.ok(sdk.markers.every(marker=>[...marker.listeners.values()].every(set=>set.size===0)));visible.value=true;await settle();assert.equal(sdk.maps.length,1);assert.equal(sdk.maps[0]?.overlays.length,4);assert.equal(sdk.maps[0]?.scroll,true);}finally{mounted.unmount();restore();}
});
