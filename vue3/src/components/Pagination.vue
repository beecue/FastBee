<script setup lang="ts">
defineProps<{ total: number; page: number; limit: number }>();
const emit = defineEmits<{ 'update:page': [value: number]; 'update:limit': [value: number]; pagination: [] }>();
function changePage(value: number) { emit('update:page', value); emit('pagination'); }
function changeLimit(value: number) { emit('update:limit', value); emit('update:page', 1); emit('pagination'); }
</script>
<template><el-pagination :total="total" :current-page="page" :page-size="limit" :page-sizes="[10,20,50,100]" layout="total, sizes, prev, pager, next, jumper" @update:current-page="changePage" @update:page-size="changeLimit" /></template>
