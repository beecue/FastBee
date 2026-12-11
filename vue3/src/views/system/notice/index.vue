<script setup lang="ts">
import { reactive,watch,onMounted } from 'vue';
import { useServices } from '../../../core/services';
import { createAdminList,treeRows,treeChoices } from '../../../core/admin';
import { createSystemNoticeApi } from '../../../api/admin/system/notice';
import { entity,entities,identifier,type Entity } from '../../../types/admin';
import { errorText } from '../../../types';
import AdminGrid from '../../../components/AdminGrid.vue';
const s=useServices(),api=createSystemNoticeApi(s.http);
const model=createAdminList(s,{"title":"admin.notice","pk":"noticeId","permission":"system:notice","filters":[{"key":"noticeTitle","label":"fields.noticeTitle"},{"key":"createBy","label":"fields.createBy"},{"key":"noticeType","label":"fields.noticeType","kind":"select","dict":"sys_notice_type"}],"fields":[{"key":"noticeTitle","label":"fields.noticeTitle","required":true,"max":50},{"key":"noticeType","label":"fields.noticeType","kind":"select","dict":"sys_notice_type","required":true},{"key":"status","label":"fields.status","kind":"select","dict":"sys_notice_status"},{"key":"noticeContent","label":"fields.noticeContent","kind":"rich"}],"defaults":{"status":"0","noticeType":"1"},"columns":[{"key":"noticeId","label":"fields.noticeId"},{"key":"noticeTitle","label":"fields.noticeTitle"},{"key":"noticeType","label":"fields.noticeType","dict":"sys_notice_type"},{"key":"status","label":"fields.status","dict":"sys_normal_disable"},{"key":"createBy","label":"fields.createBy"},{"key":"createTime","label":"fields.createTime"}],"dates":false, list:api.listNotice,fetch:id=>api.getNotice(id),add:api.addNotice,update:api.updateNotice,remove:api.delNotice});

</script>
<template><AdminGrid :model="model"></AdminGrid></template>
