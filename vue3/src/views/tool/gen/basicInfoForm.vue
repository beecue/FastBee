<script setup lang="ts">
import type { Entity,Field } from '../../../types/admin';
import AdminFields from '../../../components/AdminFields.vue';
defineProps<{info:Entity}>();
const fields:Field[]=[{key:'tableName',label:'fields.tableName',required:true,readonly:true},{key:'tableComment',label:'fields.tableComment',required:true},{key:'className',label:'fields.className',required:true,validate:value=>/^[A-Z][\w$]*$/.test(String(value))},{key:'functionAuthor',label:'fields.functionAuthor',required:true},{key:'remark',label:'fields.remark',kind:'textarea'}];
function validate(info:Entity){return fields.every(field=>!field.required||String(info[field.key]??'').trim());}
defineExpose({validate});
</script>
<template><div class="console-editor-form"><AdminFields :model="info" :fields="fields" /></div></template>
