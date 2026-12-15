<script setup lang="ts">
import type { FormInstance, FormRules } from 'element-plus'
import { onBeforeUnmount, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ApiError } from '@/api'
import { safeMerchantRedirect, savePendingLogin } from '@/utils/loginTicket'
import { merchantAuthApi } from '@/api/merchantAuth'
import type { LoginResult } from '@/types/merchantAuth'
import { useMerchantContextStore } from '@/stores/useMerchantContextStore'

const route = useRoute()
const router = useRouter()
const store = useMerchantContextStore()

const PHONE = /^1[3-9]\d{9}$/
const mode = ref<'password' | 'sms'>('password')
const formRef = ref<FormInstance>()
const form = reactive({ phone: '', password: '', code: '' })
const rules: FormRules = {
  phone: [
    { required: true, message: '请输入手机号', trigger: 'blur' },
    { pattern: PHONE, message: '手机号格式不正确', trigger: 'blur' },
  ],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }],
  code: [
    { required: true, message: '请输入验证码', trigger: 'blur' },
    { pattern: /^\d{6}$/, message: '验证码是 6 位数字', trigger: 'blur' },
  ],
}
const submitting = ref(false)
const error = ref('')

// 获取验证码倒计时
const countdown = ref(0)
const sending = ref(false)
let timer: ReturnType<typeof setInterval> | undefined
function startCountdown(seconds: number) {
  countdown.value = seconds
  clearInterval(timer)
  timer = setInterval(() => {
    countdown.value -= 1
    if (countdown.value <= 0) {
      clearInterval(timer)
    }
  }, 1000)
}
onBeforeUnmount(() => clearInterval(timer))

async function sendCode() {
  if (!(await formRef.value?.validateField('phone').catch(() => false))) {
    return
  }
  sending.value = true
  error.value = ''
  try {
    store.reset()
    const { retryAfterSeconds } = await merchantAuthApi.sendCode(form.phone)
    startCountdown(retryAfterSeconds)
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '发送失败，请稍后再试'
    const wait = e instanceof ApiError ? (e.data as { retryAfterSeconds?: number } | null)?.retryAfterSeconds : undefined
    if (wait) {
      startCountdown(wait)
    }
  } finally {
    sending.value = false
  }
}

async function submit() {
  const fields = mode.value === 'password' ? ['phone', 'password'] : ['phone', 'code']
  if (!(await formRef.value?.validateField(fields).catch(() => false))) {
    return
  }
  submitting.value = true
  error.value = ''
  try {
    // 清掉可能过期的旧 token，免得登录请求被当成带了无效 token
    store.reset()
    const result =
      mode.value === 'password'
        ? await merchantAuthApi.login(form.phone, form.password)
        : await merchantAuthApi.loginBySms(form.phone, form.code)
    await afterLogin(result)
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '登录失败，请稍后再试'
  } finally {
    submitting.value = false
  }
}

async function afterLogin(result: LoginResult) {
  const redirect = safeMerchantRedirect(route.query.redirect)
  if (result.session) {
    store.startSession(result.session)
    await router.replace(result.passwordSet ? redirect : { name: 'merchant-set-password', query: { redirect } })
    return
  }
  if (!result.ticket) {
    error.value = '该账号没有可进入的商户'
    return
  }
  savePendingLogin({ ticket: result.ticket, passwordSet: result.passwordSet, merchants: result.merchants })
  await router.replace({ name: 'merchant-select', query: { redirect } })
}

function switchMode(next: 'password' | 'sms') {
  mode.value = next
  error.value = ''
  formRef.value?.clearValidate()
}
</script>

<template>
  <div class="page">
    <section class="brand">
      <div class="logo-row">
        <span class="logo">
          <svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
            <path d="M20 6 9 17l-5-5" />
          </svg>
        </span>
        <div>
          <div class="product">连锁开店 SaaS · 商家工作台</div>
          <div class="product-sub">多商户线上商城 + 门店自提核销管理后台</div>
        </div>
      </div>
      <div class="pitch">
        <span class="chip">连锁模式 · 独立库存 · 快递分包 · 到店核销</span>
        <h1>统一管商品，分店管履约</h1>
        <p>面向单店与连锁商户的一体化经营后台。总部维护商品库、会员与营销，各门店管理库存、自提排期核销与快递分包发货。</p>
        <div class="cards">
          <div class="card-mini">
            <strong>总部 + 门店权限隔离</strong>
            <span>老板 / 管理员看全部，店长、店员仅见本店数据</span>
          </div>
          <div class="card-mini">
            <strong>双履约与预订排期</strong>
            <span>支持快递分包发货与到店自提预约核销</span>
          </div>
        </div>
      </div>
      <div class="foot">商户后台独立登录入口（与平台后台隔离）</div>
    </section>

    <section class="panel">
      <div class="login-card">
        <h2>商户后台登录</h2>
        <p class="sub">支持手机号 + 密码或短信验证码登录</p>
        <div class="tabs" role="tablist">
          <button type="button" role="tab" :class="{ active: mode === 'password' }" @click="switchMode('password')">密码登录</button>
          <button type="button" role="tab" :class="{ active: mode === 'sms' }" @click="switchMode('sms')">短信验证码登录</button>
        </div>
        <el-form ref="formRef" :model="form" :rules="rules" label-position="top" size="large" @submit.prevent="submit">
          <el-form-item label="手机号" prop="phone">
            <el-input v-model="form.phone" maxlength="11" autocomplete="username" placeholder="请输入手机号" />
          </el-form-item>
          <el-form-item v-if="mode === 'password'" label="登录密码" prop="password">
            <el-input v-model="form.password" type="password" show-password maxlength="64" autocomplete="current-password" placeholder="请输入密码" />
          </el-form-item>
          <el-form-item v-else label="验证码" prop="code">
            <div class="code-row">
              <el-input v-model="form.code" maxlength="6" autocomplete="one-time-code" placeholder="6 位验证码" />
              <el-button :disabled="countdown > 0" :loading="sending" @click="sendCode">
                {{ countdown > 0 ? `${countdown} 秒后重发` : '获取验证码' }}
              </el-button>
            </div>
          </el-form-item>
          <el-alert v-if="error" class="error" type="error" :title="error" :closable="false" show-icon />
          <el-button class="submit" type="primary" native-type="submit" :loading="submitting">登录商家后台</el-button>
        </el-form>
        <div class="hint">
          <strong>首次登录：</strong>入驻审核通过后，用入驻时的联系人手机号选择「短信验证码登录」，登录后设置密码。
          老板 / 管理员登录后看到全部门店；店长 / 店员仅能看到所属门店的数据。
        </div>
      </div>
    </section>
  </div>
</template>

<style scoped>
.page {
  min-height: 100vh;
  display: flex;
}
.brand {
  flex: 1.2;
  min-width: 0;
  padding: 40px 56px;
  display: flex;
  flex-direction: column;
  color: var(--el-color-white);
  background: var(--cs-brand-gradient);
}
.logo-row {
  display: flex;
  align-items: center;
  gap: 12px;
}
.logo {
  width: 36px;
  height: 36px;
  border-radius: 9px;
  background: var(--el-color-primary);
  border: 1px solid var(--cs-on-brand-border-strong);
  display: grid;
  place-items: center;
}
.product {
  font-size: 18px;
  font-weight: 700;
}
.product-sub {
  font-size: 12px;
  opacity: 0.7;
  margin-top: 2px;
}
.pitch {
  flex: 1;
  display: flex;
  flex-direction: column;
  justify-content: center;
  max-width: 560px;
}
.chip {
  align-self: flex-start;
  padding: 4px 10px;
  border-radius: 4px;
  background: var(--cs-on-brand-fill-strong);
  font-size: 12px;
}
.pitch h1 {
  font-size: 34px;
  margin: 18px 0 12px;
}
.pitch p {
  margin: 0;
  font-size: 14px;
  line-height: 1.8;
  opacity: 0.85;
}
.cards {
  display: flex;
  gap: 14px;
  margin-top: 28px;
}
.card-mini {
  flex: 1;
  padding: 14px 16px;
  border-radius: 8px;
  background: var(--cs-on-brand-fill);
  border: 1px solid var(--cs-on-brand-border);
  display: flex;
  flex-direction: column;
  gap: 6px;
  font-size: 12px;
}
.card-mini strong {
  font-size: 14px;
}
.card-mini span {
  opacity: 0.75;
  line-height: 1.6;
}
.foot {
  font-size: 12px;
  opacity: 0.6;
}
.panel {
  flex: 1;
  min-width: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 40px 24px;
  background: var(--el-bg-color-page);
}
.login-card {
  width: 420px;
  max-width: 100%;
  padding: 32px 32px 24px;
  border-radius: 12px;
  background: var(--el-color-white);
  box-shadow: var(--el-box-shadow-light);
}
.login-card h2 {
  margin: 0;
  font-size: 22px;
  color: var(--el-text-color-primary);
}
.sub {
  margin: 6px 0 20px;
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
.tabs {
  display: flex;
  gap: 24px;
  border-bottom: 1px solid var(--el-border-color-lighter);
  margin-bottom: 20px;
}
.tabs button {
  border: 0;
  background: transparent;
  padding: 0 0 10px;
  font-size: 14px;
  color: var(--el-text-color-regular);
  cursor: pointer;
  border-bottom: 2px solid transparent;
  margin-bottom: -1px;
}
.tabs button.active {
  color: var(--el-color-primary);
  border-bottom-color: var(--el-color-primary);
  font-weight: 600;
}
.code-row {
  display: flex;
  gap: 10px;
  width: 100%;
}
.code-row .el-button {
  width: 120px;
  flex: none;
}
.error {
  margin-bottom: 16px;
}
.submit {
  width: 100%;
}
.hint {
  margin-top: 20px;
  padding: 12px;
  border-radius: 6px;
  background: var(--el-bg-color-page);
  color: var(--el-text-color-regular);
  font-size: 12px;
  line-height: 1.7;
}
@media (max-width: 900px) {
  .brand {
    display: none;
  }
}
</style>
