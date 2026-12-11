import { test } from 'node:test';
import assert from 'node:assert/strict';
import { AxiosHeaders } from 'axios';
import { harness, flush } from './harness';
import { allowedWhileChanging, hasAnyPermission, hasAnyRole, safeRedirect, safeExternal, validatePassword, validateRegistration, PasswordRequiredError } from '../src/utils/security';
import { normalizeLocale } from '../src/lang';
import { serializeParams } from '../src/utils/request';
import { RememberedLogin } from '../src/utils/remember';
import { MemoryStorage, PASSWORD_FLAG } from '../src/utils/storage';
test('精确改密方法白名单、权限OR/admin/通配符和安全跳转', () => {
  for (const [method,path] of [['get','/getInfo'],['get','/getRouters'],['get','/system/user/profile'],['put','/system/user/profile/updatePwd'],['post','/logout']]) assert.equal(allowedWhileChanging(method,path),true);
  for (const [method,path] of [['post','/getInfo'],['get','/system/user/profile/avatar'],['get','/logout'],['get','https://evil.invalid/getInfo']]) assert.equal(allowedWhileChanging(method,path),false);
  assert.equal(hasAnyPermission(['iot:device:list'],['x','iot:device:list']),true);
  assert.equal(hasAnyPermission(['iot:*:list'],['iot:device:list']),true);
  assert.equal(hasAnyPermission(['iot.x:list'],['iotax:list']),false);
  assert.equal(hasAnyPermission(['*:*:*'],['system:user:edit']),true);
  assert.equal(hasAnyPermission([],['iot:device:list']),false);
  assert.equal(hasAnyRole(['admin'],['other']),true); assert.equal(hasAnyRole(['viewer'],['operator','viewer']),true);
  assert.equal(safeRedirect('/user/profile?tab=a%20b#pwd'),'/user/profile?tab=a%20b#pwd');
  for (const value of ['//evil.invalid','/%2fhost','/\\host','/login?redirect=x','javascript:alert(1)','/%00x']) assert.equal(safeRedirect(value),'/index');
  assert.equal(safeExternal('javascript:alert(1)'),undefined); assert.equal(safeExternal('https://user:password@example.com'),undefined);
  assert.equal(validatePassword('oldPassword1','NewPassword2','NewPassword2'),undefined);
  assert.equal(validatePassword('old','admin123','admin123'),'validation.factoryPassword');
});
test('语言短码/非法值回退和实际请求头、参数序列化', async () => {
  for (const value of [undefined,null,'','xx','null','undefined','en-US'.repeat(200)]) assert.equal(normalizeLocale(value),'zh-CN');
  for (const value of ['en','en-US','EN-us']) assert.equal(normalizeLocale(value),'en-US');
  const h = harness({token:'opaque/token',guarded:false});
  await h.s.setLanguage('en'); await h.s.api.info();
  const header = AxiosHeaders.from(h.calls[0]?.headers);
  assert.equal(header.get('Authorization'),'Bearer opaque/token'); assert.equal(header.get('language'),'en-US');
  assert.equal(h.storage.getItem('language'),'en-US');
  assert.equal(serializeParams({pageNum:1,params:{beginTime:'2026-12-10 10:00'},blank:'',values:['a','b']}),'pageNum=1&params%5BbeginTime%5D=2026-12-10+10%3A00&values%5B0%5D=a&values%5B1%5D=b');
  await h.s.api.login({username:'u',password:'p'}); assert.equal(AxiosHeaders.from(h.calls.at(-1)?.headers).has('Authorization'),false);
});
test('本地改密门禁无网络、取消静默且下载loading必关闭', async () => {
  const h = harness({token:'session',guarded:false});
  h.s.user.requirePassword(h.storage);
  await assert.rejects(h.s.http.download('/export',{},'data.xlsx'),PasswordRequiredError);
  await flush(); assert.equal(h.calls.length,0); assert.equal(h.errors.length,0);
  assert.deepEqual(h.loading(),{loadings:1,closes:1});
  await h.s.api.info(); assert.equal(h.calls.length,1);
  assert.equal(h.storage.getItem(PASSWORD_FLAG),'true');
});
test('HTTP403和业务403普通拒绝不误改密、不退出', async () => {
  for (const status of [200,403]) {
    const h = harness({token:'session',guarded:false}); h.handlers.set('GET /denied',() => ({status,body:{code:403,msg:'denied'}}));
    await assert.rejects(h.s.http.request({url:'/denied'}));
    assert.equal(h.s.user.token,'session'); assert.equal(h.s.user.needChangePwd,false); assert.equal(h.errors.length,1);
  }
});
test('并发401仅清一次会话/提示；旧会话响应不能踢掉新用户', async () => {
  const h = harness({token:'session',guarded:false}); h.handlers.set('GET /expired',() => ({status:401,body:{code:401}}));
  await Promise.allSettled(Array.from({length:6},() => h.s.http.request({url:'/expired'}))); await flush();
  assert.equal(h.s.user.token,''); assert.equal(h.warnings.length,1); assert.equal(h.router.currentRoute.value.path,'/login');
  let release: ((value: {status:number;body:unknown}) => void) | undefined;
  h.s.user.begin('old',h.storage); h.handlers.set('GET /late',() => new Promise(resolve => {release=resolve;}));
  const pending = h.s.http.request({url:'/late'}); await flush(); h.s.clearSession(); h.s.user.begin('new',h.storage);
  release?.({status:401,body:{code:401}}); await assert.rejects(pending); assert.equal(h.s.user.token,'new');
});
test('并发改密403只导航一次；HTTP与业务都受理，普通请求不弹噪声', async () => {
  for (const status of [200,403]) {
    const h = harness({token:'session',guarded:false}); let navigations=0;
    h.router.afterEach(to => {if(to.path === '/change-password') navigations++;});
    h.handlers.set('GET /protected',() => ({status,body:{code:403,needChangePwd:true}}));
    await Promise.allSettled(Array.from({length:6},() => h.s.http.request({url:'/protected'}))); await flush();
    assert.equal(h.s.user.needChangePwd,true); assert.equal(navigations,1); assert.equal(h.errors.length,0);
  }
});
test('网络失败保留会话；成功下载及JSON错误/空文件关闭loading且不保存', async () => {
  const h = harness({token:'session',guarded:false});
  h.handlers.set('GET /network',() => {throw new Error('offline');}); await assert.rejects(h.s.http.request({url:'/network'})); assert.equal(h.s.user.token,'session');
  h.handlers.set('POST /export',() => ({body:new Blob(['valid'])})); await h.s.http.download('/export',{page:1},'data.xlsx'); assert.deepEqual(h.saved,['data.xlsx']);
  h.handlers.set('POST /export',() => ({body:new Blob([JSON.stringify({code:403})],{type:'application/json'})}));
  await assert.rejects(h.s.http.download('/export',{},'denied.xlsx'));
  h.handlers.set('POST /export',() => ({body:new Blob([])})); await assert.rejects(h.s.http.download('/export',{},'empty.xlsx'));
  assert.deepEqual(h.loading(),{loadings:3,closes:3}); assert.equal(h.saved.length,1);
});
test('头像使用multipart字段；密码记忆实际AES加密及清除/损坏回退', async () => {
  const h = harness({token:'session',guarded:false}), form = new FormData(); form.append('avatarfile',new Blob(['png'],{type:'image/png'}),'avatar.png');
  h.handlers.set('POST /system/user/profile/avatar',config => { assert.equal(config.data instanceof FormData,true); assert.ok((config.data as FormData).get('avatarfile')); assert.equal(AxiosHeaders.from(config.headers).get('Content-Type'),false); return {body:{code:200,imgUrl:'/profile/avatar.png'}}; });
  await h.s.api.avatar(form);
  const storage = new MemoryStorage(), remember = new RememberedLogin(storage); await remember.save('operator','Secret-123',true);
  assert.equal(storage.getItem('fastbee.rememberedLogin')?.includes('Secret-123'),false);
  assert.deepEqual(await remember.load(),{username:'operator',password:'Secret-123'});
  storage.setItem('fastbee.rememberedLogin','broken'); assert.equal(await remember.load(),null);
  await remember.save('u','p',true); await remember.save('u','p',false); assert.equal(await remember.load(),null);
});

test('外部URL在请求拦截器中拒绝，Bearer不会离开API边界', async () => {
  const h=harness({token:'private-session',guarded:false});
  for (const url of ['https://example.com/api','//example.com/api','/api\\other']) await assert.rejects(h.s.http.request({url}));
  assert.equal(h.calls.length,0); assert.equal(h.s.user.token,'private-session');
});

test('注册保留原5–20位密码规则，强制改密维持6–20位规则',() => {
  assert.equal(validateRegistration('user','13800138000','ab123','ab123'),undefined);
  assert.equal(validatePassword('old','ab123','ab123'),'validation.passwordLength');
  assert.equal(validateRegistration('u','13800138000','Secret-123','Secret-123'),'validation.username');
});

test('地图SDK真实加载器在受控DOM下并发只创建一个脚本，失败重试并清理回调',async () => {
  const {loadMap}=await import('../src/utils/external-sdk');
  const oldDocument=Object.getOwnPropertyDescriptor(globalThis,'document'), oldWindow=Object.getOwnPropertyDescriptor(globalThis,'window');
  let appended=0, fail=true;
  const windowValue: { BMap?: import('../src/utils/external-sdk').BaiduNamespace; fastbeeMapReady?: () => void }={};
  const namespace = { Map:class {centerAndZoom(){} enableScrollWheelZoom(){} disableScrollWheelZoom(){} addOverlay(){} clearOverlays(){}}, Point:class {constructor(readonly lng:number,readonly lat:number){}},Marker:class {setTitle(){} setLabel(){} addEventListener(){} removeEventListener(){}},Label:class {setStyle(){}} };
  const scripts=new Map<string,{remove():void}>();
  const documentValue={createElement:() => { const script={id:'',src:'',async:false,onload:undefined as (()=>void)|undefined,onerror:undefined as (()=>void)|undefined,remove(){scripts.delete(this.id);}}; return script; },
    head:{appendChild(script:{id:string;onload?:()=>void;onerror?:()=>void;remove():void}) {appended++;scripts.set(script.id,script);queueMicrotask(() => {if(fail) script.onerror?.(); else {windowValue.BMap=namespace;windowValue.fastbeeMapReady?.();script.onload?.();}});}},
    getElementById:(id:string) => scripts.get(id)};
  Object.defineProperty(globalThis,'document',{configurable:true,value:documentValue}); Object.defineProperty(globalThis,'window',{configurable:true,value:windowValue});
  try {
    await assert.rejects(loadMap('controlled-public-key')); assert.equal(windowValue.fastbeeMapReady,undefined); assert.equal(scripts.size,0);
    fail=false; const one=loadMap('controlled-public-key'), two=loadMap('controlled-public-key'); assert.equal(one,two); assert.equal(await one,namespace); await two;
    assert.equal(appended,2); assert.equal(windowValue.fastbeeMapReady,undefined);
  } finally { if(oldDocument) Object.defineProperty(globalThis,'document',oldDocument);else Reflect.deleteProperty(globalThis,'document');if(oldWindow) Object.defineProperty(globalThis,'window',oldWindow);else Reflect.deleteProperty(globalThis,'window'); }
});
