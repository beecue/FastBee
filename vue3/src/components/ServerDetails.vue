<script setup lang="ts">
import type { ServerInfo } from '../types';
import { useServices } from '../core/services';
defineProps<{ server: ServerInfo }>();
const s = useServices();
</script>
<template><el-descriptions :column="2" border>
<el-descriptions-item :label="s.t('home.computer')">{{ server.sys?.computerName ?? s.t('app.unknown') }}</el-descriptions-item>
<el-descriptions-item :label="s.t('home.ip')">{{ server.sys?.computerIp ?? s.t('app.unknown') }}</el-descriptions-item>
<el-descriptions-item :label="s.t('home.os')">{{ server.sys?.osName ?? s.t('app.unknown') }}</el-descriptions-item>
<el-descriptions-item :label="s.t('home.architecture')">{{ server.sys?.osArch ?? s.t('app.unknown') }}</el-descriptions-item>
<el-descriptions-item :label="s.t('home.java')">{{ server.jvm?.name ?? s.t('app.unknown') }} {{ server.jvm?.version }}</el-descriptions-item>
<el-descriptions-item :label="s.t('home.started')">{{ server.jvm?.startTime ?? s.t('app.unknown') }}</el-descriptions-item>
<el-descriptions-item :label="s.t('home.uptime')">{{ server.jvm?.runTime ?? s.t('app.unknown') }}</el-descriptions-item>
<el-descriptions-item :label="s.t('home.cpuCores')">{{ server.cpu?.cpuNum ?? s.t('app.unknown') }}</el-descriptions-item>
<el-descriptions-item :label="s.t('home.totalMemory')">{{ server.mem?.total ?? s.t('app.unknown') }}</el-descriptions-item>
<el-descriptions-item :label="s.t('home.jvmUsed')">{{ server.jvm?.used ?? s.t('app.unknown') }}</el-descriptions-item>
<el-descriptions-item :label="s.t('home.jvmTotal')">{{ server.jvm?.total ?? s.t('app.unknown') }}</el-descriptions-item>
</el-descriptions></template>
