<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import type { FormInstance, FormRules } from 'element-plus'
import { useUserStore } from '@/stores/user'
import brand from '@/brand.json'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const icpNo = import.meta.env.VITE_ICP_NO
const logoUrl = `${import.meta.env.BASE_URL}icon-192.png`
const formRef = ref<FormInstance>()
const loading = ref(false)
const form = reactive({ username: '', password: '' })
const rules: FormRules = {
  username: [{ required: true, message: '请输入用户名', trigger: 'blur' }],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }],
}

async function submit() {
  await formRef.value?.validate()
  loading.value = true
  try {
    await userStore.login(form.username, form.password)
    router.replace((route.query.redirect as string) || '/')
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div class="login-page">
    <div class="login-card">
      <div class="brand">
        <img class="mark" :src="logoUrl" :alt="brand.name" />
        <div>
          <div class="name">{{ brand.adminName }}</div>
          <div class="slogan">{{ brand.slogan }}</div>
        </div>
      </div>
      <el-form ref="formRef" :model="form" :rules="rules" size="large" @keyup.enter="submit">
        <el-form-item prop="username">
          <el-input v-model="form.username" placeholder="用户名" prefix-icon="User" autocomplete="username" />
        </el-form-item>
        <el-form-item prop="password">
          <el-input v-model="form.password" type="password" placeholder="密码" prefix-icon="Lock" show-password autocomplete="current-password" />
        </el-form-item>
        <el-button type="primary" :loading="loading" class="submit" @click="submit">登 录</el-button>
      </el-form>
    </div>
    <a v-if="icpNo" class="icp" href="https://beian.miit.gov.cn/" target="_blank" rel="noopener">{{ icpNo }}</a>
  </div>
</template>

<style scoped>
.login-page {
  position: relative;
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 20px;
  box-sizing: border-box;
  background: var(--admin-page-bg);
}
.login-card {
  position: relative;
  width: 396px;
  max-width: 100%;
  padding: 36px 32px 30px;
  background: var(--admin-surface);
  border: 1px solid var(--admin-border);
  border-radius: 16px;
  box-shadow: 0 10px 36px rgba(24, 26, 24, 0.06);
  overflow: hidden;
  box-sizing: border-box;
}
.login-card::before {
  content: '';
  position: absolute;
  top: 0;
  left: 0;
  right: 0;
  height: 3.5px;
  background: var(--admin-spark);
}
.brand {
  display: flex;
  align-items: center;
  gap: 14px;
  margin-bottom: 28px;
}
.mark {
  display: block;
  width: 44px;
  height: 44px;
  border-radius: 11px;
  object-fit: cover;
  flex-shrink: 0;
}
.name {
  font-size: 18.5px;
  font-weight: 650;
  color: var(--admin-ink);
  letter-spacing: -0.2px;
}
.slogan {
  margin-top: 3px;
  font-size: 13px;
  color: var(--admin-muted);
}
.submit {
  width: 100%;
  margin-top: 8px;
  height: 44px;
  border-radius: 10px;
  font-size: 15px;
  font-weight: 600;
  letter-spacing: 4px;
}
.icp {
  position: absolute;
  bottom: 18px;
  font-size: 12px;
  color: var(--admin-muted);
  text-decoration: none;
  transition: color 0.15s;
}
.icp:hover {
  color: var(--admin-secondary);
}
</style>
