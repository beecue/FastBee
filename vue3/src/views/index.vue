<script setup lang="ts">
import { onMounted, onBeforeUnmount, ref, watch } from 'vue';
import { useServices } from '../core/services';
import { createDashboard } from '../core/dashboard';
import { resource, loadResource } from '../core/resources';
import type { DeviceStatistics, Notice, DictValue } from '../types';
import { hasAnyPermission } from '../utils/security';
import ResourceState from '../components/ResourceState.vue';
import MetricChart from '../components/MetricChart.vue';
import DeviceMap from '../components/DeviceMap.vue';
import ServerDetails from '../components/ServerDetails.vue';
import RichText from '../components/RichText.vue';
import DictTag from '../components/DictTag.vue';
import mobileQr from '../assets/mobile-qr.jpg';
import RightToolbar from '../components/RightToolbar.vue';
defineOptions({ name: 'Index' });
const s = useServices(), t = s.t, model = createDashboard(s), notice = resource<Notice>(), noticeOpen = ref(false), filterVisible = ref(false), noticeFilter = ref(''), types = ref<DictValue[]>([]);
const statistics: Array<{ field: keyof DeviceStatistics; key: string }> = [{ field:'deviceCount',key:'home.devices' },{field:'monitorCount',key:'home.monitors'},{field:'productCount',key:'home.products'},{field:'alertCount',key:'home.alerts'},{field:'functionCount',key:'home.functions'},{field:'eventCount',key:'home.events'}];
async function detail(value: Notice) { noticeOpen.value = true; await loadResource(notice, async () => (await s.api.notice(value.noticeId)).data ?? value, hasAnyPermission(s.user.permissions,['system:notice:query'])); }
function number(value: unknown): number { const result = typeof value === 'string' ? parseFloat(value.replace(/,/g,'')) : Number(value); return Number.isFinite(result) ? result : Number.NaN; }
onMounted(async () => { await model.load(); if (hasAnyPermission(s.user.permissions,['system:notice:list'])) { try { types.value = await s.dictionary('sys_notice_type'); } catch { /* 公告类型仍显示原始值。 */ } } });
watch(() => s.preferences.language, async () => { if (s.user.ready && !s.user.needChangePwd) { await model.load(); if (hasAnyPermission(s.user.permissions,['system:notice:list'])) { try { types.value = await s.dictionary('sys_notice_type'); } catch { /* 保留原始类型。 */ } } } });
onBeforeUnmount(model.dispose);
</script>
<template><div class="page-grid"><div class="page-heading"><h1>{{ t('home.title') }}</h1><el-button @click="model.load">{{ t('app.refresh') }}</el-button></div>
<section class="page-card"><ResourceState :status="model.statistics.status" :error="model.statistics.error" @retry="model.loadStatistics"><div class="statistics"><div v-for="item in statistics" :key="item.field" class="stat"><span>{{ t(item.key) }}</span><strong>{{ model.statistics.data?.[item.field] ?? t('app.unknown') }}</strong></div></div></ResourceState></section>
<div class="dashboard-columns"><section class="page-card"><div class="page-heading"><h2>{{ t('home.notices') }}</h2><RightToolbar v-model:show-search="filterVisible" @refresh="model.loadNotices" /></div><el-input v-if="filterVisible" v-model="noticeFilter" :placeholder="t('home.notices')" clearable />
<ResourceState :status="model.notices.status" :error="model.notices.error" @retry="model.loadNotices"><el-table :data="model.notices.data?.filter(item => item.noticeTitle.includes(noticeFilter))"><el-table-column :label="t('home.notices')" min-width="180"><template #default="{row}"><el-button link type="primary" @click="detail(row)">{{ row.noticeTitle }}</el-button></template></el-table-column><el-table-column :label="t('home.noticeType')" width="110"><template #default="{row}"><DictTag :options="types" :value="row.noticeType ?? ''" /></template></el-table-column><el-table-column prop="createTime" :label="t('home.time')" min-width="160" /></el-table></ResourceState></section>
<section class="page-card"><h2>{{ t('home.map') }}</h2><ResourceState :status="model.devices.status" :error="model.devices.error" @retry="model.loadDevices"><DeviceMap :devices="model.devices.data ?? []" /></ResourceState></section></div>
<section class="page-card"><div class="page-heading"><h2>{{ t('home.server') }}</h2><el-button @click="model.loadServer">{{ t('app.refresh') }}</el-button></div><ResourceState :status="model.server.status" :error="model.server.error" @retry="model.loadServer"><div v-if="model.server.data" class="server-charts"><MetricChart :title="t('home.cpu')" :used="number(model.server.data.cpu?.used) + number(model.server.data.cpu?.sys)" :free="number(model.server.data.cpu?.free)" /><MetricChart :title="t('home.memory')" :used="number(model.server.data.mem?.used)" :free="number(model.server.data.mem?.free)" /><MetricChart :title="t('home.disk')" :used="number(model.server.data.sysFiles?.[0]?.used)" :free="number(model.server.data.sysFiles?.[0]?.free)" /></div>
<ServerDetails v-if="model.server.data" :server="model.server.data" /></ResourceState></section>
<section class="page-card resource-links"><a href="https://fastbee.cn/doc" target="_blank" rel="noopener noreferrer">{{ t('home.docs') }}</a><a href="https://fastbee.cn" target="_blank" rel="noopener noreferrer">{{ t('home.website') }}</a><el-popover trigger="click" width="240"><img :src="mobileQr" :alt="t('home.mobile')" style="width:100%;height:auto" /><template #reference><el-button link type="primary">{{ t('home.mobile') }}</el-button></template></el-popover></section>
<el-dialog v-model="noticeOpen" :title="notice.data?.noticeTitle ?? t('home.notices')" destroy-on-close><ResourceState :status="notice.status" :error="notice.error"><RichText :content="notice.data?.noticeContent ?? ''" /></ResourceState></el-dialog>
</div></template>
<style scoped>.statistics{display:grid;grid-template-columns:repeat(6,minmax(0,1fr));gap:16px}.stat{display:flex;flex-direction:column;gap:12px;border-right:1px solid var(--el-border-color-light);padding:0 16px;overflow-wrap:anywhere}.stat:last-child{border:0}.stat strong{font-size:24px;line-height:32px;font-weight:600}.stat span{color:var(--el-text-color-secondary)}.dashboard-columns{display:grid;grid-template-columns:1fr 1fr;gap:12px}.server-charts{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:16px}.resource-links{display:flex;gap:24px;flex-wrap:wrap}@media(max-width:1200px){.dashboard-columns{grid-template-columns:1fr}.statistics{grid-template-columns:repeat(3,minmax(0,1fr))}}@media(max-width:768px){.statistics{grid-template-columns:repeat(2,minmax(0,1fr))}.server-charts{grid-template-columns:1fr}.stat{padding:0 8px}}</style>
