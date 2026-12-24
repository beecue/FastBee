import { test } from 'node:test';
import assert from 'node:assert/strict';
import { defineComponent,h,ref,nextTick } from 'vue';
import { readFile,mkdir,writeFile } from 'node:fs/promises';
import { resolve } from 'node:path';
import { utils,write } from 'xlsx';
import JSZip from 'jszip';
import { harness,info } from './harness';
import { compileClient,mountMemory,settle,controlledGlobals,type MemoryNode } from './memory-renderer';
import { createAdminList,treeRows } from '../src/core/admin';
import { editorGroups } from '../src/core/editor-layout';
import { createSystemUserApi } from '../src/api/admin/system/user';
import { createSystemRoleApi } from '../src/api/admin/system/role';
import { createMonitorJobApi } from '../src/api/admin/monitor/job';
import { createToolGenApi } from '../src/api/admin/tool/gen';
import { createAdminRoutes } from '../src/router/admin';
import { controlCatalog,makeDesignerNode,copyDesignerNode,validateDesigner,flattenDesigner,formDefaults,designerRules,designerTimeLimits,generateDesignerCode } from '../src/core/designer';
import { validateQuartz,nextQuartzTimes } from '../src/core/quartz';
import { exportLanguageWorkbook,importLanguageWorkbook,languageZip } from '../src/core/language-workbook';
import type { Entity } from '../src/types/admin';
function fixture(permissions=['*:*:*']){const f=harness({token:'controlled-session',guarded:false});f.s.user.apply(info(false,permissions),f.storage);return f;}
function all(node:MemoryNode):MemoryNode[]{return [node,...node.children.flatMap(all)];}
function button(root:MemoryNode,label:string){const result=all(root).filter(node=>node.type==='button'&&(node.text+node.children.map(child=>child.text).join(' ')).trim()===label&&node.props.disabled!==true).at(-1);assert.ok(result,'按钮 '+label);return result;}
async function click(root:MemoryNode,label:string){const node=button(root,label);assert.notEqual(node.props.disabled,true);assert.equal(typeof node.props.onClick,'function');await (node.props.onClick as (event:unknown)=>unknown)({stopPropagation(){},preventDefault(){}});await settle();}
function reply(data:unknown=[]){return {body:{code:200,data,rows:Array.isArray(data)?data:[],total:Array.isArray(data)?data.length:0}};}
test('R07-01 原API授权、批量、调度和生成载荷经真实HttpClient保持',async()=>{
  const f=fixture();for(const [method,url] of [['PUT','/system/user/authRole'],['PUT','/system/role/authUser/selectAll'],['PUT','/monitor/job/run'],['POST','/tool/gen/importTable'],['GET','/tool/gen/getDataNames']])f.handlers.set(method+' '+url,()=>reply());
  await createSystemUserApi(f.s.http).updateAuthRole({userId:7,roleIds:'1,3'});assert.deepEqual(f.calls.at(-1)?.params,{userId:7,roleIds:'1,3'});
  await createSystemRoleApi(f.s.http).authUserSelectAll({roleId:4,userIds:'7,9'});assert.deepEqual(f.calls.at(-1)?.params,{roleId:4,userIds:'7,9'});
  await createMonitorJobApi(f.s.http).runJob(8,'DEFAULT');assert.deepEqual(JSON.parse(String(f.calls.at(-1)?.data)),{jobId:8,jobGroup:'DEFAULT'});
  await createToolGenApi(f.s.http).importTable({tables:'one,two',dataName:'Fastbee'});assert.deepEqual(f.calls.at(-1)?.params,{tables:'one,two',dataName:'Fastbee'});await createToolGenApi(f.s.http).listDataSource();
  assert.ok(f.calls.every(call=>call.headers.Authorization==='Bearer controlled-session'&&call.headers.language==='zh-CN'));
});
test('R07-02 列表日期、排序、分页、必填与失败保留采用生产模型',async()=>{
  const f=fixture(),seen:Entity[]=[],writes:Entity[]=[];let fail=true;
  const model=createAdminList(f.s,{title:'admin.post',pk:'id',permission:'system:post',columns:[],filters:[],list:async query=>{seen.push(query);return {code:200,rows:[{id:7,name:'原值'}],total:81};},fields:[{key:'name',label:'fields.postName',required:true}],add:async data=>{writes.push(data);if(fail)throw Error('controlled write failure');return {code:200};}});
  model.state.dates=['2026-12-01','2026-12-11'];model.state.query.pageNum=3;await model.load();assert.equal(seen[0]?.pageNum,3);assert.deepEqual(seen[0]?.params,{beginTime:'2026-12-01',endTime:'2026-12-11'});
  await model.edit();await model.save();assert.equal(writes.length,0);assert.ok(model.state.formError);model.state.form.name='有效名称';await model.save();assert.equal(writes.length,1);assert.equal(model.state.open,true);assert.equal(model.state.form.name,'有效名称');fail=false;await model.save();assert.equal(model.state.open,false);
  model.sort({prop:'createTime',order:'descending'});await settle();assert.equal(seen.at(-1)?.isAsc,'desc');assert.equal(seen.at(-1)?.pageNum,1);model.reset();await settle();assert.deepEqual(model.state.dates,[]);
});
test('R07-03 权限拒绝、取消与失败不得执行监控危险动作',async()=>{
  const f=fixture(['monitor:online:list']),model=createAdminList(f.s,{title:'admin.online',pk:'tokenId',permission:'monitor:online',list:async()=>({code:200,rows:[]}),columns:[],filters:[]});let writes=0;
  f.s.confirm=async()=>true;assert.equal(await model.act('forceLogout',async()=>{writes++;},true),false);assert.equal(writes,0);assert.ok(f.errors.length);
  f.s.user.apply(info(false,['*:*:*']),f.storage);f.s.confirm=async()=>false;assert.equal(await model.act('forceLogout',async()=>{writes++;},true),false);assert.equal(writes,0);
  f.s.confirm=async()=>true;assert.equal(await model.act('forceLogout',async()=>{writes++;throw Error('controlled refusal');},true),false);assert.equal(writes,1);assert.ok(f.errors.includes('controlled refusal'));
});
test('R07-04 旧会话详情与已卸载列表迟到响应不覆盖当前状态',async()=>{
  const f=fixture();let finish:(value:{code:number;data:Entity})=>void=()=>{},resolveRows:(value:{code:number;rows:Entity[]})=>void=()=>{};
  const model=createAdminList(f.s,{title:'admin.user',pk:'userId',permission:'system:user',columns:[],filters:[],list:()=>new Promise(resolve=>{resolveRows=resolve;}),fetch:()=>new Promise(resolve=>{finish=resolve;})});
  const pending=model.edit({userId:7});f.s.user.begin('new-session',f.storage);f.s.user.apply(info(false,['system:user:list']),f.storage);finish({code:200,data:{userId:7,secret:'old'}});await pending;assert.equal(model.state.open,false);assert.equal(model.state.form.secret,undefined);
  const rows=model.load();model.dispose();resolveRows({code:200,rows:[{userId:7}]});await rows;assert.deepEqual(model.state.rows,[]);
});
test('R07-05 树、原隐藏路由参数和权限元数据保持',()=>{
  assert.equal((treeRows([{id:1,parentId:0},{id:2,parentId:1}])[0]?.children as Entity[])[0]?.id,2);
  const page=defineComponent({render:()=>null}),views=Object.fromEntries(['system/user/authRole','system/role/authUser','system/dict/data','monitor/job/log','tool/gen/editTable'].map(name=>[name,page])),routes=createAdminRoutes(page,views);
  assert.equal(routes.length,5);assert.ok(routes.some(route=>route.path==='/system/user-auth'&&route.children?.some(child=>child.path.startsWith('role/:userId'))&&Array.isArray(route.meta?.permissions)&&route.meta.permissions.includes('system:user:edit')));assert.ok(routes.some(route=>route.children?.some(child=>child.path.includes('index/:jobId'))));assert.equal(createAdminRoutes(page,{}).length,0);
});
for(const language of ['zh-CN','en-US'])test('R07-06 真实用户页新增、非法表单、导入失败和中英 '+language,async()=>{
  const f=harness({token:'controlled-session',guarded:false});
  await f.s.setLanguage(language);
  f.s.user.apply(info(),f.storage);
  f.handlers.set('GET /system/user/list',()=>reply([{userId:7,userName:'kept',nickName:'Original',status:'0'}]));f.handlers.set('GET /system/user/deptTree',()=>reply([{id:4,label:'研发',children:[]}]));f.handlers.set('GET /system/config/configKey/sys.user.initPassword',()=>({body:{code:200,msg:'Initial-123'}}));f.handlers.set('GET /system/user/',()=>({body:{code:200,data:{},roles:[{roleId:3,roleName:'custom',status:'0'}],posts:[]}}));for(const name of ['sys_normal_disable','sys_user_sex'])f.handlers.set('GET /system/dict/data/type/'+name,()=>reply([{dictLabel:'原字典值',dictValue:'0'}]));f.handlers.set('POST /system/user/importData',()=>({body:{code:500,msg:'controlled import refusal'}}));
  const m=mountMemory(await compileClient('views/system/user/index.vue'),f.s);try{m.mount();await settle();assert.ok(m.text().includes('Original'));assert.ok(m.text().includes(f.s.t('admin.user')));await click(m.container,f.s.t('admin.add'));await click(m.container,f.s.t('app.save'));assert.equal(f.calls.filter(call=>call.method==='post').length,0);assert.ok(m.text().includes(f.s.t('fields.nickName')));await click(m.container,f.s.t('admin.import'));const input=all(m.container).find(node=>node.type==='input'&&node.props.type==='file');assert.ok(input);(input.props.onChange as (event:unknown)=>void)({target:{files:[new File(['x'],'users.xlsx')]}});await settle();f.s.confirm=async()=>true;await click(m.container,f.s.t('admin.import'));assert.ok(f.errors.includes('controlled import refusal'),JSON.stringify({errors:f.errors,calls:f.calls.map(call=>call.url)}));assert.ok(m.text().includes('Original'));}finally{m.unmount();}
});
test('R07-07 真实角色页权限树失败后保存保持原授权',async()=>{
  const f=fixture();f.handlers.set('GET /system/role/list',()=>reply([{roleId:3,roleName:'Custom',roleKey:'custom',roleSort:1,status:'0'}]));f.handlers.set('GET /system/dict/data/type/sys_normal_disable',()=>reply([]));f.handlers.set('GET /system/role/3',()=>reply({roleId:3,roleName:'Custom',roleKey:'custom',roleSort:1,status:'0'}));f.handlers.set('GET /system/menu/roleMenuTreeselect/3',()=>({body:{code:500,msg:'controlled menu refusal'}}));const m=mountMemory(await compileClient('views/system/role/index.vue'),f.s);try{m.mount();await settle();await click(m.container,f.s.t('admin.edit'));await click(m.container,f.s.t('app.save'));assert.equal(f.calls.some(call=>call.method==='put'),false);assert.ok(m.text().includes(f.s.t('admin.permissionsUnavailable')));}finally{m.unmount();}
});
test('R07-08 缓存清理真实SFC取消、失败、原值保持',async()=>{
  const f=fixture();f.handlers.set('GET /monitor/cache/getNames',()=>reply([{cacheName:'kept:',remark:'Original'}]));f.handlers.set('DELETE /monitor/cache/clearCacheAll',()=>({body:{code:500,msg:'controlled clear refusal'}}));const m=mountMemory(await compileClient('views/monitor/cache/list.vue'),f.s);try{m.mount();await settle();f.s.confirm=async()=>false;await click(m.container,f.s.t('admin.cleanAll'));assert.equal(f.calls.filter(call=>call.method==='delete').length,0);f.s.confirm=async()=>true;await click(m.container,f.s.t('admin.cleanAll'));assert.ok(m.text().includes('controlled clear refusal'));assert.ok(m.text().includes('Original'));}finally{m.unmount();}
});
test('R07-09 Quartz完整表达式与最近时间：特殊日、范围、步长、非法边界',()=>{
  for(const expression of ['0 */5 * * * ?','0 15 10 L * ?','0 0 8 15W * ?','0 0 9 ? * 2#1','0 0 9 ? * 6L','0 0 9 LW * ?','0 0 9 L-2 * ?','0 0 9 ? JAN-MAR MON-FRI 2027'])assert.equal(validateQuartz(expression),true,expression);
  for(const expression of ['60 * * * * ?','0 0 0 0 * ?','0 0 0 * 13 ?','0 0 0 * * 1','0 0 0 ? * 9','0 /0 0 * * ?','? 0 0 * * ?','0 0 0 ? * ?','0 0 0 L-99 * ?','0 0 0 0W * ?','0/2/3 0 0 * * ?','0, 0 0 * * ?'])assert.equal(validateQuartz(expression),false,expression);
  assert.deepEqual(nextQuartzTimes('0 0 9 ? * 2#1',new Date(2026,11,1),2).map(date=>[date.getFullYear(),date.getMonth(),date.getDate(),date.getHours()]),[[2026,11,7,9],[2027,0,4,9]]);assert.equal(nextQuartzTimes('invalid').length,0);
});
test('R07-10 工作簿使用真实SheetJS/ZIP，保留模块、多语言和旧XLS，拒绝原型键',async()=>{
  const languages=[{language:'zh-CN',country:'中国'},{language:'en-US',country:'USA'}],messages={'zh-CN':{app:{name:'应用'}},'en-US':{app:{name:'Application'}}};const data=exportLanguageWorkbook(messages,languages),parsed=importLanguageWorkbook(data,languages);assert.deepEqual(parsed.get('zh-CN'),messages['zh-CN']);assert.deepEqual(parsed.get('en-US'),messages['en-US']);const zip=await JSZip.loadAsync(await languageZip(parsed));assert.equal(JSON.parse(await zip.file('zh-CN/app.json')!.async('text')).app.name,'应用');
  const book=utils.book_new();utils.book_append_sheet(book,utils.aoa_to_sheet([['键值','USA'],['app.name','Legacy XLS']]));assert.equal((importLanguageWorkbook(write(book,{type:'array',bookType:'xls'}) as ArrayBuffer,languages).get('en-US')?.app as Entity).name,'Legacy XLS');
  const bad=utils.book_new();utils.book_append_sheet(bad,utils.aoa_to_sheet([['键值','USA'],['__proto__.polluted','x']]));assert.throws(()=>importLanguageWorkbook(write(bad,{type:'array',bookType:'xlsx'}) as ArrayBuffer,languages));assert.equal(({} as Entity).polluted,undefined);
});
test('R07-11 19控件、嵌套复制、校验与实际Vue3导出文件',async()=>{
  const f=fixture(),nodes=controlCatalog.map(control=>makeDesignerNode(control,f.s.t));assert.equal(nodes.length,19);const row=nodes.find(node=>node.tagIcon==='row')!;row.children=[copyDesignerNode(nodes[0]!)];const copy=copyDesignerNode(row);assert.notEqual(copy.children[0]!.vModel,row.children[0]!.vModel);assert.equal(validateDesigner(nodes),true);nodes[0]!.required=true;nodes[0]!.regList=[{pattern:'^[A-Z]+$',message:'UPPER'}];assert.equal((designerRules(nodes,f.s.t)[nodes[0]!.vModel]![1] as {pattern:RegExp}).pattern.test('ABC'),true);assert.equal((designerRules(nodes,f.s.t)[nodes[0]!.vModel]![1] as {pattern:RegExp}).pattern.test('abc'),false);const duplicate=copyDesignerNode(nodes[0]!);duplicate.vModel=nodes[0]!.vModel;assert.equal(validateDesigner([...nodes,duplicate]),false);assert.equal(flattenDesigner(nodes).length,20);
  const directory=resolve(import.meta.dirname,'../.checks/r18/designer-output');await mkdir(directory,{recursive:true});for(const type of ['file','dialog'] as const){const code=generateDesignerCode(nodes,{...formDefaults,formRef:'controlledForm',formModel:'controlledData',formRules:'controlledRules'},type);await writeFile(resolve(directory,type+'.vue'),code);assert.ok(code.includes('ref="controlledForm"'));}assert.throws(()=>generateDesignerCode(nodes,{...formDefaults,formModel:'constructor;bad'}));
});
test('R07-12 真实设计器新增、复制、预览、代码导出及取消清空',async()=>{
  const f=fixture(),m=mountMemory(await compileClient('views/tool/build/index.vue'),f.s);try{m.mount();await settle();await click(m.container,f.s.t('designer.input'));assert.ok(all(m.container).some(node=>String(node.props.modelValue??node.props['model-value']??'').startsWith('field')));await click(m.container,f.s.t('admin.copy'));await click(m.container,f.s.t('admin.download'));await click(m.container,f.s.t('app.confirm'));assert.ok(f.saved.some(name=>name.endsWith('.vue')));await click(m.container,f.s.t('app.preview'));assert.ok(all(m.container).some(node=>node.props.title===f.s.t('admin.formPreview')));f.s.confirm=async()=>false;await click(m.container,f.s.t('admin.clean'));assert.ok(all(m.container).some(node=>String(node.props.modelValue??node.props['model-value']??'').startsWith('field')));await click(m.container,'JSON');assert.ok(f.saved.includes('form.json'));}finally{m.unmount();}
});
test('R07-13 富文本真实SFC净化粘贴、上传拒绝和卸载解绑',async()=>{
  const f=fixture(),model=ref('<img src=x onerror=alert(1)><p>safe</p>');
  const restore=controlledGlobals(),component=await compileClient('components/RichEditor.vue'),view=mountMemory(defineComponent({setup:()=>()=>h(component,{modelValue:model.value,'onUpdate:modelValue':(value:string)=>{model.value=value;}})}),f.s);
  type Editor={root:{innerHTML:string};listeners:Map<string,()=>void>;paste:((event:unknown)=>void)|null};try{view.mount();await settle();const editor=(globalThis as unknown as {__r07Quill:Editor[]}).__r07Quill.at(-1)!;assert.equal(editor.root.innerHTML.includes('<img'),false);let prevented=false;editor.paste?.({clipboardData:{getData:()=>'<script>bad()</script><p onclick="bad()">kept</p>'},preventDefault(){prevented=true;},stopImmediatePropagation(){}});editor.listeners.get('text-change')?.();await settle();assert.equal(prevented,true);assert.equal(model.value.includes('<script'),false);assert.equal(model.value.includes('<p onclick'),false);const input=all(view.container).find(node=>node.type==='input');assert.ok(input);await (input.props.onChange as (event:unknown)=>Promise<void>)({target:{files:[new File(['x'],'unsafe.svg',{type:'image/svg+xml'})]}});assert.equal(f.calls.some(call=>call.url==='/common/upload'),false);view.unmount();assert.equal(editor.listeners.size,0);assert.equal(editor.paste,null);}finally{restore();}
});
const pages=[
  ['system/config/index.vue','GET /system/config/list','admin.config'],['system/dept/index.vue','GET /system/dept/list','admin.dept'],['system/dict/index.vue','GET /system/dict/type/list','admin.dict'],['system/menu/index.vue','GET /system/menu/list','admin.menu'],['system/notice/index.vue','GET /system/notice/list','admin.notice'],['system/post/index.vue','GET /system/post/list','admin.post'],['system/app/lang.vue','GET /app/language/list','admin.language'],
  ['monitor/logininfor/index.vue','GET /monitor/logininfor/list','admin.logininfor'],['monitor/operlog/index.vue','GET /monitor/operlog/list','admin.operlog'],['monitor/online/index.vue','GET /monitor/online/list','admin.online'],['monitor/job/index.vue','GET /monitor/job/list','admin.job'],['tool/gen/index.vue','GET /tool/gen/list','admin.generator'],
] as const;
for(const [page,url,title] of pages)test('R07-14 生产页面真实列表、字段、字典和中英切换 '+page,async()=>{
  const f=fixture(),row={configId:7,configName:'fixture-data',deptId:7,deptName:'fixture-data',dictId:7,dictName:'fixture-data',menuId:7,menuName:'fixture-data',noticeId:7,noticeTitle:'fixture-data',postId:7,postName:'fixture-data',id:7,langName:'fixture-data',infoId:7,userName:'fixture-data',operId:7,title:'fixture-data',tokenId:'fixture-data',jobId:7,jobName:'fixture-data',tableId:7,tableName:'fixture-data',status:'0'};f.handlers.set(url,()=>reply([row]));
  for(const name of ['sys_normal_disable','sys_yes_no','sys_notice_type','sys_job_group','sys_job_status','sys_common_status','sys_oper_type'])f.handlers.set('GET /system/dict/data/type/'+name,()=>reply([{dictLabel:'原始字典',dictValue:'0'}]));f.handlers.set('GET /system/dict/type/optionselect',()=>reply([]));f.handlers.set('GET /iot/product/shortList',()=>reply([]));f.handlers.set('GET /system/dict/data/type/international_configuration_template',()=>reply([]));
  const m=mountMemory(await compileClient('views/'+page),f.s);try{m.mount();await settle();assert.ok(f.calls.some(call=>call.url===url.slice(url.indexOf(' ')+1)),url);assert.ok(m.text().includes('fixture-data'));assert.ok(m.text().includes(f.s.t(title)));await f.s.setLanguage('en-US');await settle();assert.ok(m.text().includes(f.s.t(title)));assert.equal(f.errors.filter(error=>error.startsWith('UNDECLARED_REQUEST')).length,0,f.errors.join(','));}finally{m.unmount();}
});
async function routeTo(f:ReturnType<typeof fixture>,path:string,url:string){f.router.addRoute({path,component:defineComponent({render:()=>null})});await f.router.push(url);}
test('R07-15 真实用户授权页保留初始角色、分页后选取并按原查询参数保存',async()=>{
  const f=fixture(['system:user:*']);await routeTo(f,'/system/user-auth/role/:userId','/system/user-auth/role/7');
  f.handlers.set('GET /system/user/authRole/7',()=>({body:{code:200,user:{userId:7,userName:'Original'},roles:Array.from({length:11},(_,index)=>({roleId:index+2,roleName:'Role-'+index,flag:index===0}))}}));f.handlers.set('PUT /system/user/authRole',()=>reply());const m=mountMemory(await compileClient('views/system/user/authRole.vue'),f.s);
  try{m.mount();await settle();const choices=all(m.container).filter(node=>typeof node.props['onUpdate:modelValue']==='function'&&(node.props['model-value']===true||node.props['model-value']===false));assert.equal(choices.length,10);assert.equal(choices[0]?.props['model-value'],true);(choices[1]!.props['onUpdate:modelValue'] as (value:boolean)=>void)(true);await settle();await click(m.container,f.s.t('app.save'));const request=f.calls.find(call=>call.method==='put');assert.deepEqual(request?.params,{userId:7,roleIds:'2,3'});}finally{m.unmount();}
});
test('R07-16 真实角色数据范围自定义部门按原载荷保存',async()=>{
  const f=fixture();f.handlers.set('GET /system/role/list',()=>reply([{roleId:3,roleName:'Custom',roleKey:'custom',roleSort:1,status:'0'}]));f.handlers.set('GET /system/dict/data/type/sys_normal_disable',()=>reply([]));f.handlers.set('GET /system/role/3',()=>reply({roleId:3,roleName:'Custom',roleKey:'custom',roleSort:1,status:'0',dataScope:'2',deptCheckStrictly:true}));f.handlers.set('GET /system/role/deptTree/3',()=>({body:{code:200,depts:[{id:4,label:'Original department'}],checkedKeys:[4]}}));f.handlers.set('PUT /system/role/dataScope',()=>reply());
  const m=mountMemory(await compileClient('views/system/role/index.vue'),f.s);try{m.mount();await settle();await click(m.container,f.s.t('admin.dataScope'));assert.ok(m.text().includes('Original department'));await click(m.container,f.s.t('app.save'));assert.deepEqual(JSON.parse(String(f.calls.find(call=>call.url==='/system/role/dataScope')?.data)).deptIds,[4]);}finally{m.unmount();}
});
test('R07-17 真实角色授权页取消、候选选择与批量授予',async()=>{
  const f=fixture();await routeTo(f,'/system/role-auth/user/:roleId','/system/role-auth/user/3');f.s.confirm=async()=>true;
  f.handlers.set('GET /system/role/authUser/allocatedList',()=>reply([{userId:7,userName:'assigned'}]));f.handlers.set('GET /system/role/authUser/unallocatedList',()=>reply([{userId:8,userName:'candidate'}]));f.handlers.set('PUT /system/role/authUser/cancel',()=>reply());f.handlers.set('PUT /system/role/authUser/selectAll',()=>reply());const m=mountMemory(await compileClient('views/system/role/authUser.vue'),f.s);
  try{m.mount();await settle();await click(m.container,f.s.t('admin.cancelAuthorization'));assert.deepEqual(JSON.parse(String(f.calls.find(call=>call.url==='/system/role/authUser/cancel')?.data)),{roleId:'3',userId:7});await click(m.container,f.s.t('admin.add'));assert.ok(m.text().includes('candidate'));const selections=all(m.container).filter(node=>typeof node.props.onSelectionChange==='function');assert.ok(selections.length);(selections.at(-1)!.props.onSelectionChange as (rows:Entity[])=>void)([{userId:8}]);await settle();await click(m.container,f.s.t('app.save'));assert.deepEqual(f.calls.find(call=>call.url==='/system/role/authUser/selectAll')?.params,{roleId:'3',userIds:'8'});}finally{m.unmount();}
});
test('R07-18 原字典隐藏页先加载类型再查询，新增沿用类型',async()=>{
  const f=fixture();await routeTo(f,'/system/dict-data/index/:dictId','/system/dict-data/index/7');f.handlers.set('GET /system/dict/type/7',()=>reply({dictType:'original_type'}));f.handlers.set('GET /system/dict/type/optionselect',()=>reply([{dictType:'original_type',dictName:'Original'}]));f.handlers.set('GET /system/dict/data/list',()=>reply([{dictCode:8,dictLabel:'Original label',dictValue:'value'}]));f.handlers.set('GET /system/dict/data/type/sys_normal_disable',()=>reply([]));const m=mountMemory(await compileClient('views/system/dict/data.vue'),f.s);try{m.mount();await settle();assert.equal(f.calls.find(call=>call.url==='/system/dict/data/list')?.params.dictType,'original_type');await click(m.container,f.s.t('admin.add'));assert.ok(all(m.container).some(node=>node.props['model-value']==='original_type'));}finally{m.unmount();}
});
test('R07-19 原任务日志深链携带任务名分组，详情展示异常原文',async()=>{
  const f=fixture();await routeTo(f,'/monitor/job-log/index/:jobId','/monitor/job-log/index/7');f.handlers.set('GET /monitor/job/7',()=>reply({jobName:'Original job',jobGroup:'DEFAULT'}));f.handlers.set('GET /monitor/jobLog/list',()=>reply([{jobLogId:8,jobName:'Original job',exceptionInfo:'controlled exception'}]));for(const name of ['sys_job_group','sys_common_status'])f.handlers.set('GET /system/dict/data/type/'+name,()=>reply([]));const m=mountMemory(await compileClient('views/monitor/job/log.vue'),f.s);try{m.mount();await settle();assert.equal(f.calls.find(call=>call.url==='/monitor/jobLog/list')?.params.jobName,'Original job');await click(m.container,f.s.t('admin.detail'));assert.ok(m.text().includes('controlled exception'));}finally{m.unmount();}
});
test('R07-20 真实生成配置保存保留树、子表外键及原列参数',async()=>{
  const f=fixture();await routeTo(f,'/tool/gen-edit/index/:tableId','/tool/gen-edit/index/7');const columns=[{columnId:1,columnName:'record_id',javaField:'recordId',javaType:'Long',htmlType:'input',isInsert:'1',isEdit:'1'}],metadata={tableId:7,tableName:'original',tableComment:'原表描述',className:'Record',functionAuthor:'Original author',tplCategory:'sub',packageName:'com.example',moduleName:'demo',businessName:'record',functionName:'原功能',genType:'0',subTableName:'detail',subTableFkName:'record_id',options:'{}'};
  f.handlers.set('GET /tool/gen/7',()=>reply({info:metadata,rows:columns,tables:[{tableName:'detail',columns}]}));f.handlers.set('GET /system/dict/type/optionselect',()=>reply([]));f.handlers.set('GET /system/menu/list',()=>reply([]));f.handlers.set('PUT /tool/gen',()=>reply());const m=mountMemory(await compileClient('views/tool/gen/editTable.vue'),f.s);try{m.mount();await settle();await click(m.container,f.s.t('app.save'));const request=f.calls.find(call=>call.method==='put');assert.ok(request);const saved=JSON.parse(String(request.data));assert.equal(saved.subTableFkName,'record_id');assert.equal(saved.columns[0].sort,1);assert.equal(saved.functionName,'原功能');assert.equal(saved.tplWebType,'element-plus');}finally{m.unmount();}
});
test('R07-21 真实导入表弹窗受控数据源、选择、取消与失败保持',async()=>{
  const f=fixture();f.handlers.set('GET /tool/gen/getDataNames',()=>reply(['Fastbee_controlled']));f.handlers.set('GET /tool/gen/db/list',()=>reply([{tableName:'original_table',tableComment:'Original'}]));f.handlers.set('POST /tool/gen/importTable',()=>({body:{code:500,msg:'controlled table refusal'}}));const m=mountMemory(await compileClient('views/tool/gen/importTable.vue'),f.s);try{const view=m.mount() as unknown as {show():Promise<void>};await view.show();await settle();const selection=all(m.container).find(node=>typeof node.props.onSelectionChange==='function');assert.ok(selection);(selection.props.onSelectionChange as (rows:Entity[])=>void)([{tableName:'original_table'}]);await settle();f.s.confirm=async()=>false;await click(m.container,f.s.t('admin.import'));assert.equal(f.calls.some(call=>call.method==='post'),false);f.s.confirm=async()=>true;await click(m.container,f.s.t('admin.import'));assert.ok(f.errors.includes('controlled table refusal'));assert.equal(f.calls.find(call=>call.method==='post')?.params.dataName,'Fastbee_controlled');assert.ok(m.text().includes('Original'));}finally{m.unmount();}
});
for(const [page,path,permission] of [['monitor/druid/index.vue','/druid/login.html','monitor:druid:list'],['tool/swagger/index.vue','/swagger-ui/index.html','tool:swagger:list']] as const)test('R07-22 嵌入页权限拒绝与原路径不携带令牌 '+page,async()=>{
  const component=await compileClient('views/'+page);for(const permissions of [[],[permission]]){const f=fixture(permissions),m=mountMemory(component,f.s);try{m.mount();await settle();const iframe=all(m.container).find(node=>node.type==='iframe');assert.equal(!!iframe,permissions.length>0);if(iframe){assert.equal(iframe.props.src,'/prod-api'+path);assert.equal(String(iframe.props.src).includes('token'),false);}assert.equal(f.calls.length,0);}finally{m.unmount();}}
});
test('R07-23 旧时间区间按Element Plus禁用函数保留秒级范围',()=>{
  const limits=designerTimeLimits('08:15:30-09:30:40,18:00:00-18:00:05');assert.ok(limits.disabledHours().includes(7));assert.equal(limits.disabledHours().includes(8),false);assert.ok(limits.disabledMinutes(8).includes(14));assert.equal(limits.disabledMinutes(8).includes(15),false);assert.ok(limits.disabledSeconds(8,15).includes(29));assert.equal(limits.disabledSeconds(8,15).includes(30),false);assert.ok(limits.disabledSeconds(18,0).includes(6));
});
test('R07-27 设计器手动上传实际调用控件，外部地址和服务失败拒绝',async()=>{
  const f=fixture(),node=makeDesignerNode(controlCatalog.find(control=>control.tagIcon==='upload')!,f.s.t);node['auto-upload']=false;node.buttonText='Choose fixture';let started=0,upload:(value:unknown)=>Promise<unknown>=async()=>undefined;
  const m=mountMemory(await compileClient('components/DesignerControl.vue'),f.s,{node,modelValue:''});m.app.component('ElUpload',defineComponent({props:['httpRequest'],setup(props,{slots,expose}){upload=props.httpRequest as typeof upload;expose({submit(){started++;}});return()=>h('div',slots.default?.());}}));
  try{m.mount();await settle();await click(m.container,f.s.t('admin.upload'));assert.equal(started,1);node.action='https://outside.invalid/upload';await assert.rejects(upload({file:new File(['x'],'fixture.txt')}));assert.equal(f.calls.length,0);node.action='/common/upload';f.handlers.set('POST /common/upload',()=>({body:{code:500,msg:'controlled upload refusal'}}));await assert.rejects(upload({file:new File(['x'],'fixture.txt')}));assert.equal(f.calls.length,1);assert.ok(f.errors.includes('controlled upload refusal'));}finally{m.unmount();}
});
test('R07-28 文件上传保留原默认类型、数组值与成功内容，拒绝非法扩展名',async()=>{
  const f=fixture(),model=ref<unknown>([{url:'/profile/original.pdf'}]),component=await compileClient('components/ResourceUpload.vue'),m=mountMemory(defineComponent({setup:()=>()=>h(component,{modelValue:model.value,'onUpdate:modelValue':(value:string)=>{model.value=value;}})}),f.s);f.handlers.set('POST /common/upload',()=>({body:{code:200,fileName:'/profile/fixture.txt'}}));
  try{m.mount();await settle();const input=all(m.container).find(node=>node.type==='input'&&node.props.type==='file');assert.ok(input);const change=input.props.onChange as (event:unknown)=>Promise<void>;await change({target:{files:[new File(['x'],'unsafe.exe')],value:'fixture'}});await settle();assert.equal(f.calls.length,0);assert.ok(m.text().includes(f.s.t('admin.invalidFileType')));await change({target:{files:[new File(['x'],'fixture.txt')],value:'fixture'}});await settle();assert.equal(model.value,'/profile/original.pdf,/profile/fixture.txt');assert.ok(String(input.props.accept).includes('.pdf'));}finally{m.unmount();}
});
test('R07-24 权限树真实半选只在提交合并，回写不扩散',async()=>{
  const f=fixture(),model=ref<Array<number|string>>([]),tree=ref<{getSubmitKeys():Array<number|string>}>(),component=await compileClient('components/PermissionTree.vue'),m=mountMemory(defineComponent({setup:()=>()=>h(component,{ref:tree,modelValue:model.value,nodes:[{id:3,label:'parent',children:[{id:6,label:'A'},{id:7,label:'B'}]}],linked:true,'onUpdate:modelValue':(value:Array<number|string>)=>{model.value=value;}})}),f.s);
  try{m.mount();await settle();m.trees.current().check(6,true);await settle();assert.equal(m.trees.current().store.checkStrictly,false);assert.deepEqual(model.value,[6]);assert.equal(m.trees.current().store.getNode(7).checked,false);assert.deepEqual(new Set(tree.value?.getSubmitKeys()),new Set([6,3]));}finally{m.unmount();}
});

for(const [page,url,response,key,value] of [
  ['monitor/cache/index.vue','/monitor/cache',{info:{redis_version:'7.4-fixture',used_memory_human:'12M'},dbSize:37,commandStats:[{name:'get',value:8}]},'fields.dbSize','37'],
  ['monitor/server/index.vue','/monitor/server',{cpu:{cpuNum:17,used:10,sys:3,free:87},mem:{total:23.5,used:5,free:18.5},jvm:{total:120,used:40,free:80},sys:{computerName:'Original server'},sysFiles:[{dirName:'Fixture drive',total:'100'}]},'fields.cpu.cpuNum','17'],
] as const)test('R07-25 监控实际响应资源字段和无权限不请求 '+page,async()=>{
  const component=await compileClient('views/'+page),restore=controlledGlobals();try{for(const permissions of [[],['*:*:*']]){const f=fixture(permissions);f.handlers.set('GET '+url,()=>reply(response));const m=mountMemory(component,f.s);try{m.mount();await settle();assert.equal(f.calls.length,permissions.length?1:0);if(permissions.length){assert.ok(m.text().includes(f.s.t(key)));assert.ok(m.text().includes(value));}else assert.ok(m.text().includes(f.s.t('app.forbidden'))||m.text().includes(f.s.t('request.forbidden')));}finally{m.unmount();}}}finally{restore();}
});
test('R07-26 原图标和树节点对话框真实选择、编号类型与重复拒绝',async()=>{
  const f=fixture(),selected=ref(''),open=ref(true),icon=await compileClient('views/tool/build/IconsDialog.vue'),m=mountMemory(defineComponent({setup:()=>()=>h(icon,{modelValue:open.value,'onUpdate:modelValue':(value:boolean)=>{open.value=value;},onSelect:(value:string)=>{selected.value=value;}})}),f.s);
  try{m.mount();await settle();await click(m.container,'AddLocation');assert.equal(selected.value,'AddLocation');assert.equal(open.value,false);}finally{m.unmount();}
  let result:Entity|undefined;const tree=mountMemory(await compileClient('views/tool/build/TreeNodeDialog.vue'),f.s,{modelValue:true,onConfirm:(value:Entity)=>{result=value;}});try{tree.mount();await settle();await click(tree.container,f.s.t('app.confirm'));assert.equal(result,undefined);const inputs=all(tree.container).filter(node=>typeof node.props['onUpdate:modelValue']==='function'&&[f.s.t('fields.label'),f.s.t('fields.value')].includes(String(node.props.placeholder)));assert.ok(inputs.length>=2);(inputs[0]!.props['onUpdate:modelValue'] as (value:string)=>void)('Original label');(inputs[1]!.props['onUpdate:modelValue'] as (value:string)=>void)('Original value');await settle();await click(tree.container,f.s.t('app.confirm'));assert.equal((result as Entity|undefined)?.label,'Original label');assert.equal((result as Entity|undefined)?.value,'Original value');}finally{tree.unmount();}
});

test('编辑分区保留扩展字段，并随菜单类型隐藏路由设置', () => {
  const model = createAdminList(fixture().s, {
    title:'admin.menu', pk:'menuId', permission:'system:menu', columns:[], filters:[],
    list:async () => ({code:200,rows:[]}),
    fields:[
      {key:'extension',label:'Extension',rawLabel:true},
      {key:'path',label:'fields.path',hidden:form=>form.menuType==='F'},
      {key:'menuName',label:'fields.menuName'},
      {key:'perms',label:'fields.perms'},
    ],
  });
  const keys = (menuType:string) => editorGroups(model.definition,{menuType})
    .map(group=>group.fields.map(field=>field.key));
  assert.deepEqual(keys('C'), [['menuName','extension'],['path'],['perms']]);
  assert.deepEqual(keys('F'), [['menuName','extension'],['perms']]);
  assert.deepEqual(model.definition.fields?.map(f=>f.key), ['extension','path','menuName','perms']);
});

test('编辑抽屉只定位可见的无效字段，保存失败后保留原记录与表单输入', async () => {
  let calls = 0;
  const model = createAdminList(fixture().s, {
    title:'admin.user', pk:'userId', permission:'system:user', columns:[], filters:[],
    list:async () => ({code:200,rows:[]}),
    fields:[
      {key:'password',label:'fields.password',required:true,hidden:form=>!!form.userId},
      {key:'nickName',label:'fields.nickName',required:true},
    ],
    update:async () => { calls++; throw new Error('保存失败'); },
  });
  await model.edit({userId:2});
  await model.save();
  assert.equal(model.state.invalidKey, 'nickName');
  assert.equal(calls, 0);
  model.state.form.nickName = '设备维护';
  await model.save();
  assert.equal(calls, 1);
  assert.equal(model.state.invalidKey, '');
  assert.equal(model.state.formError, '保存失败');
  assert.equal(model.state.open, true);
  assert.deepEqual(model.state.form, {userId:2,nickName:'设备维护'});
  await model.edit();
  assert.equal(model.state.formError, '');
  await model.save();
  assert.equal(model.state.invalidKey, 'password');
});
