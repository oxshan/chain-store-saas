<script setup lang="ts">
import type { FormInstance, FormRules } from 'element-plus'
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ApiError } from '@/api'
import { platformApi } from '@/api/platform'
import { setAdminName, setToken } from '@/api/session'

const route = useRoute()
const router = useRouter()
const formRef = ref<FormInstance>()
const form = reactive({ username: '', password: '' })
const rules: FormRules = {
  username: [{ required: true, message: '请输入管理员账号', trigger: 'blur' }],
  password: [{ required: true, message: '请输入登录密码', trigger: 'blur' }],
}
const submitting = ref(false)
const error = ref('')

async function login() {
  if (!(await formRef.value?.validate().catch(() => false))) {
    return
  }
  submitting.value = true
  error.value = ''
  try {
    const result = await platformApi.login(form.username.trim(), form.password)
    setToken('platform', result.token)
    setAdminName(result.admin.name || result.admin.username)
    const redirect = typeof route.query.redirect === 'string' ? route.query.redirect : ''
    // 只接受站内的平台后台路径，避免被带参数的链接跳到别的站点
    await router.replace(redirect.startsWith('/platform') ? redirect : { name: 'platform-home' })
  } catch (e) {
    // 账号或密码错误、被锁定：在表单里就地提示
    error.value = e instanceof ApiError ? e.message : '登录失败，请稍后再试'
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <div class="login">
    <div class="card">
      <span class="badge">平台运营后台 · 独立入口</span>
      <h1>平台管理员登录</h1>
      <p class="sub">仅限平台运营与审核人员使用</p>
      <el-form ref="formRef" :model="form" :rules="rules" label-position="top" size="large" @submit.prevent="login">
        <el-form-item label="管理员账号" prop="username">
          <el-input v-model="form.username" autocomplete="username" maxlength="64" placeholder="请输入管理员账号" />
        </el-form-item>
        <el-form-item label="登录密码" prop="password">
          <el-input
            v-model="form.password"
            type="password"
            show-password
            autocomplete="current-password"
            maxlength="128"
            placeholder="请输入登录密码"
          />
        </el-form-item>
        <el-alert v-if="error" class="error" type="error" :title="error" :closable="false" show-icon />
        <el-button class="submit" type="primary" native-type="submit" :loading="submitting">登录平台运营后台</el-button>
      </el-form>
      <p class="note">平台后台与商户后台使用两套独立的登录入口；审核、停用、改套餐等操作均记入审计日志。</p>
    </div>
  </div>
</template>

<style scoped>
.login {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 24px;
  background: var(--cs-brand-gradient);
}
.card {
  width: 440px;
  max-width: 100%;
  padding: 40px 36px 32px;
  border-radius: 12px;
  background: var(--el-color-white);
  box-shadow: var(--cs-login-card-shadow);
}
.badge {
  display: inline-block;
  padding: 3px 10px;
  border-radius: 4px;
  background: var(--el-color-primary-light-9);
  color: var(--el-color-primary);
  font-size: 12px;
  font-weight: 600;
}
h1 {
  margin: 14px 0 4px;
  font-size: 24px;
  color: var(--el-text-color-primary);
}
.sub {
  margin: 0 0 24px;
  color: var(--el-text-color-regular);
  font-size: 13px;
}
.error {
  margin-bottom: 16px;
}
.submit {
  width: 100%;
}
.note {
  margin: 20px 0 0;
  padding: 12px;
  border-radius: 6px;
  background: var(--el-bg-color-page);
  color: var(--el-text-color-regular);
  font-size: 12px;
  line-height: 1.6;
}
</style>
