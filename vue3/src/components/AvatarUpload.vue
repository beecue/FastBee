<script setup lang="ts">
import { defineAsyncComponent, nextTick, onBeforeUnmount, ref } from 'vue';
const VueCropper = defineAsyncComponent(() => import('vue-cropper/dist/vue-cropper.es.js').then(module => module.VueCropper));
import 'vue-cropper/dist/index.css';
import { useServices } from '../core/services';
import { errorText } from '../types';
function previewChanged(value: { url: string }) { preview.value = value.url; }
interface CropperPort { rotateLeft(): void; rotateRight(): void; changeScale(value: number): void; getCropBlob(callback: (blob: Blob) => void): void; }
const s = useServices(), emit = defineEmits<{ saved: [] }>(), open = ref(false), input = ref<HTMLInputElement>(), cropper = ref<CropperPort>(), image = ref(''), preview = ref(''), busy = ref(false), error = ref('');
function reset() { if (image.value) URL.revokeObjectURL(image.value); image.value = ''; preview.value = ''; if (input.value) input.value.value = ''; }
async function selected(event: Event) { const file = (event.target as HTMLInputElement).files?.[0]; if (!file) return; if (!/^image\/(png|jpeg|webp|gif)$/.test(file.type) || file.size > 5 * 1024 * 1024) { s.ui.error(s.t('validation.fileImage')); return; } reset(); image.value = URL.createObjectURL(file); open.value = true; await nextTick(); }
async function save() { if (!cropper.value) return; busy.value = true; error.value = ''; try {
  const control = cropper.value, epoch = s.user.epoch;
  const blob = await new Promise<Blob>((resolve,reject) => { const timer = setTimeout(() => reject(new Error(s.t('validation.crop'))), 10000); control.getCropBlob(value => { clearTimeout(timer); value ? resolve(value) : reject(new Error(s.t('validation.crop'))); }); });
  const form = new FormData(); form.append('avatarfile', blob, 'avatar.png'); const result = await s.api.avatar(form); if (s.user.epoch !== epoch) return; if (s.user.user) s.user.user.avatar = result.imgUrl; emit('saved'); open.value = false; s.ui.success(s.t('profile.saved'));
} catch (cause) { error.value = errorText(cause); } finally { busy.value = false; } }
onBeforeUnmount(reset);
</script>
<template><input ref="input" type="file" accept="image/png,image/jpeg,image/webp,image/gif" class="file-input" :aria-label="s.t('profile.avatar')" @change="selected" /><el-button @click="input?.click()">{{ s.t('profile.avatar') }}</el-button>
<el-dialog v-model="open" :title="s.t('profile.avatar')" destroy-on-close @closed="reset"><el-alert v-if="error" :title="error" type="error" :closable="false" /><div class="cropper"><VueCropper ref="cropper" :img="image" :auto-crop="true" :fixed="true" :fixed-number="[1,1]" :auto-crop-width="200" :auto-crop-height="200" output-type="png" :info="true" @real-time="previewChanged" /></div><img v-if="preview" class="crop-preview" :src="preview" :alt="s.t('app.preview')" /><div class="crop-actions"><el-button @click="cropper?.rotateLeft()">{{ s.t('profile.rotateLeft') }}</el-button><el-button @click="cropper?.rotateRight()">{{ s.t('profile.rotateRight') }}</el-button><el-button @click="cropper?.changeScale(1)">{{ s.t('profile.zoomIn') }}</el-button><el-button @click="cropper?.changeScale(-1)">{{ s.t('profile.zoomOut') }}</el-button></div><template #footer><el-button @click="open = false">{{ s.t('app.cancel') }}</el-button><el-button type="primary" :loading="busy" @click="save">{{ s.t('app.save') }}</el-button></template></el-dialog></template>
<style scoped>.file-input{display:none}.crop-preview{width:100px;height:100px;border-radius:50%;object-fit:cover;margin-top:16px}.cropper{height:360px;width:100%}.crop-actions{display:flex;gap:8px;flex-wrap:wrap;margin-top:16px}.crop-actions .el-button{margin:0}</style>
