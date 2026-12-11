<script setup lang="ts">
import {inject,ref,watch,onBeforeUnmount} from 'vue';import {QR_FACTORY,defaultQr} from '../core/iot-sdk';import {useServices} from '../core/services';
const props=defineProps<{value:string}>(),s=useServices(),factory=inject(QR_FACTORY,defaultQr),url=ref('');let version=0;watch(()=>props.value,async value=>{const ticket=++version;url.value='';if(value){try{const result=await factory(value);if(ticket===version)url.value=result;}catch{if(ticket===version)s.ui.error(s.t('iot.qrFailed'));}}},{immediate:true});onBeforeUnmount(()=>version++);
</script><template><img v-if="url" :src="url" :alt="s.t('iot.qr')" width="240" height="240" /></template>
