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
        <span class="mark">{{ brand.logoEmoji }}</span>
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
  background:
    radial-gradient(800px 400px at 15% 10%, rgba(255, 224, 102, 0.45), transparent 60%),
    radial-gradient(700px 420px at 90% 90%, rgba(64, 158, 255, 0.16), transparent 60%),
    #f6f7f9;
}
.login-card {
  width: 380px;
  padding: 36px 32px 28px;
  background: #fff;
  border: 1px solid var(--admin-border);
  border-radius: 16px;
  box-shadow: 0 12px 40px rgba(16, 24, 40, 0.08);
}
.brand {
  display: flex;
  align-items: center;
  gap: 14px;
  margin-bottom: 28px;
}
.mark {
  display: grid;
  place-items: center;
  width: 44px;
  height: 44px;
  border-radius: 12px;
  background: linear-gradient(135deg, #fff4bf, #ffe066);
  font-size: 24px;
}
.name {
  font-size: 19px;
  font-weight: 650;
}
.slogan {
  margin-top: 2px;
  font-size: 13px;
  color: var(--el-text-color-secondary);
}
.submit {
  width: 100%;
  margin-top: 6px;
  height: 42px;
  font-size: 15px;
  letter-spacing: 4px;
}
.icp {
  position: absolute;
  bottom: 16px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
  text-decoration: none;
}
</style>
