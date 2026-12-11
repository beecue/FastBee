<script setup lang="ts">
import { computed, type Component } from 'vue';
import { House, User, Setting, Menu, Monitor, Connection, DataLine, Bell, Document, Folder, Link } from '@element-plus/icons-vue';
const props = defineProps<{ name?: string }>();
const icons: Record<string, Component> = { home:House, dashboard:House,user:User,system:Setting,setting:Setting,monitor:Monitor,device:Connection,chart:DataLine,message:Bell,document:Document,folder:Folder,link:Link };
const component = computed(() => icons[props.name ?? ''] ?? Menu);
</script>
<template><el-icon aria-hidden="true"><component :is="component" /></el-icon></template>
