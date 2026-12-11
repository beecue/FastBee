<script setup lang="ts">
import { onMounted } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import { safeRedirect } from '../utils/security';
const route = useRoute(), router = useRouter();
onMounted(() => { const path = Array.isArray(route.params.path) ? route.params.path.join('/') : route.params.path; void router.replace({ path: safeRedirect('/' + path), query: route.query, hash: route.hash }); });
</script>
<template><span aria-busy="true" /></template>
