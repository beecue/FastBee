<script setup lang="ts">
import {computed} from 'vue';
import {useRoute} from 'vue-router';
import {useServices} from '../core/services';
import {safeExternal} from '../utils/security';
import {allowedRoute} from '../core/navigation';
import InnerLink from './InnerLink.vue';
const s=useServices(),route=useRoute();
const frames=computed(()=>{
 if(!s.user.token||!s.user.ready||s.user.needChangePwd)return [];
 const tags=[...s.tags.visited];
 if(route.meta.noTag&&safeExternal(route.meta.external??route.meta.link))tags.push({path:route.path,fullPath:route.fullPath,name:String(route.name??''),affix:false,cache:false});
 return tags.flatMap(tag=>{
  const resolved=s.router.resolve(tag.fullPath),src=safeExternal(resolved.meta.external??resolved.meta.link);
  if(!src||!allowedRoute(resolved,s.user.roles,s.user.permissions)||!tag.cache&&tag.path!==route.path)return [];
  return [{path:tag.path,revision:tag.revision??0,src,title:tag.titleKey?s.t(tag.titleKey):tag.title??s.t('error.external')}];
 });
});
const denied=computed(()=>!!safeExternal(route.meta.external??route.meta.link)&&!frames.value.some(frame=>frame.path===route.path));
</script>
<template><div class="iframe-host"><InnerLink v-for="frame in frames" v-show="frame.path===route.path" :key="s.user.epoch+':'+s.tags.revision+':'+frame.revision+':'+frame.path+':'+frame.src" :src="frame.src" :title="frame.title" :data-frame-path="frame.path"/><el-result v-if="denied" icon="warning" :title="s.t('request.forbidden')"/></div></template>
