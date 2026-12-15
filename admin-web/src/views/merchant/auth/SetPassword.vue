<script setup lang="ts">
import { ElMessage } from 'element-plus'
import { useRoute, useRouter } from 'vue-router'
import { safeMerchantRedirect } from '@/utils/loginTicket'
import { useMerchantContextStore } from '@/stores/useMerchantContextStore'
import AuthShell from './AuthShell.vue'
import PasswordForm from './PasswordForm.vue'

// 首次登录（账号还没有密码，例如入驻审核通过时创建的老板账号）：设置密码后才能进入后台
const route = useRoute()
const router = useRouter()
const store = useMerchantContextStore()

async function done() {
  ElMessage.success('密码已设置，下次可以用手机号 + 密码登录')
  await router.replace(safeMerchantRedirect(route.query.redirect))
}

async function logout() {
  store.reset()
  await router.replace({ name: 'merchant-login' })
}
</script>

<template>
  <AuthShell
    title="设置登录密码"
    :subtitle="`欢迎，${store.context?.staff.name ?? ''}。这是你第一次登录${store.context ? `「${store.context.merchant.name}」` : ''}，请先设置登录密码。`"
  >
    <PasswordForm :need-old="false" submit-text="设置密码并进入后台" @done="done" />
    <el-button class="later" text @click="logout">换个账号登录</el-button>
  </AuthShell>
</template>

<style scoped>
.later {
  margin-top: 8px;
}
</style>
