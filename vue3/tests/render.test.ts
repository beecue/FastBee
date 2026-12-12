import { test } from 'node:test';
import assert from 'node:assert/strict';
import { build, type Plugin } from 'esbuild';
import { parse, compileScript, compileTemplate } from '@vue/compiler-sfc';
import { createSSRApp, h, type Component } from 'vue';
import { RouterView } from 'vue-router';
import { renderToString } from '@vue/server-renderer';
import ElementPlus, { ID_INJECTION_KEY, ZINDEX_INJECTION_KEY } from 'element-plus';
import { readFile, mkdir, writeFile } from 'node:fs/promises';
import { resolve, dirname, basename } from 'node:path';
import { pathToFileURL } from 'node:url';
import { harness, info } from './harness';
import { SERVICES } from '../src/core/services';
import { sanitizeRichText } from '../src/utils/sanitize';
const root = resolve(import.meta.dirname,'..');
let serial=0;
async function compile(filename: string): Promise<Component> {
  const plugin: Plugin = {name:'controlled-sfc-ssr',setup(builder) {
    builder.onResolve({filter:/core\/services$/},args => ({path:pathToFileURL(resolve(args.resolveDir,args.path + '.ts')).href,external:true}));
    builder.onResolve({filter:/\.(?:css|scss)$/},args => ({path:args.path,namespace:'empty-style'}));
    builder.onLoad({filter:/.*/,namespace:'empty-style'},() => ({contents:'',loader:'js'}));
    builder.onResolve({filter:/\.svg\?url$/},args=>({path:resolve(args.resolveDir,args.path.slice(0,-4)),namespace:'controlled-svg'}));
    builder.onLoad({filter:/.*/,namespace:'controlled-svg'},args=>({contents:'export default '+JSON.stringify('/assets/'+basename(args.path)),loader:'js'}));
    builder.onLoad({filter:/\.(gif|jpg|png)$/},args => ({contents:'export default ' + JSON.stringify('/assets/' + basename(args.path)),loader:'js'}));
    builder.onLoad({filter:/\.vue$/},async args => {
      const source=await readFile(args.path,'utf8'), {descriptor,errors}=parse(source,{filename:args.path});
      if(errors.length) throw new Error(String(errors));
      const id='r05-ssr-' + basename(args.path).replace(/\W/g,'');
      const script=descriptor.script || descriptor.scriptSetup ? compileScript(descriptor,{id}) : undefined;
      const template=compileTemplate({source:descriptor.template?.content ?? '',filename:args.path,id,ssr:true,compilerOptions:{bindingMetadata:script?.bindings}});
      if(template.errors.length) throw new Error(String(template.errors));
      const code=(script?.content.replace('export default','const __component =') ?? 'const __component = {};') + '\n' + template.code + '\n__component.ssrRender = ssrRender; export default __component;';
      return {contents:code,loader:'ts',resolveDir:dirname(args.path)};
    });
  }};
  const output=await build({entryPoints:[resolve(root,'src',filename)],bundle:true,write:false,platform:'node',format:'esm',packages:'external',plugins:[plugin],define:{'import.meta.env':JSON.stringify({VITE_APP_BASE_API:'/prod-api',VITE_APP_BAIDU_AK:''})}});
  const folder=resolve(root,'.checks/r17/ssr'); await mkdir(folder,{recursive:true}); const file=resolve(folder,'page-' + serial++ + '.mjs'); await writeFile(file,output.outputFiles[0]!.contents);
  const module: {default:Component}=await import(pathToFileURL(file).href); return module.default;
}
for (const language of ['zh-CN','en-US']) {
  test('真实SFC SSR：登录/强制改密/首页/个人中心/布局，' + language,async () => {
    const h=harness({token:'session',guarded:false}); h.s.user.apply(info(),h.storage); await h.s.setLanguage(language); await h.router.push('/index');
    const render=async (file:string) => { const component=await compile(file), app=createSSRApp(component); app.use(h.pinia).use(h.router).use(h.s.i18n).use(ElementPlus).provide(SERVICES,h.s).provide(ID_INJECTION_KEY,{prefix:1024,current:0}).provide(ZINDEX_INJECTION_KEY,{current:0}); return renderToString(app); };
    const login=await render('views/login.vue');
    assert.ok(login.includes(language === 'en-US' ? 'Username' : '用户名')); assert.ok(login.includes('autocomplete="current-password"')); assert.ok(login.includes('data:image') === false);
    const password=await render('views/change-password.vue');
    assert.ok(password.includes(language === 'en-US' ? 'Change initial password' : '修改初始密码')); assert.equal(password.includes('sidebar-menu'),false);
    const home=await render('views/index.vue'); assert.ok(home.includes(language === 'en-US' ? 'Device locations' : '设备分布')); assert.ok(home.includes(language === 'en-US' ? 'Notices' : '通知公告')); assert.equal(h.calls.length,0);
    const profile=await render('views/user/profile.vue'); assert.ok(profile.includes('operator')); assert.ok(profile.includes(language === 'en-US' ? 'Account' : '账号') || profile.includes(language === 'en-US' ? 'Profile' : '个人中心'));
    const layout=await render('layout/index.vue'); assert.ok(layout.includes('sidebar-menu')); assert.ok(layout.includes('FastBee')); assert.equal(layout.includes('AiCopilot'),false); assert.equal(h.calls.length,0);
    h.s.preferences.dark=true; h.s.preferences.collapsed=true;
    const collapsed=await render('layout/index.vue'); assert.ok(collapsed.includes('collapsed'));
    const resource=await compile('components/ResourceState.vue');
    for(const status of ['forbidden','error','empty']) { const app=createSSRApp(resource,{status}); app.use(ElementPlus).provide(SERVICES,h.s).provide(ID_INJECTION_KEY,{prefix:1024,current:0}).provide(ZINDEX_INJECTION_KEY,{current:0}); const html=await renderToString(app); assert.ok(html.includes(h.s.t('app.' + status))); }
  });
}
test('公告SSR在无DOM时保守转义，不执行脚本或外部SDK',() => {
  const html=sanitizeRichText('<img src=x onerror=alert(1)><script>alert(1)</script>');
  assert.equal(html.includes('<script>'),false); assert.equal(html.includes('<img'),false); assert.ok(html.includes('&lt;'));
});

test('真实登录/菜单守卫到真实首页和个人中心SFC入口闭环',async () => {
  const home=await compile('views/index.vue'), profile=await compile('views/user/profile.vue'), layout=await compile('layout/index.vue');
  const fixture=harness({components:{home,profile,layout}});
  await fixture.router.push('/login'); await fixture.s.login({username:'operator',password:'Controlled-123'}); await fixture.router.push('/index');
  assert.equal(fixture.s.user.ready,true); assert.equal(fixture.s.user.menusReady,true);
  const render=() => { const app=createSSRApp({render:() => h(RouterView)}); app.use(fixture.pinia).use(fixture.router).use(fixture.s.i18n).use(ElementPlus).provide(SERVICES,fixture.s).provide(ID_INJECTION_KEY,{prefix:2048,current:0}).provide(ZINDEX_INJECTION_KEY,{current:0}); return renderToString(app); };
  const homeHtml=await render(); assert.ok(homeHtml.includes('运行概览')); assert.ok(homeHtml.includes('通知公告'));
  await fixture.router.push('/user/profile?tab=details#account'); const profileHtml=await render(); assert.ok(profileHtml.includes('operator')); assert.ok(profileHtml.includes('个人中心'));
  assert.deepEqual(fixture.calls.filter(call => ['/login','/getInfo','/getRouters'].includes(call.url ?? '')).map(call => call.url),['/login','/getInfo','/getRouters']);
  assert.equal(fixture.s.tags.visited.some(tag => tag.path === '/index'),true); assert.equal(fixture.s.tags.visited.some(tag => tag.path === '/user/profile'),true);
});

test('真实InnerLink保留嵌入与新窗口回退，非法协议不生成iframe',async () => {
  const component=await compile('layout/InnerLink.vue'), h=harness({guarded:false});
  h.router.addRoute({path:'/embedded',component,meta:{external:'https://example.com/docs'}});
  await h.router.push('/embedded');
  const render=() => {const app=createSSRApp(component);app.use(h.router).use(h.s.i18n).use(ElementPlus).provide(SERVICES,h.s);return renderToString(app);};
  const html=await render();assert.ok(html.includes('<iframe'));assert.ok(html.includes('https://example.com/docs'));assert.ok(html.includes('noopener noreferrer'));
  h.router.addRoute({path:'/invalid',component,meta:{external:'javascript:alert(1)'}});await h.router.push('/invalid');assert.equal((await render()).includes('<iframe'),false);
  assert.equal(h.calls.length,0);
});
