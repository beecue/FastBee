<script setup lang="ts">
import {ref,watch} from 'vue';
import {useServices} from '../../../core/services';
import {useIotPage,quietHttp} from '../../../core/iot';
import {createProductApi} from '../../../api/iot/product';
import type {Entity} from '../../../types/admin';
import IotPicker from '../../../components/IotPicker.vue';
const props=defineProps<{productName?:string;productId?:number}>(),emit=defineEmits<{productEvent:[product:Entity];cancel:[]}>();
const s=useServices(),page=useIotPage(s,['iot:product:list','iot:device:add','iot:device:edit','iot:script:add','iot:script:edit','iot:video:add','iot:video:edit']),api=createProductApi(quietHttp(s.http));
const picker=ref<InstanceType<typeof IotPicker>>();watch(()=>picker.value?.rows,rows=>{const row=rows?.find(row=>String(row.productId)===String(props.productId));if(row)picker.value?.choose(row);});
function select(rows:Entity[]){const row=rows[0];if(page.state.active&&page.allowed()&&row&&Number(row.deviceType)===3&&Number(row.status)===2)emit('productEvent',{...row});}
defineExpose({select});
</script>
<template><IotPicker ref="picker" title="iot.selectProduct" pk="productId" name-key="productName" :permission="['iot:product:list','iot:device:add','iot:device:edit','iot:script:add','iot:script:edit','iot:video:add','iot:video:edit']" :list="api.listProductOptions" :query="{pageNum:1,pageSize:10,productName:props.productName??null,categoryId:null,categoryName:null,tenantId:null,tenantName:null,isSys:null,networkMethod:null,status:2,deviceType:3}" :selectable="row=>Number(row.deviceType)===3&&Number(row.status)===2" @select="select" @cancel="emit('cancel')"><el-table-column prop="categoryName" :label="s.t('iot.field.categoryName')"/><el-table-column prop="tenantName" :label="s.t('sipUi.tenantName')"/><el-table-column prop="networkMethod" :label="s.t('iot.field.networkMethod')"/><el-table-column prop="createTime" :label="s.t('sipUi.createTime')"/></IotPicker></template>
