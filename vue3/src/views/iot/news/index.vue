<script setup lang="ts">
import {useServices} from '../../../core/services';
import {createIotCatalog} from '../../../core/iot-catalog';
import {createNewsApi} from '../../../api/iot/news';
import AdminGrid from '../../../components/AdminGrid.vue';
import {ref,onMounted,watch} from 'vue';import {entities,entity,text,type Entity} from '../../../types/admin';import {createNewsCategoryApi} from '../../../api/iot/newsCategory';import {useIotPage} from '../../../core/iot';import {sanitizeRichText} from '../../../utils/sanitize';
const s=useServices(),api=createNewsApi(s.http),model=createIotCatalog(s,'news',{list:api.listNews,fetch:api.getNews,add:api.addNews,update:api.updateNews,remove:api.delNews});
const page=useIotPage(s,'iot:news:list'),options=ref<Record<string,Entity[]>>({categoryId:[]}),detail=ref<Entity>();page.onStart(()=>{if(!s.user.roles.includes('general')&&!s.user.roles.includes('tenant'))void page.read('categories',()=>createNewsCategoryApi(s.http).listShortNewsCategory()).then(reply=>{if(reply)options.value.categoryId=entities(reply.data).map(row=>({...row,label:row.name,id:row.id}));});});watch(()=>model.state.form.categoryId,value=>{const row=options.value.categoryId?.find(row=>String(row.id)===String(value));if(row)model.state.form.categoryName=row.label;});async function view(row:Entity){const id=String(row.newsId),reply=await page.read('detail',()=>api.getNews(id),'iot:news:query');if(reply)detail.value=entity(reply.data);}
defineExpose({model,view,detail,options});
</script>
<template><AdminGrid :model="model" :options="options"><template #actions="{row}"><el-button @click="view(row)">{{s.t('admin.details')}}</el-button></template><el-dialog :model-value="!!detail" :title="text(detail?.title)" @close="detail=undefined"><article v-if="detail" class="rich-text" v-html="sanitizeRichText(detail.content)"/></el-dialog></AdminGrid></template>
