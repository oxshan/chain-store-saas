<script setup lang="ts">
import { showSuccessToast } from 'vant'
import { computed, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ApiError } from '@/api'
import { AuthErrorCode, customerApi } from '@/api/customer'
import { setToken } from '@/api/session'
import { useCountdown } from '@/composables/useCountdown'
import { safeRedirect } from '@/router'
import { phoneError, smsCodeError } from '@/utils/validators'

// 手机号验证码登录。顾客账号是平台级的：在任意店铺登录后，其他店铺也是登录状态。
const props = defineProps<{ shopCode: string }>()
const route = useRoute()
const router = useRouter()
const api = computed(() => customerApi(props.shopCode))

const phone = ref('')
const code = ref('')
const phoneMessage = ref('')
const codeMessage = ref('')
const sending = ref(false)
const submitting = ref(false)
const { remaining, start } = useCountdown()

const canSend = computed(() => !sending.value && remaining.value === 0)
const sendText = computed(() => (remaining.value > 0 ? `${remaining.value} 秒后重新获取` : '获取验证码'))

function retryAfter(error: ApiError): number {
  const data = error.data as { retryAfterSeconds?: number } | null
  return typeof data?.retryAfterSeconds === 'number' ? data.retryAfterSeconds : 60
}

async function sendCode() {
  if (!canSend.value) return
  phoneMessage.value = phoneError(phone.value)
  if (phoneMessage.value) return
  sending.value = true
  codeMessage.value = ''
  try {
    const result = await api.value.sendSmsCode(phone.value)
    start(result.retryAfterSeconds)
    showSuccessToast('验证码已发送')
  } catch (error) {
    if (!(error instanceof ApiError)) throw error
    if (error.code === AuthErrorCode.SMS_CODE_TOO_FREQUENT) {
      // 间隔没到：按服务端给的剩余秒数继续倒计时
      start(retryAfter(error))
    }
    phoneMessage.value = error.message
  } finally {
    sending.value = false
  }
}

async function submit() {
  phoneMessage.value = phoneError(phone.value)
  codeMessage.value = smsCodeError(code.value)
  if (phoneMessage.value || codeMessage.value || submitting.value) return
  submitting.value = true
  try {
    const result = await api.value.loginBySms(phone.value, code.value)
    setToken(result.token)
    await router.replace(safeRedirect(route.query.redirect, props.shopCode))
  } catch (error) {
    if (!(error instanceof ApiError)) throw error
    codeMessage.value = error.message
    if (error.code === AuthErrorCode.SMS_CODE_INVALID) {
      code.value = ''
    }
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <div class="page">
    <van-nav-bar title="登录" left-arrow @click-left="router.replace({ name: 'shop-home', params: { shopCode } })" />
    <div class="intro">
      <h1 class="title">手机号登录</h1>
      <p class="hint">未注册的手机号验证后自动注册</p>
    </div>
    <van-form class="form" @submit="submit">
      <van-cell-group inset>
        <van-field
          v-model.trim="phone"
          name="phone"
          label="手机号"
          type="tel"
          maxlength="11"
          placeholder="请输入手机号"
          autocomplete="tel"
          clearable
          :error-message="phoneMessage"
          @update:model-value="phoneMessage = ''"
        />
        <van-field
          v-model.trim="code"
          name="code"
          label="验证码"
          type="digit"
          maxlength="6"
          placeholder="6 位验证码"
          autocomplete="one-time-code"
          :error-message="codeMessage"
          @update:model-value="codeMessage = ''"
        >
          <template #button>
            <van-button
              class="send"
              size="small"
              type="primary"
              plain
              native-type="button"
              :disabled="!canSend"
              :loading="sending"
              @click="sendCode"
            >
              {{ sendText }}
            </van-button>
          </template>
        </van-field>
      </van-cell-group>
      <div class="actions">
        <van-button round block type="primary" native-type="submit" :loading="submitting" loading-text="登录中">登录</van-button>
      </div>
    </van-form>
    <p class="tip">验证码 5 分钟内有效；同一手机号 60 秒可获取一次，每天最多 10 次</p>
  </div>
</template>

<style scoped>
.page {
  min-height: 100vh;
  background: var(--bg);
}
.intro {
  padding: 28px 24px 20px;
}
.title {
  margin: 0 0 6px;
  font-size: 22px;
  font-weight: 700;
  color: var(--text);
}
.hint {
  margin: 0;
  font-size: 13px;
  color: var(--sub);
}
.send {
  min-width: 108px;
}
.actions {
  margin: 24px 16px 0;
}
.tip {
  margin: 16px 24px 0;
  font-size: 12px;
  line-height: 1.6;
  color: var(--sub);
  text-align: center;
}
</style>
