import { createPinia } from 'pinia';
import { createRouter, createMemoryHistory } from 'vue-router';
import { defineComponent, h } from 'vue';
import { AxiosError, AxiosHeaders } from 'axios';
import type { InternalAxiosRequestConfig, AxiosResponse } from 'axios';
import type { PageComponents } from '../src/router/records';
import { createBaseRoutes } from '../src/router/records';
import { createDynamicRoutes } from '../src/router/dynamic';
import type { ViewRegistry } from '../src/router/dynamic';
import { installGuards } from '../src/router/guard';
import { createServices } from '../src/core/services';
import { MemoryStorage, TOKEN_KEY } from '../src/utils/storage';
import type { UserInfo, BackendMenu } from '../src/types';
export interface Reply { status?: number; body: unknown; headers?: Record<string,string>; }
export type Handler = (config: InternalAxiosRequestConfig) => Reply | Promise<Reply>;
export function info(needChangePwd = false, permissions = ['*:*:*'], roles = ['admin']): UserInfo { return { code:200,user:{userId:1,userName:'operator',nickName:'Operator'},roles,permissions,needChangePwd }; }
export function harness(options: { token?: string; storage?: MemoryStorage; guarded?: boolean; permissions?: string[]; roles?: string[]; needChangePwd?: boolean; menus?: BackendMenu[]; components?: Partial<PageComponents>; views?: ViewRegistry; parent?: PageComponents["layout"]; external?: PageComponents["layout"] } = {}) {
  const pinia = createPinia(), storage = options.storage ?? new MemoryStorage(), calls: InternalAxiosRequestConfig[] = [], errors: string[] = [], warnings: string[] = [], saved: string[] = [];
  let closes = 0, loadings = 0;
  if (options.token) storage.setItem(TOKEN_KEY,options.token);
  const Page = defineComponent({ name:'FixturePage',setup:() => () => h('div','Controlled page fixture') });
  const router = createRouter({ history:createMemoryHistory(),routes:createBaseRoutes({ layout:Page,bigScreen:Page,login:Page,register:Page,password:Page,home:Page,profile:Page,error:Page,redirect:Page,...options.components }) });
  const routes = createDynamicRoutes(router,{ 'fixture/index':Page,...options.views },options.components?.layout??Page,options.parent??Page,options.external??Page);
  const handlers = new Map<string,Handler>([
    ['POST /login',() => ({body:{code:200,token:'session-a'}})], ['GET /getInfo',() => ({body:info(options.needChangePwd,options.permissions,options.roles)})],
    ['GET /getRouters',() => ({body:{code:200,data:options.menus ?? []}})], ['GET /app/language/list',() => ({body:{code:200,rows:[],total:0}})],
    ['POST /app/preferences/addOrUpdate',() => ({body:{code:0,data:1,msg:''}})],
    ['POST /logout',() => ({body:{code:200}})], ['PUT /system/user/profile/updatePwd',() => ({body:{code:200}})],
  ]);
  const s = createServices({ pinia,router,routes,storage,baseURL:'/prod-api',adapter:async config => {
    calls.push(config);
    const handler = handlers.get((config.method ?? 'get').toUpperCase() + ' ' + config.url);
    if (!handler) throw new Error('UNDECLARED_REQUEST: ' + config.url);
    const reply = await handler(config), response: AxiosResponse<unknown> = { config, data:reply.body,status:reply.status ?? 200,statusText:'controlled',headers:AxiosHeaders.from(reply.headers ?? {}) };
    if (response.status >= 400) throw new AxiosError('Controlled HTTP error',undefined,config,undefined,response);
    return response;
  },ui:{ error:message => { errors.push(message); },warning:message => { warnings.push(message); },success:() => undefined,loading:() => { loadings++; return {close:() => {closes++;}}; },save:(_blob,name) => { saved.push(name); } } });
  if (options.guarded !== false) installGuards(router,s);
  return { s,pinia,router,storage,handlers,calls,errors,warnings,saved,loading:() => ({loadings,closes}) };
}
export async function flush() { await new Promise<void>(resolve => setImmediate(resolve)); }
