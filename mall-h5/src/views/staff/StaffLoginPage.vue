<script setup lang="ts">
import { showSuccessToast } from 'vant'
import { computed, onBeforeUnmount, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  staffGetMeContext,
  staffPasswordLogin,
  staffSelectMerchant,
  staffSendSmsCode,
  staffSmsLogin,
} from '@/api/staffAuth'
import { setCachedStaffContext, setStaffToken } from '@/api/staffSession'
import { useCountdown } from '@/composables/useCountdown'
import { safeStaffRedirect } from '@/router'
import type { MerchantOption, MerchantSession } from '@/types/staff'
import { staffRoleLabel } from '@/utils/orderDisplay'

const props = defineProps<{ shopCode: string }>()

const route = useRoute()
const router = useRouter()
const smsCountdown = useCountdown()

type LoginMode = 'password' | 'sms'

const mode = ref<LoginMode>('password')
const phone = ref('')
const password = ref('')
const showPassword = ref(false)
const smsCode = ref('')
const sendingCode = ref(false)
const submitting = ref(false)
const errorMessage = ref('')

// 多商户选择状态
const pendingTicket = ref<string | null>(null)
const merchantOptions = ref<MerchantOption[]>([])
const selectingMerchantId = ref<string | null>(null)

const cleanPhone = computed(() => phone.value.replace(/\D/g, '').slice(0, 11))
const canSendSms = computed(
  () => /^1\d{10}$/.test(cleanPhone.value) && !sendingCode.value && smsCountdown.remaining.value === 0,
)
const canSubmit = computed(() => {
  if (!/^1\d{10}$/.test(cleanPhone.value) || submitting.value) return false
  if (mode.value === 'password') return password.value.length > 0
  return /^\d{6}$/.test(smsCode.value.trim())
})

async function finishSession(session: MerchantSession) {
  setStaffToken(session.token)
  try {
    const ctx = await staffGetMeContext()
    setCachedStaffContext(ctx)
  } catch {
    // 首页加载时会兜底重拉上下文
  }
  showSuccessToast('登录成功')
  const target = safeStaffRedirect(route.query.redirect, props.shopCode)
  await router.replace(target)
}

async function handleSendSms() {
  if (!canSendSms.value) return
  sendingCode.value = true
  errorMessage.value = ''
  try {
    const res = await staffSendSmsCode(cleanPhone.value)
    smsCountdown.start(res.retryAfterSeconds > 0 ? res.retryAfterSeconds : 60)
    showSuccessToast('验证码已发送')
  } catch (err) {
    errorMessage.value = err instanceof Error && err.message ? err.message : '发送验证码失败，请稍后重试'
  } finally {
    sendingCode.value = false
  }
}

async function handleSubmit() {
  if (!canSubmit.value) return
  submitting.value = true
  errorMessage.value = ''
  try {
    const rsp =
      mode.value === 'password'
        ? await staffPasswordLogin(cleanPhone.value, password.value)
        : await staffSmsLogin(cleanPhone.value, smsCode.value.trim())

    if (rsp.session) {
      await finishSession(rsp.session)
      return
    }
    if (rsp.ticket && rsp.merchants.length > 0) {
      // 如果正好命中当前路径的 shopCode 且可进入，仍然展示列表让员工确认或直接选择
      pendingTicket.value = rsp.ticket
      merchantOptions.value = rsp.merchants
      return
    }
    errorMessage.value = '当前账号暂无可进入的商户'
  } catch (err) {
    errorMessage.value = err instanceof Error && err.message ? err.message : '登录失败，请检查账号信息'
  } finally {
    submitting.value = false
  }
}

async function handleSelectMerchant(option: MerchantOption) {
  if (!option.selectable || !pendingTicket.value || selectingMerchantId.value) return
  selectingMerchantId.value = option.merchantId
  errorMessage.value = ''
  try {
    const session = await staffSelectMerchant(pendingTicket.value, option.merchantId)
    await finishSession(session)
  } catch (err) {
    errorMessage.value = err instanceof Error && err.message ? err.message : '进入商户失败，请重试'
  } finally {
    selectingMerchantId.value = null
  }
}

function resetMerchantSelection() {
  pendingTicket.value = null
  merchantOptions.value = []
  errorMessage.value = ''
}

onBeforeUnmount(() => {
  smsCountdown.stop()
})
</script>

<template>
  <div class="staff-login-page">
    <header class="brand-header">
      <div class="brand-logo" aria-hidden="true">
        <van-icon name="shop-o" size="26" color="var(--brand)" />
      </div>
      <div class="brand-copy">
        <h1 class="brand-title">移动核销工作台</h1>
        <p class="brand-sub">店员 / 店长快捷自提核销端</p>
      </div>
    </header>

    <main class="main">
      <!-- 第一步：登录表单 -->
      <section v-if="!pendingTicket" class="card">
        <div class="card-head">
          <h2 class="card-title">店员账号登录</h2>
          <div class="mode-switch">
            <button
              type="button"
              class="mode-btn"
              :class="{ active: mode === 'password' }"
              @click="mode = 'password'; errorMessage = ''"
            >
              密码登录
            </button>
            <button
              type="button"
              class="mode-btn"
              :class="{ active: mode === 'sms' }"
              @click="mode = 'sms'; errorMessage = ''"
            >
              验证码登录
            </button>
          </div>
        </div>

        <form class="form" @submit.prevent="handleSubmit">
          <label class="field-group">
            <span class="field-label">手机号</span>
            <input
              v-model="phone"
              type="tel"
              inputmode="numeric"
              maxlength="11"
              placeholder="请输入员工手机号"
              class="field-input"
              data-testid="staff-phone-input"
            />
          </label>

          <label v-if="mode === 'password'" class="field-group">
            <span class="field-label">登录密码</span>
            <div class="input-with-action">
              <input
                v-model="password"
                :type="showPassword ? 'text' : 'password'"
                maxlength="64"
                placeholder="请输入登录密码"
                class="field-input inner-input"
                data-testid="staff-password-input"
              />
              <button
                type="button"
                class="input-action-btn"
                @click="showPassword = !showPassword"
              >
                {{ showPassword ? '隐藏' : '显示' }}
              </button>
            </div>
          </label>

          <label v-else class="field-group">
            <span class="field-label">短信验证码</span>
            <div class="input-with-action">
              <input
                v-model="smsCode"
                type="text"
                inputmode="numeric"
                maxlength="6"
                placeholder="请输入 6 位验证码"
                class="field-input inner-input"
                data-testid="staff-sms-input"
              />
              <button
                type="button"
                class="input-action-btn"
                :disabled="!canSendSms"
                @click="handleSendSms"
              >
                {{ smsCountdown.remaining.value > 0 ? `${smsCountdown.remaining.value}s` : '获取验证码' }}
              </button>
            </div>
          </label>

          <div v-if="errorMessage" class="error-banner" role="alert">{{ errorMessage }}</div>

          <van-button
            type="primary"
            block
            round
            native-type="submit"
            class="submit-btn"
            :loading="submitting"
            :disabled="!canSubmit"
          >
            登录核销工作台
          </van-button>
        </form>
      </section>

      <!-- 第二步：多商户选择 -->
      <section v-else class="card" data-testid="merchant-select-card">
        <div class="card-head">
          <h2 class="card-title">选择要进入的商户</h2>
          <button type="button" class="back-link" @click="resetMerchantSelection">返回重登</button>
        </div>

        <div v-if="errorMessage" class="error-banner" role="alert">{{ errorMessage }}</div>

        <div class="merchant-list">
          <button
            v-for="item in merchantOptions"
            :key="item.merchantId"
            type="button"
            class="merchant-item"
            :class="{
              disabled: !item.selectable,
              matched: item.shopCode === shopCode,
            }"
            :disabled="!item.selectable || selectingMerchantId !== null"
            @click="handleSelectMerchant(item)"
          >
            <div class="merchant-main">
              <div class="merchant-name-row">
                <span class="merchant-name">{{ item.name }}</span>
                <span class="role-tag">{{ staffRoleLabel(item.role) }}</span>
              </div>
              <div class="merchant-sub">
                <span>编码：{{ item.shopCode }}</span>
                <span v-if="item.planExpired" class="warn-tag">套餐已到期</span>
                <span v-if="!item.selectable && item.reason" class="reason-tag">{{ item.reason }}</span>
              </div>
            </div>
            <van-loading v-if="selectingMerchantId === item.merchantId" size="16" />
            <van-icon v-else-if="item.selectable" name="arrow" color="var(--sub)" />
          </button>
        </div>
      </section>

      <section class="hint-card">
        <span class="hint-badge">登录后自动显示所属门店</span>
        <p class="hint-text">
          仅可核销有权限门店的「待自提」订单，非本店核销码将自动拦截提示。店员登录态与顾客端完全隔离。
        </p>
      </section>
    </main>
  </div>
</template>

<style scoped>
.staff-login-page {
  min-height: 100vh;
  background: var(--bg);
  color: var(--text);
}

.brand-header {
  background: var(--brand-header-gradient);
  color: var(--on-brand);
  padding: 36px 20px 56px;
  display: flex;
  align-items: center;
  gap: 14px;
}

.brand-logo {
  width: 50px;
  height: 50px;
  border-radius: 14px;
  background: var(--card);
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.brand-title {
  margin: 0;
  font-size: 20px;
  font-weight: 800;
}

.brand-sub {
  margin: 4px 0 0;
  font-size: 13px;
  opacity: 0.9;
}

.main {
  margin-top: -32px;
  padding: 0 16px 28px;
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.card {
  background: var(--card);
  border-radius: 16px;
  padding: 20px 16px;
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.card-title {
  margin: 0;
  font-size: 18px;
  font-weight: 700;
  color: var(--text);
}

.mode-switch {
  display: inline-flex;
  background: var(--fill);
  border-radius: 8px;
  padding: 2px;
}

.mode-btn {
  border: 0;
  background: transparent;
  padding: 4px 10px;
  border-radius: 6px;
  font-size: 12px;
  color: var(--sub);
  cursor: pointer;
}

.mode-btn.active {
  background: var(--card);
  color: var(--brand);
  font-weight: 600;
}

.form {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.field-group {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.field-label {
  font-size: 13px;
  font-weight: 600;
  color: var(--text2);
}

.field-input {
  width: 100%;
  box-sizing: border-box;
  height: 44px;
  padding: 0 12px;
  border: 1px solid var(--line);
  border-radius: 10px;
  background: var(--fill);
  font-size: 15px;
  color: var(--text);
  outline: none;
}

.field-input:focus {
  border-color: var(--brand);
  background: var(--card);
}

.input-with-action {
  display: flex;
  align-items: center;
  border: 1px solid var(--line);
  border-radius: 10px;
  background: var(--fill);
  padding-right: 10px;
}

.input-with-action:focus-within {
  border-color: var(--brand);
  background: var(--card);
}

.inner-input {
  border: 0;
  background: transparent;
  flex: 1;
}

.inner-input:focus {
  border: 0;
  background: transparent;
}

.input-action-btn {
  border: 0;
  background: transparent;
  color: var(--brand);
  font-size: 13px;
  font-weight: 600;
  padding: 4px 6px;
  cursor: pointer;
  flex-shrink: 0;
}

.input-action-btn:disabled {
  color: var(--strike);
  cursor: not-allowed;
}

.error-banner {
  padding: 8px 12px;
  border-radius: 8px;
  background: var(--danger-soft);
  color: var(--danger);
  font-size: 12px;
  line-height: 18px;
}

.submit-btn {
  height: 44px;
  font-size: 15px;
  font-weight: 700;
}

.back-link {
  border: 0;
  background: transparent;
  color: var(--brand);
  font-size: 13px;
  cursor: pointer;
}

.merchant-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.merchant-item {
  width: 100%;
  text-align: left;
  border: 1px solid var(--line);
  background: var(--fill);
  border-radius: 12px;
  padding: 12px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  cursor: pointer;
}

.merchant-item.matched {
  border-color: var(--brand-border);
  background: var(--brand-soft);
}

.merchant-item.disabled {
  opacity: 0.55;
  cursor: not-allowed;
}

.merchant-main {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.merchant-name-row {
  display: flex;
  align-items: center;
  gap: 6px;
}

.merchant-name {
  font-size: 15px;
  font-weight: 700;
  color: var(--text);
}

.role-tag {
  padding: 1px 6px;
  border-radius: 4px;
  background: var(--card);
  color: var(--brand);
  font-size: 11px;
  font-weight: 600;
}

.merchant-sub {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
  color: var(--sub);
}

.warn-tag {
  color: var(--warning-text);
}

.reason-tag {
  color: var(--danger);
}

.hint-card {
  border: 1px dashed var(--line);
  border-radius: 14px;
  background: var(--card);
  padding: 14px;
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 8px;
}

.hint-badge {
  padding: 3px 10px;
  border-radius: 10px;
  background: var(--success-soft);
  color: var(--success);
  font-size: 12px;
  font-weight: 600;
}

.hint-text {
  margin: 0;
  font-size: 12px;
  color: var(--text2);
  line-height: 19px;
}
</style>
