<script setup lang="ts">
import {computed,type Component} from 'vue';
import * as elementIcons from '@element-plus/icons-vue';
import {legacyIcons} from '../core/icons';
const props=defineProps<{name?:string}>(),all:Record<string,Component>=elementIcons;
const aliases:Record<string,string>={home:'HomeFilled',user:'User',system:'Setting',setting:'Setting',monitor:'Monitor',message:'Message',document:'Document',folder:'Folder',link:'Link','s-home':'HomeFilled','s-tools':'Tools','s-custom':'UserFilled','s-data':'Histogram','s-operation':'Operation','s-fold':'Fold','s-unfold':'Expand','s-platform':'Monitor','s-help':'HelpFilled'};
const svg=computed(()=>Object.hasOwn(legacyIcons,props.name??'')?legacyIcons[props.name??'']:undefined);
const icon=computed(()=>{const name=props.name??'',plain=name.replace(/^el-icon-/,'');return all[name]??all[aliases[plain]??'']??all[plain.split('-').map(part=>part.charAt(0).toUpperCase()+part.slice(1)).join('')]??elementIcons.Menu;});
</script>
<template><img v-if="svg" class="app-icon" :src="svg" alt="" :title="name" :data-icon-name="name"/><el-icon v-else :title="name" :data-icon-name="name"><component :is="icon"/></el-icon></template>
<style scoped>.app-icon{width:1em;height:1em;object-fit:contain;vertical-align:-.15em;flex-shrink:0}</style>
