import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';
import { defineComponent, h } from 'vue';
import { RouterView } from 'vue-router';
import type { BackendMenu, Locale } from '../src/types';
import { MemoryStorage, TOKEN_KEY } from '../src/utils/storage';
import { createFunctionLogApi } from '../src/api/iot/functionLog';
import { ApiError } from '../src/utils/security';
import { harness } from './harness';
import { controlledGlobals, mountMemory, textOf } from './memory-renderer';
import { all, component, deferred, press, settle, update } from './r13-fixture';

const root = defineComponent({ setup: () => () => h(RouterView) });
const defaults = { sideTheme: 'auto', theme: '#486FF2', fixedHeader: true, sidebarLogo: true, dynamicTitle: false };
const legacy = { sideTheme: 'theme-dark', theme: '#0563ad', fixedHeader: false, sidebarLogo: false, dynamicTitle: true };
const select = (store: object) => Object.fromEntries(Object.keys(defaults).map(k => [k, Reflect.get(store, k)]));

for (const [name, old, current, expected] of [
  ['default', '{}', '{}', defaults],
  ['legacy', JSON.stringify(legacy), '{}', legacy],
  ['current', JSON.stringify(legacy), JSON.stringify(defaults), defaults],
  ['mixed', JSON.stringify(legacy), '{"fixedHeader":true,"theme":"invalid"}', { ...legacy, fixedHeader:true }],
  ['invalid', 'null', '{"theme":"url(bad)","sideTheme":2,"fixedHeader":0,"dynamicTitle":"false"}', defaults],
  ['broken', 'not-json', '[]', defaults],
] as const) {
  test('R48 A preferences ' + name, () => {
    const storage = new MemoryStorage();
    storage.setItem('layout-setting', old);
    storage.setItem('fastbee.preferences', current);
    const { s } = harness({ storage });
    s.preferences.persist(storage);
    const saved = harness({ storage }).s.preferences;
    assert.deepEqual(select(saved), expected);
  });
}

test('R48 A reset only changes layout and survives reload', async () => {
  const restore = controlledGlobals();
  try {
    const storage = new MemoryStorage();
    storage.setItem('language', 'en-US');
    storage.setItem('other', 'keep');
    storage.setItem('layout-setting', JSON.stringify({ ...legacy, topNav:true, tagsView:false }));
    storage.setItem('fastbee.preferences', '{"dark":true,"size":"small","collapsed":true}');
    const f = harness({ storage, token: 'controlled', components: { layout: await component('layout/index.vue') } });
    await f.router.push('/index');
    const m = mountMemory(root, f.s);
    m.mount();
    try {
      await settle();
      assert.equal(f.s.preferences.topNav, true);
      assert.equal(f.s.preferences.showTags, false);
      assert.ok(!all(m.container).some(n => n.props.class === 'brand'));
      assert.ok(document.title.includes(f.s.t('app.home')));
      await f.s.setLanguage('zh-CN'); await settle();
      assert.ok(document.title.includes(f.s.t('app.home')));
      await f.s.setLanguage('en-US'); await settle();
      const gear = all(m.container).find(n => n.props['aria-label'] === f.s.t('app.settings'));
      assert.ok(gear && typeof gear.props.onClick === 'function');
      gear.props.onClick(); await settle();
      await press(m.container, f.s.t('app.resetLayout'));
      const fresh = harness({ storage }).s.preferences;
      assert.deepEqual(select(fresh), defaults);
      assert.deepEqual([fresh.dark, fresh.collapsed, fresh.topNav, fresh.showTags, fresh.size], [false, false, false, true, 'default']);
      assert.equal(fresh.language, 'en-US');
      assert.ok(storage.getItem(TOKEN_KEY));
      assert.equal(storage.getItem('other'), 'keep');
    } finally { m.unmount(); }
  } finally { restore(); }
});

for (const lang of ['zh-CN', 'en-US'] as const) {
  test('R48 A search ' + lang, async () => {
    const restore = controlledGlobals();
    try {
      const label = lang === 'zh-CN' ? '设备管理' : 'Device management';
      const menus = ['north','south'].map(group => ({
        path:'/' + group, component:'Layout', meta:{ title:group === 'north' ? '华北 North' : '华南 South' },
        children:[{path:'devices',component:'fixture/index',permissions:[group],meta:{title:label}},
          {path:'secret',component:'fixture/index',hidden:true,meta:{title:label}}],
      }));
      const f = harness({ token:'controlled', permissions:['north','south'], roles:['tenant'], menus,
        components:{layout:await component('layout/index.vue')} });
      await f.s.setLanguage(lang);
      await f.router.push('/index');
      const m = mountMemory(root, f.s);m.mount();
      try {
        await settle();
        const input=all(m.container).find(n=>n.props.placeholder===f.s.t('app.search'))!;
        const links=()=>all(all(m.container).find(n=>n.props.class==='menu-search')!).filter(n=>n.type==='a');
        const find=async (value:string)=>{update(input,value);await settle();return links().map(n=>n.props.href);};
        assert.deepEqual(await find(label),['/north/devices','/south/devices']);
        assert.deepEqual(await find('/south/devices'),['/south/devices']);
        assert.deepEqual(await find(lang==='zh-CN'?'设备管里':'devce'),['/north/devices','/south/devices']);
        assert.deepEqual(await find('华南'),['/south/devices']);
        assert.ok(textOf(links()[0]!).includes('South'));
        const click=links()[0]!.props.onClick;
        assert.ok(typeof click==='function');
        await click({preventDefault(){}});await settle();
        assert.equal(f.router.currentRoute.value.path,'/south/devices');
        f.s.user.permissions=['north'];await settle();
        assert.deepEqual(await find(label),['/north/devices']);
        assert.ok(!m.text().includes('secret'));
      } finally {m.unmount();}
    } finally {restore();}
  });
}

test('R48 A navigation only ends its own progress', async () => {
  const restore = controlledGlobals();
  try {
    const f = harness({ token:'controlled',components:{layout:await component('layout/index.vue')} });
    await f.router.push('/index');
    const m = mountMemory(root, f.s);m.mount();
    try {
      const pending=()=>all(m.container).filter(n=>n.props.role==='progressbar').length;
      const first=deferred<void>(),second=deferred<void>();
      f.router.beforeResolve(to=>to.query.n==='1'?first.promise:second.promise);
      const a=f.router.push('/user/profile?n=1');await settle();
      const b=f.router.push('/user/profile?n=2');await settle();
      first.resolve();await a;await settle();
      assert.equal(pending(),1);
      second.resolve();await b;await settle();
      assert.equal(pending(),0);
    } finally {m.unmount();}
  } finally {restore();}
});

interface Receipt {
  method: 'GET' | 'POST';
  path: string;
  lang: Locale;
  input: string[];
  type: string;
  http: number;
  body: {code: number; msg: string};
}
const file = process.env.R48_RECEIPTS;
const receipts: Receipt[] = file ? JSON.parse(readFileSync(file, 'utf8')) : [];
if (file) assert.equal(receipts.length, 56);
for (const lang of ['zh-CN','en-US'] as const) {
  for (const method of ['GET','POST'] as const) {
    test('R48 B 服务日志表单拒绝 ' + lang + ' ' + method, async () => {
      const download = method === 'POST';
      const path = download ? '/iot/log/export' : '/iot/log/list';
      const samples = receipts.filter(r => r.lang === lang && r.method === method);
      if (file) assert.equal(samples.length, 14);
      else samples.push({method, path, lang, input:['id','invalid'], http:200, type:'application/json', body:{code:500, msg:'Invalid ID'}});
      for (const r of samples) {
        assert.equal(r.path, path);
        const params: Record<string,string> = {};
        for (let i = 0; i < r.input.length; i += 2) params[r.input[i]!] = r.input[i + 1]!;
        const f = harness({ token: crypto.randomUUID() });
        await f.s.setLanguage(lang);
        f.handlers.set(method + ' ' + path, () => ({ status:r.http, headers:{'content-type':r.type},
          body:download ? new Blob([JSON.stringify(r.body)], {type:r.type}) : r.body }));
        const result = download ? f.s.http.download(path,params,'logs.xlsx') : createFunctionLogApi(f.s.http).listLog(params);
        const error: unknown = await result.catch((e: unknown) => e);
        assert.ok(error instanceof ApiError);
        assert.equal(error.code,r.body.code);
        assert.equal(error.message,r.body.code === 403 ? f.s.t('request.forbidden') : r.body.msg);
        assert.deepEqual(f.errors,[error.message]);
        assert.equal(f.calls.length,1);
        const call=f.calls[0]!;
        assert.equal(call.headers.get('language'),lang);
        if (download) {
          assert.equal(call.responseType,'blob');
          assert.equal(call.data,new URLSearchParams(params).toString());
        } else assert.deepEqual(call.params,params);
        assert.deepEqual(f.saved,[]);
        assert.deepEqual(f.loading(),{loadings:Number(download),closes:Number(download)});
        console.log('R48-VUE',JSON.stringify({lang,method,path,fields:Object.keys(params),code:error.code,message:error.message}));
      }
    });
  }
}

// 只模拟种子中相关的三个菜单。普通角色先筛授权 ID，再从根组树。
function videoMenus(reparent: boolean, ids?: number[]): BackendMenu[] {
  const rows = [
    { id:3046, parent:0, path:'video', component:'Layout', permission:'' },
    { id:3048, parent:3046, path:'mediaServer', component:'iot/sip/mediaServer', permission:'' },
    { id:2168, parent:reparent ? 3046 : 3058, path:'sip', component:'iot/sip/index', permission:'iot:video:list' },
  ].filter(row => !ids || ids.includes(row.id));
  function children(parent: number): BackendMenu[] {
    return rows.filter(row => row.parent === parent).map(row => ({
      path:(parent ? '' : '/') + row.path, component:row.component, meta:{title:row.path},
      permissions:row.permission ? [row.permission] : [],
      ...(parent ? {} : {children:children(row.id)}),
    }));
  }
  return children(0);
}
const videoRight = 'iot:video:list';
const channels = '/sip/channel/list';
const media = '/sip/mediaserver/list';

async function openMenu(menus: BackendMenu[], path: string, view: string, permission: string, url: string,
                        expected: 'missing' | 'allowed' | 'denied', extra: string[] = []) {
  const restore = controlledGlobals();
  try {
    const f = harness({ token:crypto.randomUUID(), menus, roles:['tenant'], permissions:[permission,...extra],
      views:{[view]:await component('views/' + view + '.vue')}, components:{layout:root} });
    for (const name of ['sip_gen_status','video_type','channel_type','oauth_platform','iot_things_type','iot_yes_no']) {
      f.handlers.set('GET /system/dict/data/type/' + name,()=>({body:{code:200,data:[]}}));
    }
    for (const name of [url,'/iot/product/options']) f.handlers.set('GET ' + name,()=>({body:{code:200,rows:[],total:0}}));
    await f.router.push('/index');
    if (expected === 'denied') f.s.user.permissions = [];
    const offset = f.calls.length;
    await f.router.push(path);
    const m = mountMemory(root, f.s);
    m.mount();
    try {
      await settle();
      const to = f.router.currentRoute.value;
      if (expected === 'missing') assert.equal(to.name,'NotFound');
      else assert.equal(to.path,expected === 'denied' ? '/401' : path);
      if (expected === 'allowed' && url === channels && extra.includes('iot:video:add')) {
        await press(m.container,f.s.t('sipUi.generate'));
        await press(m.container,f.s.t('iot.selectProduct'));
        const options = f.calls.find(c => c.url === '/iot/product/options');
        assert.deepEqual([options?.params.deviceType,options?.params.status],[3,2]);
      }
      const calls = f.calls.slice(offset).map(c=>c.url);
      assert.equal(calls.filter(value=>value===url).length,expected === 'allowed' ? 1 : 0);
      if (expected !== 'allowed') assert.deepEqual(calls,[]);
      assert.deepEqual(f.errors,[]);
      console.log('R48-MENU',JSON.stringify({path,view,expected,actual:to.path,name:to.name,calls}));
    } finally { m.unmount(); }
  } finally { restore(); }
}

test('R48 C 原始孤立路径没有通道路由', () => openMenu(videoMenus(false),'/sip','iot/sip/index',videoRight,channels,'missing'));

for (const [name, fix, ids, expected] of [
  ['全量目录缺父', false, undefined, 'missing'],
  ['角色 3 缺父', false, [2168], 'missing'],
  ['角色 3 仅改父', true, [2168], 'missing'],
  ['全量目录改父', true, undefined, 'allowed'],
  ['受控父子授权', true, [3046,2168], 'allowed'],
  ['受控菜单撤权', true, [3046,2168], 'denied'],
] as const) {
  test('R48 C 通道 ' + name, () => openMenu(videoMenus(fix,ids && [...ids]),'/video/sip','iot/sip/index',
    videoRight,channels,expected,ids?.length === 2 ? ['iot:video:add'] : []));
}
test('R48 C 全量目录 3048 指向媒体配置', () => openMenu(videoMenus(false),'/video/mediaServer',
  'iot/sip/mediaServer',videoRight,media,'allowed'));

for (const [path,view,right,url] of [
  ['clients','iot/clientDetails/index','iot:clientDetails:list','/iot/clientDetails/list'],
  ['log','iot/log/index','iot:log:list','/iot/log/list'],
  ['lang','system/app/lang','app:language:list','/app/language/list'],
] as const) {
  for (const expected of ['missing','allowed','denied'] as const) {
    test('R48 C 动态页面 ' + path + ' ' + expected, () => openMenu(expected === 'missing' ? [] :
      [{path:'/sample',component:'Layout',children:[{path,component:view,permissions:[right],meta:{title:path}}]}],
      '/sample/' + path,view,right,url,expected));
  }
}
