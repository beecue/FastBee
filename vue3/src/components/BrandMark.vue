<script setup lang="ts">
import mark from '../assets/brand.png';
</script>

<template>
  <span class="brand-mark" aria-hidden="true" :style="{ maskImage: 'url(' + mark + ')' }" />
</template>

<style scoped>
.brand-mark {
  display:inline-block;
  flex:none;
  width:1em;
  height:1em;
  background:currentColor;
  mask-position:center;
  mask-size:contain;
  mask-repeat:no-repeat;
}
</style>
