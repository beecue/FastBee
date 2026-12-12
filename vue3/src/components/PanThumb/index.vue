<script setup lang="ts">
withDefaults(defineProps<{image:string;width?:string;height?:string;zIndex?:number}>(),{width:'150px',height:'150px',zIndex:1});
</script>
<template><div class="pan-item" :style="{width,height,zIndex}" tabindex="0"><div class="pan-info"><slot/></div><img class="pan-thumb" :src="image" alt=""/></div></template>
<style scoped>.pan-item{position:relative;display:inline-block;border-radius:50%;outline-offset:4px}.pan-info{position:absolute;inset:0;border-radius:inherit;overflow:hidden;background:var(--el-fill-color-light);display:grid;place-items:center}.pan-thumb{position:absolute;inset:0;width:100%;height:100%;object-fit:cover;border-radius:inherit;transform-origin:95% 40%;transition:transform .3s ease-in-out}.pan-item:hover .pan-thumb,.pan-item:focus-within .pan-thumb{transform:rotate(-110deg)}@media(prefers-reduced-motion:reduce){.pan-thumb{transition:none}}</style>
