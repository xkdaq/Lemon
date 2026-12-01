<script setup lang="ts">
import { progress } from '@/utils/progress'
</script>

<template>
  <div class="top-progress" :class="{ on: progress.visible }">
    <div class="bar" :style="{ width: `${progress.percent}%` }" />
  </div>
</template>

<style scoped>
.top-progress {
  position: fixed;
  top: 0;
  left: 0;
  right: 0;
  height: 2px;
  z-index: 3000;
  pointer-events: none;
  opacity: 0;
  transition: opacity 0.25s;
}
.top-progress.on {
  opacity: 1;
}
.bar {
  height: 100%;
  background: var(--el-color-primary);
  box-shadow: 0 0 8px var(--el-color-primary-light-3);
  transition: width 0.2s ease;
}
</style>
