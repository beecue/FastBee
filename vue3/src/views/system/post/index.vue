<script setup lang="ts">
import { reactive,watch,onMounted } from 'vue';
import { useServices } from '../../../core/services';
import { createAdminList,treeRows,treeChoices } from '../../../core/admin';
import { createSystemPostApi } from '../../../api/admin/system/post';
import { entity,entities,identifier,type Entity } from '../../../types/admin';
import { errorText } from '../../../types';
import AdminGrid from '../../../components/AdminGrid.vue';
const s=useServices(),api=createSystemPostApi(s.http);
const model=createAdminList(s,{"title":"admin.post","pk":"postId","permission":"system:post","filters":[{"key":"postCode","label":"fields.postCode"},{"key":"postName","label":"fields.postName"},{"key":"status","label":"fields.status","kind":"select","dict":"sys_normal_disable"}],"fields":[{"key":"postName","label":"fields.postName","required":true,"max":50},{"key":"postCode","label":"fields.postCode","required":true,"max":64},{"key":"postSort","label":"fields.postSort","kind":"number","required":true},{"key":"status","label":"fields.status","kind":"select","dict":"sys_normal_disable"},{"key":"remark","label":"fields.remark","kind":"textarea"}],"defaults":{"postSort":0,"status":"0"},"columns":[{"key":"postId","label":"fields.postId"},{"key":"postCode","label":"fields.postCode"},{"key":"postName","label":"fields.postName"},{"key":"postSort","label":"fields.postSort"},{"key":"status","label":"fields.status","dict":"sys_normal_disable"},{"key":"createTime","label":"fields.createTime"}],"dates":false,"exportUrl":"/system/post/export", list:api.listPost,fetch:id=>api.getPost(id),add:api.addPost,update:api.updatePost,remove:api.delPost});

</script>
<template><AdminGrid :model="model"></AdminGrid></template>
