import { onMounted,onActivated,onDeactivated,onBeforeUnmount } from 'vue';
import type { Services } from './services';
import { resource,loadResource } from './resources';
import { hasAnyPermission } from '../utils/security';
/** 隐藏页不接收迟到数据，激活后重新读取；不启动后台轮询或外部连接。 */
export function useLiveResource<T>(s:Services,permission:string,read:()=>Promise<T>){
  const value=resource<T>();let active=false,version=0;
  async function load(){const epoch=s.user.epoch,current=++version;await loadResource(value,read,hasAnyPermission(s.user.permissions,[permission]),()=>false,()=>active&&version===current&&epoch===s.user.epoch);}
  function start(){if(active)return;active=true;void load();}
  function stop(){active=false;version++;}
  onMounted(start);onActivated(start);onDeactivated(stop);onBeforeUnmount(stop);
  return {value,load};
}
