<script setup lang="ts">
import type { MiniApp } from '@/api/miniApp'

/** 「显示在」：选哪些端（小程序 / 网页端）显示；不选 = 全部 */
defineProps<{ apps: MiniApp[] }>()
const model = defineModel<number[]>({ required: true })
</script>

<template>
  <el-select v-model="model" multiple clearable placeholder="全部（小程序和网页端都显示）" style="width: 100%">
    <el-option v-for="a in apps" :key="a.id" :label="a.type === 2 ? `${a.name}（网页端）` : a.name" :value="a.id" />
  </el-select>
</template>
