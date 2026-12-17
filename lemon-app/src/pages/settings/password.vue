<script setup lang="ts">
import { reactive, ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import * as authApi from '@/api/auth'
import { usePageTheme } from '@/utils/settings'

/** 小程序：页面配色（深浅色 / 后台配色），见 utils/settings.ts */
const themeStyle = usePageTheme()

/**
 * 设置 / 修改密码：已有密码要输入原密码；还没有密码的（如小程序授权登录的用户）直接设置。
 * 忘了原密码就退出登录，在登录页用「忘记密码」短信找回。
 */
const hasPassword = ref(true)
const mustChange = ref(false)
const form = reactive({ old: '', password: '', confirm: '' })
const showOld = ref(false)
const showPwd = ref(false)
const showConfirm = ref(false)
const saving = ref(false)

onLoad(async () => {
  const me = await authApi.getMe()
  hasPassword.value = !!me.hasPassword
  mustChange.value = !!me.mustChangePassword
  uni.setNavigationBarTitle({ title: hasPassword.value ? '修改密码' : '设置密码' })
})

function toast(title: string) {
  uni.showToast({ title, icon: 'none' })
}

async function save() {
  if (hasPassword.value && !form.old) return toast(mustChange.value ? '请输入管理员给你的临时密码' : '请输入原密码')
  if (form.password.length < 6) return toast('新密码至少 6 位')
  if (form.password !== form.confirm) return toast('两次输入的密码不一致')
  saving.value = true
  try {
    await authApi.changePassword({ oldPassword: hasPassword.value ? form.old : undefined, password: form.password })
    uni.showToast({ title: '密码已保存', icon: 'success' })
    setTimeout(() => {
      if (getCurrentPages().length > 1) uni.navigateBack()
      else uni.switchTab({ url: '/pages/index/index' })
    }, 800)
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <!-- #ifdef MP-WEIXIN -->
  <page-meta :page-style="themeStyle" />
  <!-- #endif -->
  <view class="page">
    <view class="muted desc">
      {{
        mustChange
          ? '你的密码已由管理员重置，请输入临时密码，再设置一个自己的新密码。'
          : hasPassword
            ? '修改后其他设备上的登录会退出。忘了原密码可以退出登录，在登录页点「忘记密码」用短信找回。'
            : '设置后可以在网页上用手机号或用户名 + 密码登录。'
      }}
    </view>
    <view class="form-card">
      <view v-if="hasPassword" class="field-row">
        <text class="field-label">{{ mustChange ? '临时密码' : '原密码' }}</text>
        <input v-model="form.old" class="field-input" placeholder-class="ph" :password="!showOld" maxlength="32" :placeholder="mustChange ? '请输入临时密码' : '请输入原密码'" />
        <view class="eye-btn" @click="showOld = !showOld">
          <view class="ic" :class="showOld ? 'ic-eye' : 'ic-eye-off'" />
        </view>
      </view>
      <view class="field-row">
        <text class="field-label">新密码</text>
        <input v-model="form.password" class="field-input" placeholder-class="ph" :password="!showPwd" maxlength="32" placeholder="至少 6 位" />
        <view class="eye-btn" @click="showPwd = !showPwd">
          <view class="ic" :class="showPwd ? 'ic-eye' : 'ic-eye-off'" />
        </view>
      </view>
      <view class="field-row">
        <text class="field-label">确认</text>
        <input v-model="form.confirm" class="field-input" placeholder-class="ph" :password="!showConfirm" maxlength="32" placeholder="再输入一次新密码" />
        <view class="eye-btn" @click="showConfirm = !showConfirm">
          <view class="ic" :class="showConfirm ? 'ic-eye' : 'ic-eye-off'" />
        </view>
      </view>
    </view>
    <button class="submit" :loading="saving" :disabled="saving" @click="save">保存</button>
  </view>
</template>

<style lang="scss" scoped>
.page {
  padding: 28rpx 32rpx 48rpx;
}
.desc {
  margin-bottom: 24rpx;
  font-size: 24rpx;
  color: $lemon-muted-light;
  line-height: 1.6;
}
.form-card {
  background: $lemon-surface;
  border-radius: $lemon-radius;
  padding: 0 28rpx;
}
.field-row {
  display: flex;
  align-items: center;
  gap: 20rpx;
  min-height: 100rpx;
  border-bottom: 1px solid $lemon-line;
}
.field-row:last-child {
  border-bottom: none;
}
.field-label {
  width: 120rpx;
  flex-shrink: 0;
  font-size: 28rpx;
  font-weight: 500;
  color: $lemon-text;
}
.field-input {
  flex: 1;
  min-width: 0;
  height: 100rpx;
  font-size: 29rpx;
  color: $lemon-text;
}
.ph {
  color: $lemon-muted-light;
}
.eye-btn {
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  width: 64rpx;
  height: 64rpx;
  margin-right: -12rpx;
}
.eye-btn:active {
  opacity: 0.65;
}
.submit {
  margin-top: 40rpx;
  height: 92rpx;
  line-height: 92rpx;
  background: $lemon-btn-bg;
  color: $lemon-btn-fg;
  border-radius: 999rpx;
  font-size: 29rpx;
  font-weight: 500;
}
</style>
