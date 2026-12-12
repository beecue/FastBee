<script setup lang="ts">
import {reactive,ref,watch,onBeforeUnmount} from 'vue';
import {useServices} from '../core/services';
import {errorText} from '../types';
const s=useServices(),t=s.t,form=reactive({oldPassword:'',newPassword:'',confirmation:''}),busy=ref(false),error=ref('');
let active=true,version=0;
async function submit(){
 if(busy.value||!s.user.token)return;
 const ticket=++version,epoch=s.user.epoch;busy.value=true;error.value='';
 try{await s.changePassword(form.oldPassword,form.newPassword,form.confirmation);}
 catch(cause){if(active&&ticket===version&&epoch===s.user.epoch)error.value=errorText(cause);}
 finally{if(active&&ticket===version)busy.value=false;}
}
watch(()=>s.user.epoch,()=>{version++;busy.value=false;error.value='';form.oldPassword='';form.newPassword='';form.confirmation='';},{flush:'sync'});
onBeforeUnmount(()=>{active=false;version++;form.oldPassword='';form.newPassword='';form.confirmation='';});
</script>
<template><el-alert v-if="error" :title="error" type="error" :closable="false" role="alert"/><el-form label-position="top" @submit.prevent="submit">
<el-form-item :label="t('auth.oldPassword')" required><el-input v-model="form.oldPassword" type="password" show-password autocomplete="current-password"/></el-form-item>
<el-form-item :label="t('auth.newPassword')" required><el-input v-model="form.newPassword" type="password" show-password autocomplete="new-password"/></el-form-item>
<el-form-item :label="t('auth.confirmPassword')" required><el-input v-model="form.confirmation" type="password" show-password autocomplete="new-password"/></el-form-item>
<el-button native-type="submit" type="primary" :loading="busy" :disabled="busy">{{t('auth.changeAction')}}</el-button></el-form></template>
