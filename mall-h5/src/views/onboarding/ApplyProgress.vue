<script setup lang="ts">
import { showFailToast, showSuccessToast } from 'vant'
import { computed, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ApiError } from '@/api'
import {
  APPLICATION_NOT_FOUND,
  SMS_CODE_INVALID,
  SMS_CODE_TOO_FREQUENT,
  onboardingApi,
  type ApplicationProgress,
} from '@/api/onboarding'
import { useCountdown } from '@/composables/useCountdown'
import { phoneError, smsCodeError } from '@/utils/validators'
import { setRejectedDraft } from './draft'
import OnboardingTabs from './OnboardingTabs.vue'
import { normalizePhone } from './validate'

// 入驻进度查询（原型 07b）：先用短信验证码确认手机号，再显示该手机号最近一次申请的进度。
// 没有验证码时什么申请资料都看不到。
const route = useRoute()
const router = useRouter()

const phone = ref(typeof route.query.phone === 'string' ? route.query.phone : '')
const code = ref('')
const phoneMessage = ref('')
const codeMessage = ref('')
const sending = ref(false)
const loading = ref(false)
const progress = ref<ApplicationProgress>()
const notFound = ref(false)
/** 刚提交完申请跳过来 */
const justSubmitted = route.query.submitted === '1'
const { remaining, start } = useCountdown()

const canSend = computed(() => !sending.value && remaining.value === 0)
const sendText = computed(() => (remaining.value > 0 ? `${remaining.value} 秒后重新获取` : '获取验证码'))

const time = (iso: string | null) => (iso ? iso.slice(5, 16).replace('T', ' ') : '')
const mask = (value: string) => `${value.slice(0, 3)}****${value.slice(7)}`
const modeText = (p: ApplicationProgress) => (p.businessMode === 'CHAIN' ? '连锁多门店' : '单店经营')

async function sendCode() {
  if (!canSend.value) return
  phone.value = normalizePhone(phone.value)
  phoneMessage.value = phoneError(phone.value)
  if (phoneMessage.value) return
  sending.value = true
  codeMessage.value = ''
  try {
    const result = await onboardingApi.sendProgressCode(phone.value)
    start(result.retryAfterSeconds)
    showSuccessToast('验证码已发送')
  } catch (e) {
    if (!(e instanceof ApiError)) throw e
    if (e.code === SMS_CODE_TOO_FREQUENT) {
      // 间隔没到：按服务端给的剩余秒数继续倒计时
      const data = e.data as { retryAfterSeconds?: number } | null
      start(typeof data?.retryAfterSeconds === 'number' ? data.retryAfterSeconds : 60)
    }
    phoneMessage.value = e.message
  } finally {
    sending.value = false
  }
}

async function query() {
  phone.value = normalizePhone(phone.value)
  phoneMessage.value = phoneError(phone.value)
  codeMessage.value = smsCodeError(code.value)
  if (phoneMessage.value || codeMessage.value || loading.value) return
  loading.value = true
  notFound.value = false
  progress.value = undefined
  try {
    progress.value = await onboardingApi.progress(phone.value, code.value)
  } catch (e) {
    if (!(e instanceof ApiError)) throw e
    if (e.code === APPLICATION_NOT_FOUND) {
      notFound.value = true
    } else if (e.code === SMS_CODE_INVALID) {
      codeMessage.value = e.message
    } else {
      showFailToast(e.message)
    }
  } finally {
    // 验证码只能用一次：不管结果如何都清掉，再查需要重新获取
    code.value = ''
    loading.value = false
  }
}

function resubmit() {
  const p = progress.value
  if (!p?.rejectedForm) return
  setRejectedDraft({ ...p.rejectedForm, rejectReason: p.rejectReason ?? '' })
  void router.push({ name: 'apply' })
}
</script>

<template>
  <div class="page">
    <van-nav-bar title="入驻进度查询" right-text="去申请" @click-right="router.push({ name: 'apply' })" />
    <OnboardingTabs active="progress" />

    <p v-if="justSubmitted && !progress" class="submitted">申请已提交，平台审核后可在这里查询结果。</p>

    <section class="card">
      <h2>短信验证查询</h2>
      <van-field
        v-model="phone"
        label="申请手机号"
        label-align="top"
        type="tel"
        maxlength="13"
        placeholder="申请时填写的联系手机号"
        :error-message="phoneMessage"
      />
      <van-field
        v-model="code"
        label="短信验证码"
        label-align="top"
        type="digit"
        maxlength="6"
        placeholder="6 位验证码"
        :error-message="codeMessage"
        @keyup.enter="query"
      >
        <template #button>
          <van-button size="small" round :disabled="!canSend" :loading="sending" @click="sendCode">{{ sendText }}</van-button>
        </template>
      </van-field>
      <div class="action">
        <van-button round block type="primary" :loading="loading" @click="query">验证并查询进度</van-button>
      </div>
    </section>

    <section v-if="notFound" class="card result">
      <p class="empty">没有查到这个手机号的入驻申请。</p>
      <van-button round size="small" :to="{ name: 'apply', query: { phone } }">去申请入驻</van-button>
    </section>

    <section v-else-if="progress" class="card result">
      <template v-if="progress.status === 'PENDING'">
        <div class="head">
          <span class="badge pending">审核中</span>
          <span class="when">提交于 {{ time(progress.submittedAt) }}</span>
        </div>
        <h3>{{ progress.shopName }} · {{ modeText(progress) }}</h3>
        <p class="note pending">平台正在审核资质，请耐心等待；可随时回到本页查询结果。</p>
      </template>
      <template v-else-if="progress.status === 'APPROVED'">
        <div class="head">
          <span class="badge approved">已通过</span>
          <span class="when">通过于 {{ time(progress.reviewedAt) }}</span>
        </div>
        <h3>{{ progress.shopName }} · {{ modeText(progress) }}</h3>
        <p class="meta">
          <template v-if="progress.shopCode">店铺入口 <b>/s/{{ progress.shopCode }}</b></template>
          <template v-if="progress.planName">
            · 套餐 <b>{{ progress.planName }}</b>（至 {{ progress.planExpireAt?.slice(0, 10) }}）
          </template>
        </p>
        <p class="note approved">店铺已开通，老板账号为 {{ mask(phone) }}，请前往 PC 端商户后台登录并配置门店。</p>
      </template>
      <template v-else>
        <div class="head">
          <span class="badge rejected">已驳回</span>
          <span class="when">驳回于 {{ time(progress.reviewedAt) }}</span>
        </div>
        <h3>{{ progress.shopName }} · {{ modeText(progress) }}</h3>
        <p class="note rejected">驳回原因：{{ progress.rejectReason }}</p>
        <div class="resubmit">
          <van-button round size="small" type="primary" @click="resubmit">修改并重新提交</van-button>
        </div>
      </template>
    </section>
  </div>
</template>

<style scoped>
.page {
  min-height: 100vh;
  padding-bottom: 24px;
  background: var(--bg);
  color: var(--text);
}
.card {
  margin: 0 12px 12px;
  padding: 14px 0 12px;
  border-radius: 12px;
  background: var(--card);
  overflow: hidden;
}
.card h2 {
  margin: 0 16px 6px;
  padding-left: 8px;
  border-left: 3px solid var(--brand);
  font-size: 15px;
  line-height: 1.2;
}
.submitted {
  margin: 0 12px 12px;
  padding: 10px 12px;
  border-radius: 10px;
  background: var(--success-soft);
  color: var(--success);
  font-size: 13px;
}
.action {
  padding: 12px 16px 0;
}
.result {
  padding: 14px 16px;
}
.empty {
  margin: 0 0 12px;
  color: var(--text2);
  font-size: 14px;
}
.head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.badge {
  padding: 2px 10px;
  border-radius: 999px;
  font-size: 12px;
  font-weight: 600;
}
.when {
  color: var(--sub);
  font-size: 12px;
}
h3 {
  margin: 10px 0 8px;
  font-size: 15px;
}
.meta {
  margin: 0 0 8px;
  color: var(--text2);
  font-size: 13px;
}
.note {
  margin: 0;
  padding: 10px 12px;
  border-radius: 8px;
  font-size: 13px;
  line-height: 1.6;
}
.pending {
  background: var(--warning-soft);
  color: var(--warning-text);
}
.approved {
  background: var(--success-soft);
  color: var(--success);
}
.rejected {
  background: var(--danger-soft);
  color: var(--danger);
}
.resubmit {
  display: flex;
  justify-content: flex-end;
  margin-top: 12px;
}
</style>
