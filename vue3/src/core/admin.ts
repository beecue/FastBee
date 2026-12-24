import { reactive } from 'vue';
import type { Services } from './services';
import { hasAnyPermission } from '../utils/security';
import { errorText } from '../types';
import type { Id } from '../types';
import { entity, entities, identifier, text, type AdminReply, type Column, type Dictionary, type Entity, type Field, type Query } from '../types/admin';
export interface ListDefinition {
  title: string; literalTitle?: boolean; extraDicts?: string[]; pk: string; permission: string; list: (query: Query) => Promise<AdminReply>; columns: Column[]; filters: Field[]; fields?: Field[]; defaults?: Entity;
  fetch?: (id?: Id) => Promise<AdminReply>; add?: (data: Entity) => Promise<AdminReply>; update?: (data: Entity) => Promise<AdminReply>; remove?: (id: string) => Promise<AdminReply>;
  selection?: boolean; formReadonly?: boolean; editPermission?: string; canModify?: (row:Entity)=>boolean; protectAdmin?: boolean; localPage?: boolean; dates?: boolean; exportUrl?: string; listPermission?: string; treeParent?: string; paged?: boolean; query?: Entity; validateQuery?: (query:Query)=>void; fetchOnAdd?: boolean; prepareForm?: (form:Entity,editing:boolean)=>Promise<void>; initialize?: (reply: AdminReply, form: Entity) => void;
}
/** 同一请求工厂承接列表、表单和下载；保留每个页面自己的原字段、动作与权限。 */
export function createAdminList(s: Services, definition: ListDefinition) {
  const state = reactive({ rows:[] as Entity[], total:0, loading:false, error:'', formError:'', invalidKey:'', selected:[] as Id[], open:false, saving:false, editing:false, form:{} as Entity, query:{ pageNum:1,pageSize:10,...definition.query } as Query, dates:[] as string[], dictionaries:{} as Dictionary, expanded:true });
  let active=true, generation=0,editVersion=0;
  const permitted=(action:string) => hasAnyPermission(s.user.permissions,[action.includes(':')?action:definition.permission+':'+action]);
  function requirePermission(action:string) { if(!permitted(action)) throw Error(s.t('request.forbidden')); }
  function params():Query { const query={...state.query,params:{...entity(state.query.params),beginTime:state.dates[0],endTime:state.dates[1]}};definition.validateQuery?.(query);return query; }
  async function load() {
    const version=++generation,epoch=s.user.epoch; state.loading=true;state.error='';
    try { requirePermission(definition.listPermission??definition.permission+':list');const result=await definition.list(params());if(!active||version!==generation||epoch!==s.user.epoch)return;state.rows=entities(result.rows??result.data);state.total=result.total??state.rows.length;state.selected=[]; }
    catch(error){if(active&&version===generation&&epoch===s.user.epoch){state.error=errorText(error);state.rows=[];state.total=0;}}
    finally{if(active&&version===generation)state.loading=false;}
  }
  async function dictionaries() {const epoch=s.user.epoch;const names=new Set([...(definition.extraDicts??[]),...[...definition.filters,...definition.fields??[],...definition.columns].map(field=>field.dict).filter((value):value is string=>!!value)]);await Promise.all([...names].map(async name=>{try{const values=await s.dictionary(name);if(active&&epoch===s.user.epoch)state.dictionaries[name]=values;}catch{/* 控件保留原值，并由请求层呈现失败。 */}}));}
  async function edit(row?:Entity,seed:Entity={}) {
    const ticket=++editVersion,epoch=s.user.epoch;state.saving=false;state.formError='';state.invalidKey='';state.editing=!!row;state.form={...definition.defaults};
    try {requirePermission(row?(definition.editPermission??'edit'):'add');if(row&&!canModify(row))throw Error(s.t('request.forbidden')); const result=definition.fetch&&(row||definition.fetchOnAdd)?await definition.fetch(row?identifier(row[definition.pk]):undefined):{code:200,data:row??{}};if(!active||epoch!==s.user.epoch||ticket!==editVersion)return;state.form={...definition.defaults,...entity(result.data),...seed};definition.initialize?.(result,state.form);await definition.prepareForm?.(state.form,state.editing);if(!active||epoch!==s.user.epoch||ticket!==editVersion)return;state.open=true;}
    catch(error){if(!active||epoch!==s.user.epoch||ticket!==editVersion)return;state.formError=errorText(error);s.ui.error(state.formError);}
  }
  function validate():boolean {state.invalidKey='';for(const field of definition.fields??[]){if(field.hidden?.(state.form))continue;const value=state.form[field.key];if((field.required&&(value===null||value===undefined||text(value).trim()===''))||(field.min!==undefined&&text(value).length<field.min)||(field.max!==undefined&&text(value).length>field.max)||(field.validate&&!field.validate(value,state.form))){state.invalidKey=field.key;state.formError=s.t('admin.invalidField',{field:field.rawLabel?field.label:s.t(field.label)});return false;}}return true;}
  async function save() {
    if(state.saving||definition.formReadonly||!validate())return;state.saving=true;state.formError='';const epoch=s.user.epoch,ticket=editVersion;
    try{requirePermission(state.editing?'edit':'add');if(state.editing&&!canModify(state.form))throw Error(s.t('request.forbidden'));const write=state.editing?definition.update:definition.add;if(!write)throw Error(s.t('request.forbidden'));await write({...state.form});if(epoch!==s.user.epoch||!active||ticket!==editVersion)return;state.open=false;s.ui.success(s.t('admin.saved'));await load();}
    catch(error){if(active&&epoch===s.user.epoch&&ticket===editVersion)state.formError=errorText(error);}finally{if(active&&ticket===editVersion)state.saving=false;}
  }
  async function remove(row?:Entity){const selected=row?[identifier(row[definition.pk])]:[...state.selected];if(!selected.length||!definition.remove)return;if(selected.some(id=>{const row=state.rows.find(value=>text(value[definition.pk])===text(id));return !row||!canModify(row);})){s.ui.error(s.t('request.forbidden'));return;}await act('remove',()=>{if(selected.some(id=>{const row=state.rows.find(row=>text(row[definition.pk])===text(id));return !row||!canModify(row);}))throw Error(s.t('request.forbidden'));return definition.remove!(selected.join(','));},true);}
  async function act(permission:string,operation:()=>Promise<unknown>,confirm=false,reload=true):Promise<boolean>{
    const epoch=s.user.epoch;try{requirePermission(permission);if(!active)return false;if(confirm&&!await s.confirm(s.t('admin.confirmAction')))return false;if(!active||epoch!==s.user.epoch)return false;requirePermission(permission);await operation();if(epoch!==s.user.epoch||!active)return false;s.ui.success(s.t('admin.saved'));if(reload)await load();return true;}catch(error){if(active&&epoch===s.user.epoch)s.ui.error(errorText(error));return false;}
  }
  async function exportData(){if(definition.exportUrl)await act('export',()=>s.http.download(definition.exportUrl!,params(),definition.pk+'-'+Date.now()+'.xlsx'),false,false);}
  function search(){state.query.pageNum=1;void load();}
  function reset(){state.query={pageNum:1,pageSize:10,...definition.query};state.dates=[];search();}
  function select(rows:Entity[]){state.selected=rows.map(row=>identifier(row[definition.pk]));}
  function sort(value:{prop?:string;order?:string|null}){state.query.orderByColumn=value.prop;state.query.isAsc=value.order==='ascending'?'asc':value.order==='descending'?'desc':undefined;search();}
  function canModify(row:Entity){return !definition.canModify||definition.canModify(row);}
  return {s,definition,state,permitted,canModify,suspend(){active=false;generation++;editVersion++;state.loading=false;state.saving=false;},resume(){active=true;},load,dictionaries,edit,save,remove,act,exportData,search,reset,select,sort,params,dispose(){active=false;generation++;editVersion++;}};
}
export type AdminList=ReturnType<typeof createAdminList>;
export function treeRows(rows:Entity[],pk='id',parent='parentId'):Entity[]{const roots:Entity[]=[],index=new Map<string,Entity>(rows.map(row=>[text(row[pk]),{...row,children:[] as Entity[]}]));for(const row of index.values()){const owner=index.get(text(row[parent]));if(owner&&owner!==row)(owner.children as Entity[]).push(row);else roots.push(row);}return roots;}
export function treeChoices(rows:Entity[],pk:string,label:string):Entity[]{return rows.map(row=>({...row,id:row[pk],label:text(row[label]),children:treeChoices(entities(row.children),pk,label)}));}
