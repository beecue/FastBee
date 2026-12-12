<script setup lang="ts">
import { computed, defineComponent, watch, type Component, type PropType, type VNode } from 'vue';
import { useRoute } from 'vue-router';
import { useServices } from '../core/services';
import { pageCacheName } from '../router/cache';
defineProps<{ view?: VNode | null }>();
const s = useServices(), route = useRoute();
/** 刷新时让旧名退出 include，KeepAlive 只销毁该标签的旧实例。 */
const name = computed(() => pageCacheName(route.path, s.tags.visited.find(tag => tag.path === route.path)?.revision));
const wrappers = new Map<string, Component>();
/** KeepAlive匹配包装组件名；同一个业务组件在不同菜单下保持独立状态。 */
function wrapper(id: string): Component {
  let result = wrappers.get(id);
  if (!result) {
    result = defineComponent({ name:id, props:{ view:Object as PropType<VNode | null> }, setup:props => () => props.view ?? null });
    wrappers.set(id,result);
  }
  return result;
}
watch(() => [s.user.epoch,s.tags.revision],() => wrappers.clear(),{ flush:'sync' });
watch(() => [s.tags.cached,name.value],() => {
  const retained = new Set([...s.tags.cached,name.value]);
  for (const id of wrappers.keys()) if (!retained.has(id)) wrappers.delete(id);
});
</script>
<template><KeepAlive :key="s.user.epoch + ':' + s.tags.revision" :include="s.tags.cached"><component :is="wrapper(name)" :key="name" :view="view" /></KeepAlive></template>
