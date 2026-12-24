<script setup lang="ts">
import { computed, onBeforeUnmount, onDeactivated, ref, shallowRef, watch } from 'vue';
import { CircleCheckFilled, Close, Document, Download, UploadFilled } from '@element-plus/icons-vue';
import EditorDrawer from '../../../components/EditorDrawer.vue';
import { createProductBundleApi, type BundleResult, type TemplateKind } from '../../../api/iot/productBundle';
import { createProductApi } from '../../../api/iot/product';
import { useServices } from '../../../core/services';
import { useIotPage, validId } from '../../../core/iot';
import { markDeviceListChanged } from '../device/list-version';
import { errorText, isRecord, type Id } from '../../../types';
import { text, type Entity } from '../../../types/admin';

const emit = defineEmits<{ close: []; success: []; view: [id: Id] }>();
const s = useServices();
const { t } = s;
const { allowed } = useIotPage(s, 'iot:product:list');
const api = createProductBundleApi(s.http);
const products = createProductApi(s.http);
const kinds: TemplateKind[] = ['full', 'product', 'model', 'device'];
const kind = ref<TemplateKind>('full');
const picker = ref<HTMLInputElement>();
const file = shallowRef<File>();
const append = ref(false);
const fileTarget = ref('');
const target = ref<string>();
const options = ref<Entity[]>([]);
const searching = ref(false);
const hasChildren = ref(false);
const dragging = ref(false);
const pending = ref<'download' | 'read' | 'preview' | 'import'>();
const error = ref('');
const result = ref<BundleResult>();
const busy = computed(() => !!pending.value);
const checked = computed(() => result.value?.dryRun && result.value.valid);
const done = computed(() => result.value && !result.value.dryRun && result.value.valid);
const canSubmit = computed(() => allowed() && !!file.value
  && (append.value || allowed('iot:product:add'))
  && (!hasChildren.value || allowed('iot:device:add')));
const canView = computed(() => allowed('iot:product:edit') && allowed('iot:product:query'));
let active = true;
let lookup = 0;

function close() {
  active = false;
  emit('close');
}

watch(() => [s.user.epoch, s.user.token, s.user.needChangePwd, s.user.permissions.join('|')], close, { flush: 'sync' });
onDeactivated(close);
onBeforeUnmount(() => { active = false; });
watch(target, invalidate, { flush: 'sync' });

function invalidate() {
  result.value = undefined;
  error.value = '';
}

function reset() {
  ++lookup;
  append.value = hasChildren.value = searching.value = dragging.value = false;
  options.value = [];
  file.value = undefined;
  fileTarget.value = '';
  target.value = undefined;
  invalidate();
}

async function download() {
  if (busy.value || !active || !allowed(['iot:product:add', 'iot:device:add'])) return;
  const selected = kind.value;
  pending.value = 'download';
  error.value = '';
  try {
    const blob = await api.template(selected);
    if (!active) return;
    if (!blob) throw new Error(t('request.invalidDownload'));
    await s.ui.save(blob, 'product-bundle-' + selected + '.json');
  } catch (e) {
    if (active) error.value = errorText(e);
  } finally {
    pending.value = undefined;
  }
}

async function search(query = '') {
  if (!active || !allowed() || !append.value) return;
  const request = ++lookup;
  searching.value = true;
  try {
    const response = await products.listProduct({ pageNum: 1, pageSize: 50, productName: query.trim() });
    if (active && lookup === request) options.value = (response.rows ?? []).filter(row => validId(row.productId));
  } catch {
    if (lookup === request) options.value = [];
  } finally {
    if (lookup === request) searching.value = false;
  }
}

async function choose(files: FileList | null) {
  dragging.value = false;
  if (!active || busy.value || done.value || !files?.length) return;
  const selected = files[0];
  const single = files.length === 1;
  if (picker.value) picker.value.value = '';
  reset();
  if (!single || !/\.json$/i.test(selected.name) || selected.size < 1 || selected.size > 5 * 1024 * 1024) {
    error.value = t('bundle.fileError');
    return;
  }
  pending.value = 'read';
  try {
    // 本地读取只用于提示导入方式和来源，预检与正式导入都由服务端独立解析。
    const content: unknown = JSON.parse(new TextDecoder('utf-8', { fatal: true }).decode(await selected.arrayBuffer()));
    if (!active) return;
    if (!isRecord(content)) throw new Error();
    append.value = content.product == null;
    fileTarget.value = append.value && validId(content.targetProductId) ? text(content.targetProductId) : '';
    hasChildren.value = [content.thingsModels, content.devices].some(value => Array.isArray(value) && value.length > 0);
    file.value = selected;
    if (!canSubmit.value) error.value = t('bundle.denied');
    else if (append.value) void search();
  } catch {
    if (active) error.value = t('bundle.jsonError');
  } finally {
    pending.value = undefined;
  }
}

async function submit(dryRun: boolean) {
  if (!active || busy.value || done.value || !file.value || !canSubmit.value || (!dryRun && !checked.value)) return;
  const source = file.value;
  const id = target.value || undefined;
  pending.value = dryRun ? 'preview' : 'import';
  error.value = '';
  try {
    if (!dryRun && !await s.confirm(t('bundle.confirm'))) return;
    if (!active || !canSubmit.value || source !== file.value || id !== (target.value || undefined)) return;
    result.value = undefined;
    const response = await api.submit(source, dryRun, id);
    if (!active || source !== file.value || id !== (target.value || undefined)) return;
    if (!response) throw new Error(t('request.failed'));
    result.value = response;
    if (done.value) {
      if (response.deviceCount > 0 && allowed('iot:device:list')) markDeviceListChanged(s);
      emit('success');
    }
  } catch (e) {
    if (active) error.value = errorText(e);
  } finally {
    pending.value = undefined;
  }
}

function viewProduct() {
  if (!canView.value || !done.value || !result.value?.productId) return;
  emit('view', result.value.productId);
  close();
}
</script>

<template>
  <EditorDrawer :model-value="true" :title="t('bundle.title')" :description="t('bundle.description')"
    :size="620" :busy="busy" :close-on-click-modal="false" @update:model-value="close">
    <div class="bundle">
      <template v-if="!done">
        <section>
          <h3><span>1</span>{{ t('bundle.templates') }}</h3>
          <div class="template-row">
            <el-select v-model="kind" :aria-label="t('bundle.templates')" :disabled="busy">
              <el-option v-for="key in kinds" :key="key" :value="key" :label="t('bundle.' + key)" />
            </el-select>
            <el-button type="primary" plain :icon="Download" :disabled="busy" :loading="pending === 'download'"
              @click="download">{{ t('bundle.download') }}</el-button>
          </div>
          <p>{{ t('bundle.' + kind + 'Hint') }}</p>
        </section>
        <section>
          <h3><span>2</span>{{ t('bundle.upload') }}</h3>
          <input ref="picker" type="file" accept=".json,application/json" hidden
            @change="choose(($event.target as HTMLInputElement).files)" />
          <button v-if="!file" type="button" class="drop" :class="{ dragging }" :disabled="busy"
            @click="picker?.click()" @dragover.prevent="dragging = true" @dragleave="dragging = false"
            @drop.prevent="choose($event.dataTransfer?.files ?? null)">
            <el-icon :size="32"><UploadFilled /></el-icon>
            <strong>{{ t('bundle.pick') }}</strong>
            <small>{{ t('bundle.limit') }}</small>
          </button>
          <div v-else class="chosen">
            <el-icon :size="20"><Document /></el-icon>
            <strong :title="file.name">{{ file.name }}</strong>
            <small>{{ Math.ceil(file.size / 1024) }} KB</small>
            <el-button link type="primary" :disabled="busy" @click="picker?.click()">{{ t('bundle.replace') }}</el-button>
            <el-button link :icon="Close" :disabled="busy" :aria-label="t('bundle.remove')" @click="reset" />
          </div>
          <template v-if="file && append">
            <label for="bundle-target">{{ t('bundle.target') }}</label>
            <el-select id="bundle-target" v-model="target" clearable filterable remote :remote-method="search"
              :loading="searching" :disabled="busy || !canSubmit"
              :placeholder="fileTarget ? t('bundle.fromFile', { id: fileTarget }) : t('bundle.choose')">
              <el-option v-for="row in options" :key="text(row.productId)" :value="text(row.productId)"
                :label="text(row.productName) + '  ·  P-' + text(row.productId)" />
            </el-select>
            <p>{{ t('bundle.override') }}</p>
          </template>
          <p v-else-if="file">{{ t('bundle.newProduct') }}</p>
        </section>
      </template>
      <section aria-live="polite">
        <h3 v-if="!done"><span>3</span>{{ t('bundle.validate') }}</h3>
        <el-alert v-if="error" type="error" show-icon :closable="false" :title="error" />
        <div v-if="result?.valid" class="review">
          <div class="success">
            <el-icon><CircleCheckFilled /></el-icon>
            {{ t(done ? 'bundle.saved' : 'bundle.passed') }}
            <small v-if="result.productId">P-{{ result.productId }}</small>
          </div>
          <dl>
            <div><dt>{{ t('bundle.products') }}</dt><dd>{{ result.productCount }}</dd></div>
            <div><dt>{{ t('bundle.models') }}</dt><dd>{{ result.thingsModelCount }}</dd></div>
            <div><dt>{{ t('bundle.devices') }}</dt><dd>{{ result.deviceCount }}</dd></div>
          </dl>
          <p v-if="result.requiresPublish">{{ t('bundle.publish') }}</p>
        </div>
        <el-alert v-else-if="result" type="error" :closable="false" show-icon :title="t('bundle.invalid')">
          <div v-for="item in result.errors" :key="item.path + item.code" class="issue">
            <code>{{ item.path }}</code> {{ item.message }}
          </div>
        </el-alert>
        <p v-else-if="!error" class="hint">{{ t('bundle.previewHint') }}</p>
      </section>
    </div>
    <template #footer>
      <el-button :disabled="busy" @click="close">{{ t(done ? 'bundle.close' : 'app.cancel') }}</el-button>
      <template v-if="done">
        <el-button @click="reset">{{ t('bundle.again') }}</el-button>
        <el-button v-if="canView" type="primary" @click="viewProduct">{{ t('bundle.view') }}</el-button>
      </template>
      <template v-else>
        <el-button :type="checked ? 'default' : 'primary'" :loading="pending === 'preview'"
          :disabled="busy || !canSubmit" @click="submit(true)">{{ t('bundle.preview') }}</el-button>
        <el-button type="primary" :loading="pending === 'import'" :disabled="busy || !checked || !canSubmit"
          @click="submit(false)">{{ t('bundle.submit') }}</el-button>
      </template>
    </template>
  </EditorDrawer>
</template>

<style scoped>
.bundle { display: grid; min-width: 0; gap: 16px; color: var(--el-text-color-primary); }
section { min-width: 0; padding: 16px; border-radius: 10px; border: 1px solid var(--el-border-color-light); background: var(--el-bg-color); }
h3, .template-row, .chosen, .success { display: flex; align-items: center; gap: 10px; }
h3 { margin: 0 0 14px; font-size: 15px; }
h3 span { display: grid; place-items: center; width: 22px; height: 22px; border-radius: 6px; font-size: 13px; background: var(--el-color-primary-light-9); color: var(--el-color-primary); }
p, small, dt { color: var(--el-text-color-secondary); font-size: 13px; line-height: 1.6; }
p { margin: 8px 0 0; }
.template-row .el-select { min-width: 0; flex: 1; }
.drop { cursor: pointer; display: grid; width: 100%; justify-items: center; gap: 6px; padding: 18px 10px; color: var(--el-color-primary); background: var(--el-fill-color-lighter); border: 1px dashed var(--el-border-color); border-radius: 8px; }
.drop:hover, .dragging, .drop:focus-visible { border-color: var(--el-color-primary); background: var(--el-color-primary-light-9); }
.chosen, dl { border-radius: 8px; padding: 10px; background: var(--el-fill-color-light); }
.chosen > .el-icon { color: var(--el-color-primary); flex: none; }
.chosen strong { flex: 1; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.chosen .el-button { margin: 0; }
label { display: block; margin: 16px 0 8px; }
.success { font-weight: 600; color: var(--el-color-success); }
.success small { margin-left: auto; }
dl { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); margin: 12px 0 0; }
dl div { padding-inline: 8px; }
dd { margin: 4px 0 0; font-weight: 600; font-size: 20px; }
.issue { overflow-wrap: anywhere; line-height: 1.6; }
.issue code { font-weight: 600; }
@media (max-width: 540px) {
  .template-row { display: grid; }
  section { padding: 12px; }
  .chosen small { display: none; }
  dl div { padding-inline: 2px; }
}
</style>
