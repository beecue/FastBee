import { test } from 'node:test';
import assert from 'node:assert/strict';
import { harness, info, flush } from './harness';
import { createDashboard } from '../src/core/dashboard';
import { PASSWORD_FLAG } from '../src/utils/storage';
test('真实登录→getInfo→菜单→深链接，查询/hash保留，标签缓存和返回', async () => {
  const h = harness({menus:[{path:'/lab',component:'Layout',children:[{path:'live',component:'fixture/index',meta:{title:'Live'}}]},{path:'/not-migrated',component:'iot/device/index'}]});
  await h.router.push('/login'); await h.s.login({username:'operator',password:'Secret-123'}); await h.router.push('/lab/live?id=12#detail'); await flush();
  assert.equal(h.router.currentRoute.value.fullPath,'/lab/live?id=12#detail');
  assert.ok(h.router.currentRoute.value.name?.toString().startsWith('menu:'));
  assert.deepEqual(h.s.menus.deferred,['/not-migrated']); assert.equal(h.router.getRoutes().some(route => route.path === '/not-migrated'),false);
  assert.equal(h.s.tags.visited[0]?.fullPath,'/lab/live?id=12#detail');
  await h.router.push('/user/profile'); await h.router.back(); await flush(); assert.equal(h.router.currentRoute.value.path,'/lab/live');
  assert.deepEqual(h.calls.slice(0,3).map(call => call.url),['/login','/getInfo','/getRouters']);
});
test('getInfo恢复被删改密标记，门禁早于菜单/首页/语言；修改后退出再登录', async () => {
  const h = harness({token:'session',needChangePwd:true}); h.storage.removeItem(PASSWORD_FLAG);
  await h.router.push('/index'); await flush();
  assert.equal(h.router.currentRoute.value.path,'/change-password'); assert.equal(h.storage.getItem(PASSWORD_FLAG),'true');
  assert.deepEqual(h.calls.map(call => call.url),['/getInfo']);
  await h.s.changePassword('admin123','NewSecret-123','NewSecret-123');
  assert.equal(h.s.user.token,''); assert.equal(h.router.currentRoute.value.path,'/login');
  assert.deepEqual(h.calls.map(call => call.url),['/getInfo','/system/user/profile/updatePwd','/logout']);
  const anonymous = harness(); await anonymous.router.push('/change-password'); assert.equal(anonymous.router.currentRoute.value.path,'/login');
});
test('普通用户不被旧本地标记锁死；getInfo和菜单暂时失败均可重试', async () => {
  const storageHarness = harness({token:'session'}); storageHarness.storage.setItem(PASSWORD_FLAG,'true'); storageHarness.s.user.needChangePwd = true;
  await storageHarness.router.push('/index'); assert.equal(storageHarness.router.currentRoute.value.path,'/index'); assert.equal(storageHarness.s.user.needChangePwd,false);
  for (const endpoint of ['/getInfo','/getRouters']) {
    const h = harness({token:'session'}); h.handlers.set('GET ' + endpoint,() => { throw new Error('temporary failure'); });
    await h.router.push('/index'); assert.equal(h.router.currentRoute.value.path,'/session-error'); assert.equal(h.s.user.token,'session');
    h.handlers.set('GET /getInfo',() => ({body:info()})); h.handlers.set('GET /getRouters',() => ({body:{code:200,data:[]}}));
    await h.router.push('/index'); assert.equal(h.router.currentRoute.value.path,'/index');
  }
});
test('无权限不注册菜单；角色OR/admin、外链和ParentView转换；退出/切用户清旧路由和标签', async () => {
  const menus=[{path:'/group',component:'ParentView',children:[{path:'page',component:'fixture/index',roles:['viewer','operator'],permissions:['x','iot:device:list']}]},{path:'/denied',component:'fixture/index',permissions:['system:user:edit']},{path:'https://example.com',component:'InnerLink',meta:{title:'Docs'}}];
  const h=harness({token:'session',permissions:['iot:device:list'],roles:['operator'],menus});
  await h.router.push('/group/page');
  assert.equal(h.router.currentRoute.value.path,'/group/page'); assert.equal(h.router.getRoutes().some(route => route.path === '/denied'),false);
  assert.ok(h.s.menus.entries.some(item => item.path.startsWith('/external/')));
  await h.s.logout(); assert.equal(h.router.getRoutes().some(route => route.path === '/group/page'),false); assert.equal(h.s.tags.visited.length,0); assert.equal(h.s.user.roles.length,0);
  await h.s.login({username:'second',password:'p'}); assert.equal(h.s.user.menusReady,false);
});
test('用户切换时迟到的用户资料不能写回；语言切换菜单失败保留会话', async () => {
  const h=harness({token:'old',guarded:false}); let release: ((value:{body:unknown}) => void) | undefined;
  h.handlers.set('GET /getInfo',() => new Promise(resolve => {release=resolve;}));
  const pending=h.s.ensureInfo(); await flush(); h.s.clearSession(); h.s.user.begin('new',h.storage); release?.({body:info()}); await assert.rejects(pending); assert.equal(h.s.user.user,null);
  h.s.user.apply(info(),h.storage); h.s.user.menusReady=true;
  h.handlers.set('GET /getRouters',() => {throw new Error('temporary');}); await h.s.setLanguage('en');
  assert.equal(h.s.user.token,'new'); assert.equal(h.s.i18n.global.locale.value,'en-US');
});
test('首页真实API/数据和权限拒绝状态；无数据和请求失败不假显示零', async () => {
  const h=harness({token:'session',guarded:false}); h.s.user.apply(info(),h.storage);
  h.handlers.set('GET /iot/device/statistic',() => ({body:{code:200,data:{deviceCount:0,productCount:3}}}));
  h.handlers.set('GET /iot/device/all',() => ({body:{code:200,rows:[],total:0}}));
  h.handlers.set('GET /system/notice/list',() => ({body:{code:200,rows:[{noticeId:1,noticeTitle:'Hello'}],total:1}}));
  h.handlers.set('GET /monitor/server',() => {throw new Error('offline');});
  const model=createDashboard(h.s); await model.load();
  assert.equal(model.statistics.data?.deviceCount,0); assert.equal(model.statistics.data?.productCount,3);
  assert.equal(model.devices.status,'empty'); assert.equal(model.server.status,'error'); assert.equal(model.server.data,null);
  h.s.user.permissions=[]; const denied=createDashboard(h.s); const before=h.calls.length; await denied.load(); assert.equal(h.calls.length,before);
  assert.equal(denied.statistics.status,'forbidden'); assert.equal(denied.notices.status,'forbidden');
  model.dispose(); denied.dispose();
});
test('注册/绑定/微信回调/个人资料等API保持旧路径与载荷', async () => {
  const h=harness({token:'session',guarded:false});
  const checks:Array<[string,string,()=>Promise<unknown>]>=[
    ['POST','/iot/tool/register',() => h.s.api.register({username:'u',password:'p',confirmPassword:'p',phonenumber:'13800138000'})],
    ['POST','/auth/bind/register',() => h.s.api.bindRegister({username:'u',password:'p',confirmPassword:'p',phonenumber:'13800138000'})],
    ['GET','/auth/checkBindId/bind',() => h.s.api.checkBind('bind')],['GET','/auth/getErrorMsg/error',() => h.s.api.loginError('error')],
    ['GET','/auth/login/social',() => h.s.api.socialLogin('social')],['POST','/auth/bind/login',() => h.s.api.bindLogin({username:'u',password:'p',bindId:'bind'})],
    ['GET','/notify/smsForgetPassword',() => h.s.api.forgotCode('13800138000')],['PUT','/system/user/forgetPwdReset',() => h.s.api.resetForgotten({phoneNumber:'13800138000',smsCode:'123456',password:'New-123'})],
    ['GET','/system/user/profile',() => h.s.api.profile()],['PUT','/system/user/profile',() => h.s.api.updateProfile({nickName:'n',phonenumber:'',email:'',sex:'2'})],
    ['GET','/wechat/getWxBindQr',() => h.s.api.weChatParameters()],['POST','/wechat/cancelBind',() => h.s.api.unbindWeChat({password:'p',verifyType:1,userPhone:'',smsCode:''})],
    ['GET','/wechat/getWxBindMsg',() => h.s.api.bindingMessage('callback')],
  ];
  for (const [method,path,run] of checks) { h.handlers.set(method + ' ' + path,() => ({body:{code:200}})); await run(); assert.equal(h.calls.at(-1)?.url,path); }
  const reset=h.calls.find(call => call.url === '/system/user/forgetPwdReset'); assert.deepEqual(JSON.parse(String(reset?.data)),{phoneNumber:'13800138000',smsCode:'123456',password:'New-123'});
});

test('迟到的退出和字典响应不能覆盖新用户', async () => {
  const h=harness({token:'old',guarded:false}); let releaseLogout: ((value:{body:unknown}) => void) | undefined;
  h.handlers.set('POST /logout',() => new Promise(resolve => {releaseLogout=resolve;}));
  const logout=h.s.logout(); await flush(); h.s.clearSession(); h.s.user.begin('new',h.storage); releaseLogout?.({body:{code:200}}); await logout;
  assert.equal(h.s.user.token,'new');
  let releaseDictionary: ((value:{body:unknown}) => void) | undefined;
  h.handlers.set('GET /system/dict/data/type/test',() => new Promise(resolve => {releaseDictionary=resolve;}));
  const dictionary=h.s.dictionary('test'); await flush(); h.s.clearSession(); h.s.user.begin('third',h.storage); releaseDictionary?.({body:{code:200,data:[{dictLabel:'old',dictValue:'1'}]}});
  await assert.rejects(dictionary); assert.equal(h.s.dictionaries.values.test,undefined);
});
test('守卫执行页面权限拒绝；外部重定向回退，静态首页和个人页可达', async () => {
  const h=harness({token:'session',permissions:[],roles:[]});
  const page=h.router.getRoutes().find(route => route.name === 'Profile')?.components?.default;
  assert.ok(page);
  h.router.addRoute({path:'/restricted',component:page,meta:{business:true,permissions:['system:user:edit']}});
  await h.router.push('/restricted'); assert.equal(h.router.currentRoute.value.path,'/401');
  await h.router.push('/user/profile?tab=edit#form'); assert.equal(h.router.currentRoute.value.fullPath,'/user/profile?tab=edit#form');
  await h.router.push('/login?redirect=https://example.com'); assert.equal(h.router.currentRoute.value.path,'/index');
});

test('标签关闭其他/全部保留固定首页；语言切换后菜单与面包屑使用新响应',async () => {
  const h=harness({token:'session',menus:[{path:'/translated',component:'fixture/index',meta:{title:'原菜单'}}]});
  await h.router.push('/index'); await h.router.push('/translated?value=a%20b#anchor');
  h.handlers.set('GET /getRouters',() => ({body:{code:200,data:[{path:'/translated',component:'fixture/index',meta:{title:'Translated menu'}}]}}));
  await h.s.setLanguage('en-US');
  assert.equal(h.router.currentRoute.value.meta.title,'Translated menu'); assert.equal(h.router.currentRoute.value.path,'/translated'); assert.equal(h.router.currentRoute.value.query.value,'a b'); assert.equal(h.router.currentRoute.value.hash,'#anchor');
  assert.equal(h.s.tags.visited.find(tag => tag.path === '/translated')?.title,'Translated menu');
  h.s.tags.closeOthers('/translated'); assert.equal(h.s.tags.visited.length,2); h.s.tags.closeAll(); assert.deepEqual(h.s.tags.visited.map(tag => tag.path),['/index']);
});
