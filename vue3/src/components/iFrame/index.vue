<script setup lang="ts">
import {computed,ref,watch} from 'vue';
import {safeExternal,safeRedirect} from '../../utils/security';
import {useServices} from '../../core/services';
const props=withDefaults(defineProps<{src:string;title?:string;height?:string;referrerpolicy?:'same-origin'|'strict-origin-when-cross-origin'}>(),{height:'calc(100vh - 190px)',referrerpolicy:'strict-origin-when-cross-origin'}),emit=defineEmits<{load:[];error:[]}>(),s=useServices(),frame=ref<HTMLIFrameElement>(),loading=ref(true),failed=ref(false),revision=ref(0);
const target=computed(()=>safeExternal(props.src)??(props.src.startsWith('/')&&safeRedirect(props.src,'')===props.src?props.src:undefined));
watch(target,()=>{loading.value=true;failed.value=false;},{flush:'sync'});
function loaded(event:Event){if(event.currentTarget!==frame.value)return;loading.value=false;failed.value=false;emit('load');}
function failure(event:Event){if(event.currentTarget!==frame.value)return;loading.value=false;failed.value=true;emit('error');}
function reload(){revision.value++;loading.value=true;failed.value=false;}
defineExpose({reload});
</script>
<template><div class="frame-container" :style="{height}" :aria-busy="!!target&&loading"><el-result v-if="!target" icon="warning" :title="s.t('request.failed')"/><template v-else><el-alert v-if="failed" :title="s.t('request.failed')" type="error" :closable="false"><el-button @click="reload">{{s.t('app.retry')}}</el-button></el-alert><iframe ref="frame" :key="target+':'+revision" v-loading="loading" :src="target" :title="title??s.t('error.external')" :referrerpolicy="referrerpolicy" @load="loaded" @error="failure"/></template></div></template>
<style scoped>.frame-container{min-height:320px;display:flex;flex-direction:column}.frame-container iframe{width:100%;flex:1;min-height:0;border:0}</style>
