<script setup lang="ts">
import { Monitor, MoreFilled, Plus, Upload, View } from '@element-plus/icons-vue';
import IotCatalog from '../IotCatalog.vue';
import {ref, watch} from 'vue';import {useServices} from '../../../core/services';import {createAdminList} from '../../../core/admin';import {useIotPage,copy} from '../../../core/iot';import {createProductApi} from '../../../api/iot/product';import {text,type Entity} from '../../../types/admin';import AdminGrid from '../../../components/AdminGrid.vue';
import ProductBundleImport from './ProductBundleImport.vue';
import { productListVersion } from './list-version';

const bundleOpen = ref(false);
const view = ref('cards');
let requestedVersion: number;
let loadedVersion: number | undefined;
const s=useServices(),api=createProductApi(s.http),page=useIotPage(s,'iot:product:list'),sdk=ref(false),model=createAdminList(s,{title:'iot.title.product',pk:'productId',extraDicts:['iot_network_method'],permission:'iot:product',selection:false,filters:[{key:'productName',label:'iot.field.productName'},{key:'categoryName',label:'iot.field.categoryName'},{key:'status',label:'fields.status',kind:'select',dict:'iot_product_status',valueType:'number'}],columns:[{key:'imgUrl',label:'iot.field.imgUrl',kind:'image'},...['productName','productId','categoryName','status','deviceType','transport','createTime'].map(key=>({key,label:'iot.field.'+key,...(key==='status'?{dict:'iot_product_status'}:key==='deviceType'?{dict:'iot_device_type'}:{})}))],
  list(query) {
    requestedVersion = productListVersion(s);
    loadedVersion = undefined;
    return api.listProduct(query);
  },
});

// AdminList 在会话和请求代次校验通过后才写入 rows，已中断的加载不计入已读版本。
watch(() => model.state.rows, () => {
  if (model.state.loading && !model.state.error) loadedVersion = requestedVersion;
}, { flush: 'sync' });

function refreshAfterEdit() {
  if (!page.state.active || !page.allowed()) return;
  const latest = productListVersion(s);
  if (loadedVersion === latest || (model.state.loading && requestedVersion === latest)) return;
  model.state.rows = [];
  void model.load();
}

watch(() => productListVersion(s), refreshAfterEdit);
page.onStart(refreshAfterEdit);

function edit(row?:Entity,activeName='basic'){if(!page.allowed(row?'iot:product:edit':'iot:product:add'))return;s.router.push({path:'/iot/product-edit',query:{productId:text(row?.productId??0),pageNum:model.state.query.pageNum,activeName}});}
async function publish(row:Entity,status:number){const product=copy(row),permission=status===2?'iot:product:add':'iot:product:edit';let message=s.t('iot.confirmPublish');if(status===1){const count=await page.read('count:'+text(product.productId),()=>api.deviceCount(text(product.productId)),'iot:product:query');if(!count)return;message=s.t('iot.confirmUnpublish',{count:Number(count.data??0)});}if(await page.write('iot:product:add',()=>api.changeProductStatus({productId:product.productId,status,deviceType:product.deviceType}),message,()=>page.allowed(permission)))await model.load();}
async function remove(row:Entity){const id=text(row.productId);if(await page.write('iot:product:edit',()=>api.delProduct(id),true))await model.load();}
function devices(row:Entity){if(page.allowed('iot:device:list'))s.router.push({path:'/iot/device',query:{t:Date.now(),productId:text(row.productId)}});}
defineExpose({model,edit,publish,remove,devices,sdk});
</script>

<template>
  <AdminGrid :model="model">
    <template #catalog>
      <IotCatalog v-model:view="view" :model="model">
        <template #toolbar>
          <el-button v-if="page.allowed('iot:product:add')" :icon="Plus" @click="edit()">{{ s.t('admin.add') }}</el-button>
          <el-button v-if="page.allowed(['iot:product:add', 'iot:device:add'])" :icon="Upload"
            @click="bundleOpen = true">{{ s.t('bundle.title') }}</el-button>
        </template>
        <template #actions="{ row }">
          <el-button v-if="page.allowed('iot:product:edit')" link type="primary" :icon="View"
            :title="s.t('admin.edit')" @click="edit(row)">{{ s.t('catalogUi.details') }}</el-button>
          <el-button v-if="page.allowed('iot:device:list')" link :icon="Monitor" @click="devices(row)">{{ s.t('iot.devices') }}</el-button>
          <el-dropdown v-if="page.allowed('iot:product:edit') || (Number(row.status) !== 2 && page.allowed('iot:product:add'))"
            trigger="click" placement="bottom-end">
            <el-button link :icon="MoreFilled" :aria-label="s.t('catalogUi.more')" />
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item v-if="Number(row.status) !== 2 && page.allowed('iot:product:add')"
                  @click="publish(row, 2)">{{ s.t('iot.publish') }}</el-dropdown-item>
                <el-dropdown-item v-if="Number(row.status) === 2 && page.allowed('iot:product:edit')"
                  @click="publish(row, 1)">{{ s.t('iot.unpublish') }}</el-dropdown-item>
                <el-dropdown-item v-if="page.allowed('iot:product:edit')"
                  @click="edit(row, 'productAuthorize')">{{ s.t('iot.authorize') }}</el-dropdown-item>
                <el-dropdown-item v-if="page.allowed('iot:product:edit')" divided
                  @click="remove(row)">{{ s.t('admin.remove') }}</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </template>
      </IotCatalog>
    </template>
    <ProductBundleImport v-if="bundleOpen" @close="bundleOpen = false" @success="model.load()"
      @view="id => edit({ productId: id })" />
  </AdminGrid>
</template>
