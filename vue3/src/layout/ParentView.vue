<script setup lang="ts">
import type { RouteLocationNormalized } from 'vue-router';

// 使用外层 RouterView 传入的本次匹配，停用期间不跟随其他标签切换叶子。
defineProps<{ route: RouteLocationNormalized }>();
</script>
<template><RouterView :route="route" /></template>
