import {test} from 'node:test';
import assert from 'node:assert/strict';
import {defineComponent,h,ref} from 'vue';
import {RouterView} from 'vue-router';
import {harness,info,type Reply} from './harness';
import {fixture,route,body} from './r09-fixture';
import {mountMemory,controlledGlobals,type MemoryNode} from './memory-renderer';
import {component,all,click,press,update,settle,frameNodes,visible,deferred} from './r13-fixture';
import type {BackendMenu} from '../src/types';
const Root=defineComponent({setup:()=>()=>h(RouterView)});
function frames(noCache=false):BackendMenu[]{return[{path:'/frames',component:'Layout',meta:{title:'Original links'},children:[
 {path:'one',name:'One',component:'InnerLink',permissions:['frame:view'],meta:{title:'Original One',link:'https://controlled.invalid/one?original=a%20b#section',noCache}},
 {path:'two',name:'Two',component:'InnerLink',permissions:['frame:view'],meta:{title:'Original Two',link:'https://controlled.invalid/two'}},
]}];}
async function shell(options:{menus?:BackendMenu[];permissions?:string[];path?:string;views?:NonNullable<Parameters<typeof harness>[0]>['views'];topNav?:boolean;mobile?:boolean}={}){
 const restore=controlledGlobals(),Layout=await component('layout/index.vue'),Inner=await component('layout/InnerLink.vue'),f=harness({token:'controlled-r13',roles:['general'],permissions:options.permissions??['*:*:*'],components:{layout:Layout,redirect:await component('views/redirect.vue')},external:Inner,menus:options.menus??frames(),views:options.views});
 if(options.mobile)window.innerWidth=600;f.s.preferences.topNav=options.topNav??false;await f.router.push(options.path??'/external/One');const m=mountMemory(Root,f.s),v=m.mount();await settle();return{f,m,v,dispose(){m.unmount();restore();}};
}
function selectedMenu(root:MemoryNode){const menu=all(root).find(n=>n.props.mode==='horizontal');assert.ok(menu);return menu;}
async function selectGroup(root:MemoryNode,path:string){const handler=selectedMenu(root).props.onSelect;assert.equal(typeof handler,'function');await (handler as (path:string)=>void)(path);await settle();}
function sidebar(root:MemoryNode){const node=all(root).find(n=>n.props.id==='sidebar-menu');assert.ok(node);return node;}
async function closeTag(root:MemoryNode,path:string){const tag=all(root).find(n=>String(n.props.class).split(' ').includes('tag')&&all(n).some(child=>child.type==='a'&&String(child.props.href).split(/[?#]/)[0]===path));assert.ok(tag);const button=all(tag).find(n=>n.type==='button');assert.ok(button);await click(button);}
const menuSource:BackendMenu[]=[
 {path:'/group-a',component:'Layout',meta:{title:'Original A'},children:[
  {path:'work',name:'Work',component:'fixture/index',permissions:['work:list'],query:'{"mode":"a b","raw":"业务值"}',meta:{title:'Original work',icon:'device'}},
  {path:'detail',component:'fixture/index',hidden:true,permissions:['work:list'],meta:{title:'Hidden detail',activeMenu:'/group-a/work'}},
  {path:'denied',component:'fixture/index',permissions:['denied:list'],meta:{title:'Denied item'}},
 ]},
 {path:'/group-b',component:'Layout',meta:{title:'Original B'},children:[{path:'other',component:'fixture/index',meta:{title:'Original other'}}]},
];
test('R13导航：顶部设置真实控件持久化且移动端保留完整侧栏',async()=>{
 const c=await shell({menus:menuSource,permissions:['work:list'],path:'/group-a/work'});
 try{assert.equal(all(c.m.container).some(n=>n.props.mode==='horizontal'),false);const settings=all(c.m.container).find(n=>n.type==='button'&&n.props['aria-label']===c.f.s.t('app.settings'));assert.ok(settings);await click(settings);const field=all(c.m.container).find(n=>n.props.label===c.f.s.t('app.topNav'));assert.ok(field);const control=all(field).find(n=>typeof n.props['onUpdate:modelValue']==='function');assert.ok(control);update(control,true);await settle();assert.ok(selectedMenu(c.m.container));assert.equal(JSON.parse(c.f.storage.getItem('fastbee.preferences')!).topNav,true);const next=harness({storage:c.f.storage,guarded:false});assert.equal(next.s.preferences.topNav,true);update(control,false);await settle();assert.equal(all(c.m.container).some(n=>n.props.mode==='horizontal'),false);assert.ok(c.m.text().includes('Original B'));}finally{c.dispose();}
});
test('R13导航：动态父分组切换、隐藏项和撤权过滤来自真实菜单树',async()=>{
 const c=await shell({menus:menuSource,permissions:['work:list'],path:'/group-a/work',topNav:true});
 try{assert.equal(selectedMenu(c.m.container).props['default-active'],'/group-a');assert.ok(JSON.stringify(sidebar(c.m.container),(key,value)=>key==='parent'?undefined:value).includes('Original work'));assert.equal(JSON.stringify(sidebar(c.m.container),(key,value)=>key==='parent'?undefined:value).includes('Original other'),false);assert.equal(c.m.text().includes('Hidden detail'),false);assert.equal(c.m.text().includes('Denied item'),false);await selectGroup(c.m.container,'/group-b');assert.equal(c.f.router.currentRoute.value.path,'/group-a/work');assert.ok(JSON.stringify(sidebar(c.m.container),(key,value)=>key==='parent'?undefined:value).includes('Original other'));assert.equal(selectedMenu(c.m.container).props['default-active'],'/group-b');c.f.s.user.permissions=[];await settle();assert.equal(JSON.stringify(sidebar(c.m.container),(key,value)=>key==='parent'?undefined:value).includes('Original work'),false);}finally{c.dispose();}
});
test('R13导航：隐藏详情沿activeMenu选择父菜单且原query不被改写',async()=>{
 const c=await shell({menus:menuSource,permissions:['work:list'],path:'/group-a/detail?original=one#section',topNav:true});
 try{assert.equal(selectedMenu(c.m.container).props['default-active'],'/group-a');const target=all(sidebar(c.m.container)).find(n=>typeof n.props.index==='string'&&n.props.index.startsWith('/group-a/work?'));assert.ok(target);await click(target);assert.equal(c.f.router.currentRoute.value.path,'/group-a/work');assert.deepEqual(c.f.router.currentRoute.value.query,{mode:'a b',raw:'业务值'});}finally{c.dispose();}
});
test('R13导航：根首页菜单展开和叶项切换使用真实Router',async()=>{
 const source:BackendMenu[]=[{path:'/',component:'Layout',children:[{path:'index',component:'fixture/index',meta:{title:'Original root home'}}]},...menuSource];
 const c=await shell({menus:source,permissions:['work:list'],path:'/group-a/work',topNav:true});
 try{assert.equal(selectedMenu(c.m.container).props['default-active'],'/group-a');assert.ok(c.m.text().includes('Original root home'));await selectGroup(c.m.container,'/user/profile');assert.equal(c.f.router.currentRoute.value.path,'/user/profile');assert.ok(all(c.m.container).some(n=>String(n.props.class).includes('top-leaf')));}finally{c.dispose();}
});
test('R13导航：外站菜单保留合法href和原query/hash且不误用内站push',async()=>{
 const source:BackendMenu[]=[{path:'https://controlled.invalid/docs?raw=a%20b#part',name:'Docs',component:'InnerLink',meta:{title:'Original docs'}},{path:'https://controlled.invalid/new?raw=a%20b#part',name:'New',meta:{title:'Original new'}}];
 const c=await shell({menus:source,path:'/index',topNav:true});
 try{const anchor=all(c.m.container).find(n=>n.type==='a'&&n.props.href==='https://controlled.invalid/new?raw=a%20b#part');assert.ok(anchor);assert.equal(anchor.props.rel,'noopener noreferrer');await selectGroup(c.m.container,'/external/New');assert.equal(c.f.router.currentRoute.value.path,'/index');await selectGroup(c.m.container,'/external/Docs');assert.equal(c.f.router.currentRoute.value.path,'/external/Docs');assert.equal(frameNodes(c.m.container)[0]?.props.src,'https://controlled.invalid/docs?raw=a%20b#part');}finally{c.dispose();}
});
test('R13 iframe：关闭非当前标签仅释放归属节点，当前节点身份保持',async()=>{
 const c=await shell();try{const one=frameNodes(c.m.container)[0]!;await c.f.router.push('/external/Two');await settle();const two=frameNodes(c.m.container).find(n=>n.props.src==='https://controlled.invalid/two')!;assert.equal(visible(one),false);assert.equal(visible(two),true);await closeTag(c.m.container,'/external/One');assert.equal(frameNodes(c.m.container).length,1);assert.equal(frameNodes(c.m.container)[0],two);assert.equal(c.f.router.currentRoute.value.path,'/external/Two');assert.equal(all(c.m.container).includes(one),false);}finally{c.dispose();}
});
test('R13 iframe：关闭当前标签返回前一标签原query/hash与iframe身份',async()=>{
 const c=await shell({path:'/external/One?original=a%20b&many=1&many=2#part'});try{const expected=c.f.router.currentRoute.value.fullPath,one=frameNodes(c.m.container)[0]!;await c.f.router.push('/external/Two');await settle();await closeTag(c.m.container,'/external/Two');assert.equal(c.f.router.currentRoute.value.fullPath,expected);assert.deepEqual(c.f.router.currentRoute.value.query,{original:'a b',many:['1','2']});assert.equal(frameNodes(c.m.container)[0],one);assert.equal(visible(one),true);}finally{c.dispose();}
});
test('R13 iframe：实际刷新按钮释放旧节点且同URL重新加载',async()=>{
 const c=await shell();try{
 const old=frameNodes(c.m.container)[0]!;
 await c.f.router.push('/external/Two');await settle();
 const other=frameNodes(c.m.container).find(node=>node!==old);assert.ok(other);
 (other.props.onLoad as (event:unknown)=>void)({currentTarget:other});await settle();
 await c.f.router.push('/external/One');await settle();
 const button=all(c.m.container).find(n=>n.type==='button'&&n.props['aria-label']===c.f.s.t('app.refresh'));assert.ok(button);await click(button);const current=frameNodes(c.m.container).find(node=>node.props.src===old.props.src)!;assert.notEqual(current,old);assert.equal(current.props.src,old.props.src);assert.equal(all(c.m.container).includes(old),false);
 assert.ok(frameNodes(c.m.container).includes(other));
 assert.equal(other.parent!.props['aria-busy'],false);}finally{c.dispose();}
});
test('R13 iframe：实际标签关闭全部命令清理节点并返回首页',async()=>{
 const c=await shell();try{await c.f.router.push('/external/Two');await settle();const dropdown=all(c.m.container).find(n=>typeof n.props.onCommand==='function');assert.ok(dropdown);await (dropdown.props.onCommand as (value:string)=>Promise<void>)('all');await settle();assert.equal(c.f.router.currentRoute.value.path,'/index');assert.equal(frameNodes(c.m.container).length,0);}finally{c.dispose();}
});
test('R13 iframe：noCache页面离开即释放且返回创建新节点',async()=>{
 const c=await shell({menus:frames(true)});try{const one=frameNodes(c.m.container)[0]!;await c.f.router.push('/external/Two');await settle();assert.equal(frameNodes(c.m.container).length,1);assert.equal(all(c.m.container).includes(one),false);await c.f.router.push('/external/One');await settle();const next=frameNodes(c.m.container).find(n=>String(n.props.src).includes('/one?'));assert.ok(next);assert.notEqual(next,one);}finally{c.dispose();}
});
test('R13 iframe：撤权和强制改密立即释放归属节点且不重接旧页',async()=>{
 const c=await shell({permissions:['frame:view']});try{await c.f.router.push('/external/Two');await settle();assert.equal(frameNodes(c.m.container).length,2);c.f.s.user.permissions=[];await settle();assert.equal(frameNodes(c.m.container).length,0);assert.ok(c.m.text().includes(c.f.s.t('request.forbidden')));c.f.s.user.permissions=['frame:view'];await settle();assert.equal(frameNodes(c.m.container).length,2);c.f.s.user.requirePassword(c.f.storage);await settle();assert.equal(frameNodes(c.m.container).length,0);}finally{c.dispose();}
});
test('R13 iframe：真实清会话释放全部节点和动态路由',async()=>{
 const c=await shell();try{await c.f.router.push('/external/Two');await settle();c.f.s.clearSession();await settle();assert.equal(frameNodes(c.m.container).length,0);assert.equal(c.f.s.tags.visited.length,0);assert.equal(c.f.s.menus.entries.length,0);assert.equal(c.f.router.getRoutes().some(r=>r.name==='menu:/external/One'),false);}finally{c.dispose();}
});
test('R13 iframe：旧会话菜单异步迟到不重新安装外链或路由',async()=>{
 const restore=controlledGlobals(),Layout=await component('layout/index.vue'),pending=deferred<Reply>(),f=harness({token:'old-session',components:{layout:Layout},external:await component('layout/InnerLink.vue')});await f.s.ensureInfo();f.handlers.set('GET /getRouters',()=>pending.promise);const flight=f.s.ensureMenus();await settle();f.s.clearSession();f.s.user.begin('next-session',f.storage);f.s.user.apply(info(),f.storage);f.s.user.menusReady=true;await f.router.push('/index');const m=mountMemory(Root,f.s);
 try{m.mount();await settle();pending.resolve({body:{code:200,data:frames()}});await assert.rejects(flight);await settle();assert.equal(f.s.user.token,'next-session');assert.equal(f.s.menus.entries.length,0);assert.equal(f.router.getRoutes().some(r=>r.path==='/external/One'),false);assert.equal(frameNodes(m.container).length,0);}finally{pending.resolve({body:{code:200,data:[]}});m.unmount();restore();}
});
test('R13 iframe：通用frame真实load/error、重试及旧节点迟到隔离',async()=>{
 const f=fixture(),src=ref('https://controlled.invalid/first?x=1#part'),Frame=await component('components/iFrame/index.vue');await route(f);const m=await f.mount(defineComponent({setup:()=>()=>h(Frame,{src:src.value,title:'Original title'})}));m.mount();await settle();
 try{const old=frameNodes(m.container)[0]!;assert.equal(all(m.container).find(n=>n.props.class==='frame-container')?.props['aria-busy'],true);(old.props.onLoad as (e:unknown)=>void)({currentTarget:old});await settle();assert.equal(all(m.container).find(n=>n.props.class==='frame-container')?.props['aria-busy'],false);src.value='https://controlled.invalid/second';await settle();const current=frameNodes(m.container)[0]!;assert.notEqual(current,old);(old.props.onError as (e:unknown)=>void)({currentTarget:old});await settle();assert.equal(m.text().includes(f.s.t('request.failed')),false);(current.props.onError as (e:unknown)=>void)({currentTarget:current});await settle();assert.ok(m.text().includes(f.s.t('request.failed')));await press(m.container,f.s.t('app.retry'));assert.notEqual(frameNodes(m.container)[0],current);assert.equal(frameNodes(m.container)[0]?.props.src,src.value);}finally{m.unmount();}
});
test('R13 iframe：非法scheme、网络路径和编码绕过均不产生实际iframe',async()=>{
 const f=fixture(),src=ref('javascript:alert(1)'),Frame=await component('components/iFrame/index.vue');await route(f);const m=await f.mount(defineComponent({setup:()=>()=>h(Frame,{src:src.value})}));m.mount();await settle();
 try{for(const value of ['javascript:alert(1)','data:text/html,bad','//outside.invalid','/%2foutside.invalid','/\\outside.invalid','https://user:secret@controlled.invalid']){src.value=value;await settle();assert.equal(frameNodes(m.container).length,0,value);}src.value='/prod-api/druid/login.html?raw=a%20b#part';await settle();assert.equal(frameNodes(m.container)[0]?.props.src,src.value);assert.equal(f.calls.length,0);}finally{m.unmount();}
});
for(const [page,permission,src] of [['tool/swagger/index.vue','tool:swagger:list','/prod-api/swagger-ui/index.html'],['monitor/druid/index.vue','monitor:druid:list','/prod-api/druid/login.html']] as const)test('R13消费者：'+page+'沿同源frame及原权限生命周期',async()=>{
 const f=fixture([permission],['general']);await route(f);const m=await f.mount(await component('views/'+page));try{m.mount();await settle();assert.equal(frameNodes(m.container)[0]?.props.src,src);assert.equal(frameNodes(m.container)[0]?.props.referrerpolicy,'same-origin');f.s.user.permissions=[];await settle();assert.equal(frameNodes(m.container).length,0);assert.ok(m.text().includes(f.s.t('request.forbidden')));assert.equal(f.calls.length,0);}finally{m.unmount();}
});
function fill(root:MemoryNode,values=['Old-123','New-456','New-456']){const fields=all(root).filter(n=>n.props.type==='password'&&typeof n.props['onUpdate:modelValue']==='function');assert.equal(fields.length,3);fields.forEach((node,i)=>update(node,values[i]));}
function submit(root:MemoryNode){const form=all(root).find(n=>typeof n.props.onSubmit==='function');assert.ok(form);return (form.props.onSubmit as (event:unknown)=>Promise<void>)({preventDefault(){}});}
test('R13改密：真实独立页面、守卫、失败重试和原API成功登出闭环',async()=>{
 const restore=controlledGlobals(),f=harness({token:'password-session',needChangePwd:true,components:{password:await component('views/change-password.vue'),layout:await component('layout/index.vue')}});await f.router.push('/index?raw=original#part');const m=mountMemory(Root,f.s);
 try{m.mount();await settle();assert.equal(f.router.currentRoute.value.path,'/change-password');assert.equal(f.router.currentRoute.value.query.redirect,'/index?raw=original#part');assert.equal(f.calls.some(c=>c.url==='/getRouters'),false);assert.equal(all(m.container).some(n=>n.props.id==='sidebar-menu'),false);fill(m.container);f.handlers.set('PUT /system/user/profile/updatePwd',()=>({body:{code:500,msg:'controlled password refusal'}}));await submit(m.container);await settle();assert.ok(m.text().includes('controlled password refusal'));assert.equal(f.s.user.needChangePwd,true);await f.router.push('/user/profile');assert.equal(f.router.currentRoute.value.path,'/change-password');f.handlers.set('PUT /system/user/profile/updatePwd',()=>({body:{code:200}}));await submit(m.container);await settle();assert.equal(f.router.currentRoute.value.path,'/login');assert.equal(f.s.user.token,'');assert.equal(f.calls.filter(c=>c.url==='/logout').length,1);const calls=f.calls.filter(c=>c.url==='/system/user/profile/updatePwd');assert.equal(calls.length,2);for(const call of calls){assert.deepEqual(body(call),{oldPassword:'Old-123',newPassword:'New-456'});assert.equal(call.headers.Authorization,'Bearer password-session');}}finally{m.unmount();restore();}
});
test('R13改密：实际表单校验失败不请求接口且新会话不接受旧成功',async()=>{
 const f=fixture(),pending=deferred<Reply>();await route(f);f.s.user.requirePassword(f.storage);const m=await f.mount(await component('components/PasswordForm.vue'));m.mount();await settle();
 try{fill(m.container,['Old-123','123','different']);await submit(m.container);assert.equal(f.calls.length,0);fill(m.container);f.handlers.set('PUT /system/user/profile/updatePwd',()=>pending.promise);const request=submit(m.container);await settle();f.s.user.begin('next-user',f.storage);f.s.user.apply(info(true),f.storage);pending.resolve({body:{code:200}});await request;await settle();assert.equal(f.s.user.token,'next-user');assert.equal(f.s.user.needChangePwd,true);assert.equal(f.calls.some(c=>c.url==='/logout'),false);assert.equal(m.text().includes('Session changed'),false);}finally{pending.resolve({body:{code:200}});m.unmount();}
});
async function redirectFixture(path:string,stringParam=false,permissions=['*:*:*']){
 const Redirect=await component('views/redirect.vue'),Layout=await component('layout/index.vue'),restore=controlledGlobals(),source:BackendMenu[]=[{path:'/lab',component:'Layout',children:[{path:'live',component:'fixture/index',permissions:['lab:view'],meta:{title:'Original live'}}]}],f=harness({token:'redirect-session',roles:['general'],permissions,components:{layout:Layout,redirect:Redirect},menus:source});
 if(stringParam)f.router.addRoute({path:'/jump/:path(.*)',component:Redirect,meta:{business:true,noTag:true}});
 await f.router.push(path);const m=mountMemory(Root,f.s);m.mount();await settle();return{f,m,dispose(){m.unmount();restore();}};
}
for(const [name,path,stringParam] of [['数组','/redirect/lab/live?raw=业务值&many=1&many=2#part',false],['字符串','/jump/lab/live?raw=业务值&many=1&many=2#part',true]] as const)test('R13 redirect：实际'+name+'参数保留query数组、业务值、hash与标签',async()=>{
 const c=await redirectFixture(path,stringParam);try{assert.equal(c.f.router.currentRoute.value.path,'/lab/live');assert.deepEqual(c.f.router.currentRoute.value.query,{raw:'业务值',many:['1','2']});assert.equal(c.f.router.currentRoute.value.hash,'#part');assert.ok(c.f.s.tags.visited.some(tag=>tag.path==='/lab/live'&&tag.fullPath===c.f.router.currentRoute.value.fullPath));assert.equal(c.f.s.tags.visited.some(tag=>tag.path.startsWith('/redirect/')),false);}finally{c.dispose();}
});
test('R13 redirect：非法站外路径不能开放跳转且越权目标经真实守卫拒绝',async()=>{
 for(const path of ['/redirect/%2F%2Foutside.invalid','/redirect/%5Coutside.invalid']){const c=await redirectFixture(path);try{assert.equal(c.f.router.currentRoute.value.path,'/index');assert.equal(frameNodes(c.m.container).length,0);assert.equal(c.f.s.user.token,'redirect-session');}finally{c.dispose();}}
 const denied=await redirectFixture('/index',false,['lab:view']);try{denied.f.s.user.permissions=[];await denied.f.router.push('/redirect/lab/live?raw=original#part');await settle();assert.equal(denied.f.router.currentRoute.value.path,'/401');assert.equal(denied.f.s.tags.visited.some(tag=>tag.path==='/lab/live'),false);assert.equal(frameNodes(denied.m.container).length,0);}finally{denied.dispose();}
});
test('R13缓存：业务页与iframe切换保留实际组件，刷新后redirect返回新缓存',async()=>{
 let serial=0;const Probe=defineComponent({setup(){const id=++serial,value=ref('original');return()=>h('input',{'data-probe':id,value:value.value,onInput:(event:Event)=>{value.value=(event.target as HTMLInputElement).value;}});}}),source:BackendMenu[]=[...frames(),{path:'/lab',component:'Layout',children:[{path:'live',component:'fixture/index',meta:{title:'Original live'}}]}];
 const c=await shell({menus:source,path:'/lab/live?raw=original#part',views:{'fixture/index':Probe}});
 try{const input=all(c.m.container).find(n=>n.props['data-probe']);assert.ok(input);(input.props.onInput as (event:unknown)=>void)({target:{value:'retained business state'}});await settle();await c.f.router.push('/external/One');await settle();await c.f.router.push('/lab/live?raw=original#part');await settle();assert.equal(all(c.m.container).find(n=>n.props['data-probe']),input);assert.equal(input.props.value,'retained business state');const refresh=all(c.m.container).find(n=>n.type==='button'&&n.props['aria-label']===c.f.s.t('app.refresh'));assert.ok(refresh);await click(refresh);const current=all(c.m.container).find(n=>n.props['data-probe']);assert.ok(current);assert.notEqual(current,input);assert.equal(current.props.value,'original');await c.f.router.push('/redirect/lab/live?raw=original#part');await settle();assert.equal(c.f.router.currentRoute.value.fullPath,'/lab/live?raw=original#part');assert.equal(all(c.m.container).find(n=>n.props['data-probe']),current);}finally{c.dispose();}
});

test('R13导航：移动端顶部模式仍显示完整父子导航供侧栏选择',async()=>{
 const c=await shell({menus:menuSource,permissions:['work:list'],path:'/group-a/work',topNav:true,mobile:true});try{const text=JSON.stringify(sidebar(c.m.container),(key,value)=>key==='parent'?undefined:value);assert.ok(text.includes('Original work'));assert.ok(text.includes('Original other'));assert.ok(text.includes('Original B'));assert.equal(all(c.m.container).some(n=>String(n.props.class).includes('top-leaf')),false);}finally{c.dispose();}
});
test('R13导航：侧栏选中含原query的菜单索引且分组不修改源树',async()=>{
 const c=await shell({menus:menuSource,permissions:['work:list'],path:'/group-a/detail',topNav:true});try{const before=JSON.stringify(c.f.s.menus.source),menu=all(sidebar(c.m.container)).find(n=>n.props['default-active']);assert.ok(menu);assert.ok(String(menu.props['default-active']).startsWith('/group-a/work?'));await selectGroup(c.m.container,'/group-b');await selectGroup(c.m.container,'/group-a');assert.equal(JSON.stringify(c.f.s.menus.source),before);}finally{c.dispose();}
});
test('R13 iframe：原登出API成功或失败都清理本地归属节点',async()=>{
 for(const failure of [false,true]){const c=await shell();try{c.f.handlers.set('POST /logout',()=>({body:failure?{code:500,msg:'controlled logout refusal'}:{code:200}}));assert.equal(frameNodes(c.m.container).length,1);await c.f.s.logout();await settle();assert.equal(c.f.calls.filter(call=>call.url==='/logout').length,1);assert.equal(c.f.s.user.token,'');assert.equal(c.f.router.currentRoute.value.path,'/login');assert.equal(frameNodes(c.m.container).length,0);assert.equal(c.f.s.tags.visited.length,0);}finally{c.dispose();}}
});
