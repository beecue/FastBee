<script setup lang="ts">
import { onActivated, onBeforeUnmount, onDeactivated, onMounted, reactive, ref, watch } from 'vue';
import { Cellphone, Message, User } from '@element-plus/icons-vue';
import { useRoute } from 'vue-router';
import { useServices } from '../../core/services';
import { resource, loadResource } from '../../core/resources';
import type { ProfileResult } from '../../types';
import { errorText, isRecord } from '../../types';
import ResourceState from '../../components/ResourceState.vue';
import AvatarUpload from '../../components/AvatarUpload.vue';
import PasswordForm from '../../components/PasswordForm.vue';
import WeChatBinding from '../../components/WeChatBinding.vue';
import defaultAvatar from '../../assets/avatar.jpg';
defineOptions({ name: 'Profile' });
const s = useServices(), t = s.t, route = useRoute();
const profile = resource<ProfileResult>(), busy = ref(false), error = ref(''), tab = ref('details');
const form = reactive({ nickName: '', phonenumber: '', email: '', sex: '2' });
const bindingRefreshFailed = ref(false);
const profileRefreshFailed = ref(false);
const fields = ['nickName', 'phonenumber', 'email', 'sex'] as const;
let confirmed = { ...form };
let profileRevision = 0;
let saving: AbortController | undefined;
let reading: AbortController | undefined;
let awaitingReadback = false;

function fillForm() {
  const user = profile.data?.data;
  if (!user) return;
  const values = {
    nickName: user.nickName ?? '', phonenumber: user.phonenumber ?? '',
    email: user.email ?? '', sex: user.sex ?? '2',
  };
  // 逐项对比上次确认值，回读期间继续编辑的字段保留在表单中。
  for (const key of fields) {
    if (form[key] === confirmed[key]) form[key] = values[key];
  }
  confirmed = values;
  if (awaitingReadback && s.user.user) Object.assign(s.user.user, values);
  awaitingReadback = false;
}

function readProfile(signal: AbortSignal, silent: boolean) {
  return s.http.request<ProfileResult>({ url: '/system/user/profile', method: 'GET', signal, silent });
}

async function load() {
  if (!ownsPage()) return;
  const revision = ++profileRevision;
  // 存在新草稿时在后台读取，避免切换到整页加载态而隐藏正在编辑的表单。
  const preserve = profile.status === 'success' && fields.some(key => form[key] !== confirmed[key]);
  const target = preserve ? resource<ProfileResult>() : profile;
  const previous = profile.data;
  reading?.abort();
  const controller = new AbortController();
  reading = controller;
  const current = () => !controller.signal.aborted && revision === profileRevision && ownsPage();
  bindingRefreshFailed.value = profileRefreshFailed.value = false;
  await loadResource(target, async () => {
    const result = await readProfile(controller.signal, preserve);
    if (awaitingReadback && (!isRecord(result) || result.code !== 200 || !isRecord(result.data)
      || result.data.userId !== pageUserId)) throw new Error(t('request.failed'));
    return result;
  }, true, value => !value.data, current);
  if (!current()) return;
  if (target.status !== 'success') {
    // PUT 已确认，回读失败只能重试读取，不能重发保存或用空结果覆盖新草稿。
    if (preserve) profileRefreshFailed.value = true;
    else if (awaitingReadback) profile.data = previous;
    return;
  }
  if (preserve) Object.assign(profile, target);
  fillForm();
}

async function save() {
  if (busy.value || !ownsPage() || !s.user.user) return;
  // 适配器和成功处理都只使用本次校验的四项值。
  const submitted = { ...form };
  error.value = '';
  if (!submitted.nickName) error.value = t('validation.required');
  else if (submitted.phonenumber && !/^\d{11}$/.test(submitted.phonenumber)) error.value = t('validation.phone');
  else if (submitted.email && !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(submitted.email)) error.value = t('validation.email');
  if (error.value) return;

  const controller = new AbortController();
  saving = controller;
  busy.value = true;
  const current = () => !controller.signal.aborted && ownsPage();
  try {
    const result = await s.api.updateProfile(submitted, controller.signal);
    if (!current()) return;
    if (!isRecord(result) || result.code !== 200) {
      error.value = t('request.failed');
      return;
    }
    // 仅提交快照可以进入摘要与顶栏。后端允许清空手机、邮箱，空性别不写入。
    confirmed = { ...submitted, sex: submitted.sex || confirmed.sex };
    Object.assign(s.user.user, confirmed);
    if (profile.data?.data) {
      profile.data = { ...profile.data, data: { ...profile.data.data, ...confirmed } };
    }
    awaitingReadback = true;
    s.ui.success(t('profile.saved'));
    await load();
  } catch (cause) {
    if (current()) error.value = errorText(cause).trim() || t('request.failed');
  } finally {
    if (saving === controller) {
      saving = undefined;
      busy.value = false;
    }
  }
}
const active = ref(false), ready = ref(false);
const pageEpoch = s.user.epoch, pageUserId = s.user.user?.userId;
const handled = new Set<string>();

let bindingRead: AbortController | undefined;
function ownsPage() {
  return active.value && route.path === '/user/profile' && s.user.epoch === pageEpoch
    && s.user.user?.userId === pageUserId && s.user.ownsStorage(s.storage) && !s.user.needChangePwd;
}

// 微信状态可独立重试。完整资料读取一旦开始，先前的后台响应就失去更新资格。
async function refreshBinding() {
  if (!ownsPage() || profile.status === 'loading') return;
  const revision = profileRevision, id = route.query.wxBindMsgId;
  bindingRead?.abort();
  const controller = new AbortController();
  bindingRead = controller;
  bindingRefreshFailed.value = false;
  const current = () => !controller.signal.aborted && ownsPage() && route.query.wxBindMsgId === id
    && revision === profileRevision;
  const refreshed = resource<ProfileResult>();
  await loadResource(refreshed, () => readProfile(controller.signal, true), true, value => !value.data, current);
  if (!current()) return;

  const result = refreshed.data, linked = result?.wxBind;
  if (refreshed.status !== 'success' || result?.code !== 200 || !isRecord(result.data)
    || (typeof linked !== 'boolean' && linked !== 'true' && linked !== 'false')) {
    // 首次加载失败已有整页重试，避免同时出现两个入口。
    bindingRefreshFailed.value = profile.status !== 'error';
    return;
  }
  if (profile.data?.data) {
    // 表单可能已有未提交的输入，后台快照只提供微信状态。
    profile.data = { ...profile.data, wxBind: linked };
  } else {
    // 首次读取未取得资料时，页面尚无可编辑表单。
    Object.assign(profile, refreshed);
    fillForm();
  }
}

// 资料刷新失效不影响当前回调清理参数。切页、切换会话或标识时同时取消后台读取。
watch([() => route.path, () => route.query.wxBindMsgId, active, ready, () => s.user.epoch],
  async ([path, id], _, onCleanup) => {
    onCleanup(() => bindingRead?.abort());
    if (!ready.value || !ownsPage() || typeof id !== 'string' || !id.trim()) return;
    const controller = new AbortController();
    const { signal } = controller;
    onCleanup(() => controller.abort());
    const current = () => !signal.aborted && ownsPage() && route.query.wxBindMsgId === id;
    try {
      if (handled.has(id)) return;
      bindingRefreshFailed.value = false;
      const result = await s.api.bindingMessage(id, signal);
      if (!current()) return;
      handled.add(id);
      if (!isRecord(result) || result.code !== 200 || typeof result.msg !== 'string' || !result.msg.trim()) {
        s.ui.error(t('profile.bindUnknown'));
        return;
      }
      s.ui.success(result.msg);
      await refreshBinding();
    } catch (cause) {
      if (current()) {
        handled.add(id);
        s.ui.error(cause instanceof Error && cause.message.trim() ? cause.message : t('profile.bindUnknown'));
      }
    } finally {
      if (current()) {
        const query = { ...route.query };
        delete query.wxBindMsgId;
        await s.router.replace({ path, query, hash: route.hash });
      }
    }
  });
onMounted(async () => { active.value = true; await load(); ready.value = true; });
onActivated(() => {
  if (active.value) return;
  active.value = true;
  if (profile.status === 'loading') void load();
});
function leavePage() {
  active.value = false;
  saving?.abort();
  reading?.abort();
  saving = undefined;
  busy.value = false;
}
onDeactivated(leavePage);
onBeforeUnmount(leavePage);

</script>
<template>
  <div class="page-grid">
    <header class="page-heading">
      <div>
        <h1>{{ t('app.profile') }}</h1>
        <p>{{ t('profileUi.summary') }}</p>
      </div>
    </header>
    <div class="page-card profile-grid">
      <section class="identity">
        <div class="avatar-area">
          <el-avatar :size="78" :src="s.avatarUrl(s.user.user?.avatar) || defaultAvatar" />
          <strong>{{ profile.data?.data?.nickName || s.user.user?.nickName || s.user.user?.userName }}</strong>
          <AvatarUpload @saved="load" />
        </div>
        <h2>{{ t('profile.details') }}</h2>
        <el-descriptions :column="1">
          <el-descriptions-item :label="t('auth.username')">{{ s.user.user?.userName }}</el-descriptions-item>
          <el-descriptions-item :label="t('auth.phone')">{{ profile.data?.data?.phonenumber ?? t('app.unknown') }}</el-descriptions-item>
          <el-descriptions-item :label="t('profile.email')">{{ profile.data?.data?.email ?? t('app.unknown') }}</el-descriptions-item>
          <el-descriptions-item :label="t('profile.department')">{{ profile.data?.data?.dept?.deptName ?? t('app.unknown') }}</el-descriptions-item>
          <el-descriptions-item :label="t('profile.roles')">{{ profile.data?.roleGroup ?? t('app.unknown') }}</el-descriptions-item>
          <el-descriptions-item :label="t('profile.posts')">{{ profile.data?.postGroup ?? t('app.unknown') }}</el-descriptions-item>
          <el-descriptions-item :label="t('profile.created')">{{ profile.data?.data?.createTime ?? t('app.unknown') }}</el-descriptions-item>
        </el-descriptions>
      </section>
      <section class="profile-editor console-editor-form">
        <el-alert v-if="profileRefreshFailed" :title="t('app.error')" type="warning" :closable="false">
          <el-button link type="primary" @click="load">{{ t('app.retry') }}</el-button>
        </el-alert>
        <el-alert v-if="bindingRefreshFailed" :title="t('profile.wechat')" type="warning" :closable="false">
          {{ t('app.error') }} <el-button link type="primary" @click="refreshBinding">{{ t('app.retry') }}</el-button>
        </el-alert>
        <ResourceState :status="profile.status" :error="profile.error" @retry="load">
          <el-tabs v-model="tab">
            <el-tab-pane name="details" :label="t('profile.edit')">
              <el-alert v-if="error" :title="error" type="error" :closable="false" />
              <el-form label-position="top" class="dialog-form" @submit.prevent="save">
                <el-form-item :label="t('profile.nickname')" required>
                  <el-input v-model="form.nickName" :prefix-icon="User" maxlength="30" />
                </el-form-item>
                <el-form-item :label="t('auth.phone')">
                  <el-input v-model="form.phonenumber" :prefix-icon="Cellphone" maxlength="11" />
                </el-form-item>
                <el-form-item :label="t('profile.email')">
                  <el-input v-model="form.email" :prefix-icon="Message" maxlength="50" />
                </el-form-item>
                <el-form-item :label="t('profile.sex')">
                  <el-radio-group v-model="form.sex">
                    <el-radio value="0">{{ t('profile.male') }}</el-radio>
                    <el-radio value="1">{{ t('profile.female') }}</el-radio>
                    <el-radio value="2">{{ t('profile.unspecified') }}</el-radio>
                  </el-radio-group>
                </el-form-item>
                <el-button type="primary" native-type="submit" :loading="busy">{{ t('app.save') }}</el-button>
              </el-form>
            </el-tab-pane>
            <el-tab-pane name="password" :label="t('profile.password')">
              <div class="dialog-form"><PasswordForm /></div>
            </el-tab-pane>
            <el-tab-pane name="wechat" :label="t('profile.wechat')">
              <WeChatBinding :linked="profile.data?.wxBind === true || profile.data?.wxBind === 'true'" @changed="load" />
            </el-tab-pane>
          </el-tabs>
        </ResourceState>
      </section>
    </div>
  </div>
</template>

<style scoped>
.page-grid .page-card.profile-grid {
  display:grid;
  grid-template-columns:clamp(296px,28%,360px) minmax(0,1fr);
  overflow:hidden;
  padding:0;
}
.identity {
  min-width:0;
  background:var(--fb-panel);
  border-right:1px solid var(--fb-border);
  padding:20px;
}
.avatar-area { display:grid; grid-template-columns:auto minmax(0,1fr); align-items:center; gap:8px 20px; justify-items:start; padding:8px 4px 22px }
.avatar-area .el-avatar { grid-row:span 2; box-shadow:0 0 0 4px var(--fb-surface),0 0 0 5px var(--fb-border); margin-bottom:6px }
.avatar-area strong { font-size:17px; color:var(--fb-text); text-align:left }
.avatar-area :deep(> .el-button) { color:var(--fb-accent); border-radius:16px; padding:6px 16px }
.identity h2 { margin:0 0 8px; padding-top:16px; border-top:1px solid var(--fb-border); font-size:14px }
.identity :deep(.el-descriptions__body) { background:transparent }
.identity :deep(.el-descriptions__table) { table-layout:fixed }
.identity :deep(.el-descriptions__cell) {
  display:flex;
  justify-content:flex-start;
  align-items:baseline;
  padding:6px 0;
  font-size:13px;
  line-height:20px;
}
.identity :deep(.el-descriptions__label) { flex:0 0 32%; color:var(--fb-muted); margin-right:12px }
.identity :deep(.el-descriptions__content) { color:var(--fb-text); text-align:left; overflow-wrap:anywhere }
.profile-editor { padding:16px clamp(18px,2vw,32px) 28px; min-width:0 }
.profile-editor :deep(.el-tabs__header) { margin-bottom:22px }
.profile-editor :deep(.el-alert) { margin-bottom:12px }
.profile-editor .dialog-form { max-width:500px }
.profile-editor :deep(.el-radio) { margin-right:18px }
.profile-editor :deep(.el-button[type=submit]) { min-width:88px }
@media (max-width:800px) {
  .page-grid .page-card.profile-grid { grid-template-columns:minmax(0,1fr) }
  .identity { border-right:0; border-bottom:1px solid var(--fb-border); padding:16px }
  .avatar-area { display:grid; grid-template-columns:auto minmax(0,1fr); gap:6px 18px; justify-items:start; padding:0 4px 14px }
  .avatar-area .el-avatar { grid-row:span 2; margin-bottom:0 }
  .avatar-area strong { text-align:left }
  .identity :deep(.el-descriptions__cell) { padding:3px 0 }
  .profile-editor { padding:8px 16px 20px }
  .profile-editor .dialog-form { max-width:none }
}
</style>
