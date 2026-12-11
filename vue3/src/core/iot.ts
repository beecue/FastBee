import { reactive,onMounted,onActivated,onDeactivated,onBeforeUnmount,watch } from 'vue';
import type {HttpClient} from '../utils/request';
import type { Services } from './services';
import { hasAnyPermission,StaleSessionError } from '../utils/security';
import { errorText } from '../types';
import { entity,entities,text,type Entity } from '../types/admin';
export const copy=<T>(value:T):T=>JSON.parse(JSON.stringify(value)) as T;
export function objectValue(value:unknown):Entity{return typeof value==='string'?entity(JSON.parse(value)):copy(entity(value));}
export function arrayValue(value:unknown):Entity[]{return typeof value==='string'?entities(JSON.parse(value)):copy(entities(value));}
export function validId(value:unknown):boolean{return (typeof value==='number'&&Number.isSafeInteger(value)&&value>0)||(typeof value==='string'&&value.trim()!==''&&value!=='0');}
/** 页生命周期与会话共同隔离异步结果，确认后再次验证权限和归属。 */
export function useIotPage(s:Services,permission:string|string[]){
 const state=reactive({active:false,loading:0,error:'',saving:false}),versions=new Map<string,number>();let generation=0;const starters=new Set<()=>void>();
 const allowed=(p:string|string[]=permission)=>{const permissions=typeof p==='string'?(p?[p]:[]):p;return !!s.user.token&&!s.user.needChangePwd&&(!permissions.length||hasAnyPermission(s.user.permissions,permissions));};
 function current(epoch:number,version:number){return state.active&&epoch===s.user.epoch&&version===generation&&allowed();}
 function start(){if(state.active||!allowed())return;state.active=true;for(const fn of starters)fn();}
 function stop(){state.active=false;generation++;versions.clear();state.loading=0;state.saving=false;}
 async function read<T>(key:string,operation:()=>Promise<T>,p=permission):Promise<T|undefined>{
  if(!state.active||!allowed(p))return;const epoch=s.user.epoch,gen=generation,ticket=(versions.get(key)??0)+1;versions.set(key,ticket);state.loading++;state.error='';
  try{const value=await operation();if(current(epoch,gen)&&allowed(p)&&versions.get(key)===ticket)return value;}
  catch(error){if(current(epoch,gen)&&versions.get(key)===ticket)state.error=errorText(error);}
  finally{if(current(epoch,gen))state.loading=Math.max(0,state.loading-1);}
 }
 async function write(p:string,operation:()=>Promise<unknown>,confirm:boolean|string=false,scope:()=>boolean=()=>true){
  if(state.saving)return false;state.error='';const epoch=s.user.epoch,gen=generation;state.saving=true;
  try{if(!current(epoch,gen)||!allowed(p)||!scope())throw Error(s.t('request.forbidden'));if(confirm&&!await s.confirm(typeof confirm==='string'?confirm:s.t('admin.confirmAction')))return false;if(!current(epoch,gen)||!allowed(p)||!scope())throw new StaleSessionError();await operation();if(!current(epoch,gen)||!allowed(p)||!scope())return false;s.ui.success(s.t('admin.saved'));return true;}
  catch(error){if(current(epoch,gen)){state.error=errorText(error);s.ui.error(state.error);}return false;}finally{if(current(epoch,gen))state.saving=false;}
 }
 onMounted(start);onActivated(start);onDeactivated(stop);onBeforeUnmount(stop);
 watch(()=>[s.user.epoch,s.user.token,s.user.needChangePwd,s.user.permissions.join('|')],()=>{stop();start();});
 return {state,allowed,read,write,start,stop,onStart(fn:()=>void){starters.add(fn);},invalidate(){generation++;versions.clear();state.loading=0;state.saving=false;},requireId(value:unknown){if(!validId(value))throw Error(s.t('iot.invalidContext'));return text(value);}};
}
export type IotPage=ReturnType<typeof useIotPage>;

/** 自定义编辑页由生命周期决定是否呈现请求错误，仍复用原认证、语言与401/改密门禁。 */
export function quietHttp(http:HttpClient):HttpClient{return {...http,request:config=>http.request({...config,silent:true})};}
