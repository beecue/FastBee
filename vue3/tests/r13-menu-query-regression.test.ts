import {test} from 'node:test';
import assert from 'node:assert/strict';
import {defineComponent,h} from 'vue';
import {createRouter,createMemoryHistory} from 'vue-router';
import {pathToFileURL} from 'node:url';
import {resolve} from 'node:path';
import type {createDynamicRoutes} from '../src/router/dynamic';
const source=process.env.R13_DYNAMIC_SOURCE??resolve(import.meta.dirname,'../src/router/dynamic.ts');
const production=await import(pathToFileURL(source).href) as {createDynamicRoutes:typeof createDynamicRoutes};
test('R13回归：空菜单query不追加问号且导航保持原query载荷',async()=>{
 const Page=defineComponent({render:()=>h('div')}),router=createRouter({history:createMemoryHistory(),routes:[]}),routes=production.createDynamicRoutes(router,{'fixture/index':Page},Page,Page,Page);
 const result=routes.install([{path:'/original',component:'Layout',children:[{path:'work',component:'fixture/index',query:'{"raw":"业务值","mode":"a b"}'}]}],['general'],[]);
 assert.equal(result.entries[0]?.path,'/original');
 const child=result.entries[0]?.children?.[0];assert.ok(child);await router.push(child.path);
 assert.equal(router.currentRoute.value.path,'/original/work');assert.deepEqual(router.currentRoute.value.query,{raw:'业务值',mode:'a b'});
 assert.equal(router.resolve('/original').meta.business,true);
});
