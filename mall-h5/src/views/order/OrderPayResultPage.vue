<script setup lang="ts">
import { showToast } from 'vant'
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { fetchOrderPaymentStatus } from '@/api/payment'
import { useCountdown } from '@/composables/useCountdown'
import type { OrderPaymentStatus } from '@/types/payment'
import { validOrderId } from '@/utils/order'
import {
  calcRemainingSeconds,
  formatCountdownMmSs,
  formatExpectedShipDate,
  formatFenFixed,
  formatPickupSchedule,
  isValidShopCode,
} from '@/utils/payment'

const POLL_INTERVAL_MS = 2000
const MAX_POLL_ATTEMPTS = 5

const props = defineProps<{
  shopCode: string
  payOrderId: string
}>()

const router = useRouter()
const countdown = useCountdown()

const loading = ref(true)
const refreshing = ref(false)
const errorMessage = ref('')
const status = ref<OrderPaymentStatus | null>(null)
const pollCount = ref(0)
const polling = ref(false)

let pollTimer: ReturnType<typeof setTimeout> | undefined
let activeController: AbortController | null = null
let unmounted = false

const payAmountText = computed(() => formatFenFixed(status.value?.payAmount ?? 0))
const isZeroOrder = computed(() => status.value?.payAmount === 0)
const successTitle = computed(() => (isZeroOrder.value ? '零元订单已支付' : '支付成功'))
const isPickup = computed(() => status.value?.fulfillmentType === 'PICKUP')
const countdownText = computed(() => formatCountdownMmSs(countdown.remaining.value))
const pickupScheduleText = computed(() =>
  formatPickupSchedule(status.value?.pickupDate, status.value?.pickupSlotStart, status.value?.pickupSlotEnd),
)
const expectedShipText = computed(() => formatExpectedShipDate(status.value?.expectedShipDate))

function stopPolling() {
  if (pollTimer !== undefined) {
    clearTimeout(pollTimer)
    pollTimer = undefined
  }
  polling.value = false
}

function abortActive() {
  if (activeController) {
    activeController.abort()
    activeController = null
  }
}

function applyStatus(data: OrderPaymentStatus) {
  status.value = data
  errorMessage.value = ''
  if (data.pollState === 'PENDING') {
    const left = calcRemainingSeconds(data.expiredAt)
    if (left > 0) {
      countdown.start(left)
    } else {
      countdown.stop()
    }
  } else {
    countdown.stop()
    stopPolling()
  }
}

function scheduleNextPoll() {
  if (unmounted || pollCount.value >= MAX_POLL_ATTEMPTS) {
    stopPolling()
    return
  }
  polling.value = true
  pollTimer = setTimeout(() => {
    pollTimer = undefined
    void runPollAttempt()
  }, POLL_INTERVAL_MS)
}

async function runPollAttempt() {
  if (unmounted || !isValidShopCode(props.shopCode) || !validOrderId(props.payOrderId)) {
    stopPolling()
    return
  }
  pollCount.value += 1
  const controller = new AbortController()
  activeController = controller
  try {
    const data = await fetchOrderPaymentStatus(props.shopCode, props.payOrderId, {
      sync: true,
      signal: controller.signal,
    })
    if (unmounted || controller.signal.aborted) return
    applyStatus(data)
    if (data.pollState === 'PENDING') {
      scheduleNextPoll()
    }
  } catch {
    if (unmounted || controller.signal.aborted) return
    scheduleNextPoll()
  }
}

async function loadInitial() {
  stopPolling()
  countdown.stop()
  abortActive()

  if (!isValidShopCode(props.shopCode) || !validOrderId(props.payOrderId)) {
    status.value = null
    errorMessage.value = '订单参数无效'
    loading.value = false
    return
  }

  loading.value = true
  errorMessage.value = ''
  pollCount.value = 0

  const controller = new AbortController()
  activeController = controller

  try {
    const data = await fetchOrderPaymentStatus(props.shopCode, props.payOrderId, {
      sync: true,
      signal: controller.signal,
    })
    if (unmounted || controller.signal.aborted) return
    applyStatus(data)
    if (data.pollState === 'PENDING') {
      scheduleNextPoll()
    }
  } catch (err) {
    if (unmounted || controller.signal.aborted) return
    errorMessage.value = err instanceof Error && err.message ? err.message : '加载支付结果失败，请稍后重试'
  } finally {
    if (!unmounted && activeController === controller) {
      loading.value = false
    }
  }
}

async function manualRefresh() {
  if (refreshing.value || !isValidShopCode(props.shopCode) || !validOrderId(props.payOrderId)) return
  stopPolling()
  abortActive()
  refreshing.value = true
  const controller = new AbortController()
  activeController = controller

  try {
    const data = await fetchOrderPaymentStatus(props.shopCode, props.payOrderId, {
      sync: true,
      signal: controller.signal,
    })
    if (unmounted || controller.signal.aborted) return
    applyStatus(data)
    if (data.pollState === 'PENDING') {
      showToast('暂未收到支付成功通知，请稍后再试')
    }
  } catch (err) {
    if (unmounted || controller.signal.aborted) return
    showToast(err instanceof Error && err.message ? err.message : '刷新状态失败，请稍后重试')
  } finally {
    if (!unmounted && activeController === controller) {
      refreshing.value = false
    }
  }
}

function retryPay() {
  stopPolling()
  void router.replace({
    name: 'order-pay',
    params: { shopCode: props.shopCode, payOrderId: props.payOrderId },
  })
}

function goHome() {
  stopPolling()
  if (isValidShopCode(props.shopCode)) {
    void router.replace({ name: 'shop-home', params: { shopCode: props.shopCode } })
  } else {
    void router.replace({ name: 'landing' })
  }
}

function openOrderDetail() {
  stopPolling()
  if (!isValidShopCode(props.shopCode)) return
  const shopOrderId = status.value?.shopOrderId
  if (validOrderId(shopOrderId)) {
    void router.push({
      name: 'order-detail',
      params: { shopCode: props.shopCode, shopOrderId },
    })
    return
  }
  void router.push({ name: 'order-list', params: { shopCode: props.shopCode } })
}

watch(
  () => [props.shopCode, props.payOrderId] as const,
  () => {
    void loadInitial()
  },
  { immediate: true },
)

onBeforeUnmount(() => {
  unmounted = true
  stopPolling()
  countdown.stop()
  abortActive()
})
</script>

<template>
  <div class="result-page">
    <van-nav-bar title="支付结果" left-arrow @click-left="goHome" />

    <div v-if="loading" class="state-box">
      <van-loading size="28" vertical>正在查询支付结果...</van-loading>
    </div>

    <div v-else-if="errorMessage" class="state-box">
      <van-empty image="error" :description="errorMessage">
        <div class="empty-actions">
          <van-button v-if="isValidShopCode(shopCode) && validOrderId(payOrderId)" round size="small" @click="loadInitial">
            重试
          </van-button>
          <van-button round size="small" type="primary" @click="goHome">返回店铺首页</van-button>
        </div>
      </van-empty>
    </div>

    <main v-else-if="status" class="content">
      <!-- 支付成功态（含 0 元单） -->
      <template v-if="status.pollState === 'SUCCESS'">
        <section class="hero-card">
          <div class="ok-circle" aria-hidden="true">
            <van-icon name="success" size="30" color="var(--success)" />
          </div>
          <h1 class="hero-title">{{ successTitle }}</h1>
          <div class="hero-amt"><small>¥</small>{{ payAmountText }}</div>
          <div class="hero-no">订单号：{{ status.shopOrderNo }}</div>
          <div class="btn-pair">
            <van-button class="btn-half" plain type="primary" round @click="goHome">返回店铺首页</van-button>
            <van-button class="btn-half" type="primary" round @click="openOrderDetail">查看订单详情</van-button>
          </div>
        </section>

        <section class="card">
          <div class="card-head">
            <span class="card-title">履约信息摘要</span>
            <span class="pill-brand">{{ isPickup ? '到店自提' : '快递配送' }}</span>
          </div>

          <template v-if="isPickup">
            <div class="kv-row">
              <span>自提门店</span>
              <strong>{{ status.pickupLocationName || '所选门店' }}</strong>
            </div>
            <div class="kv-row">
              <span>预约取货时间</span>
              <strong class="accent-text">{{ pickupScheduleText }}</strong>
            </div>
            <div class="code-box" role="button" tabindex="0" @click="openOrderDetail" @keydown.enter="openOrderDetail">
              <div>
                <div class="code-label">门店自提核销码</div>
                <div class="code-tip">核销码将在订单详情查看</div>
              </div>
              <span class="code-link">查看详情 &gt;</span>
            </div>
          </template>

          <template v-else>
            <div class="kv-row">
              <span>配送方式</span>
              <strong>快递配送</strong>
            </div>
            <div class="kv-row">
              <span>预计发货</span>
              <strong class="accent-text">{{ expectedShipText }}</strong>
            </div>
            <div class="express-note">商家发货后，可在订单详情中查看物流进度。</div>
          </template>
        </section>
      </template>

      <!-- 待确认 / 未支付态 -->
      <template v-else-if="status.pollState === 'PENDING'">
        <section class="pending-card">
          <div class="pending-top">
            <span class="pending-badge">
              <van-icon name="clock-o" size="13" />
              <span>支付待确认 / 未支付</span>
            </span>
            <span v-if="countdown.remaining.value > 0" class="countdown">剩余 {{ countdownText }}</span>
            <span v-else class="countdown">已超时</span>
          </div>

          <div class="pending-amount-row">
            <span class="pending-amount-label">待付金额</span>
            <span class="pending-amount"><small>¥</small>{{ payAmountText }}</span>
          </div>
          <div class="pending-order-no">订单号：{{ status.shopOrderNo }}</div>

          <p class="pending-desc">
            暂未收到微信支付成功通知，若您已完成扣款请稍后刷新；超时未支付订单将自动取消。
          </p>

          <div v-if="polling" class="poll-hint">
            <van-loading size="14" />
            <span>正在自动查询支付结果（{{ pollCount }}/{{ MAX_POLL_ATTEMPTS }}）</span>
          </div>

          <div class="pending-actions">
            <van-button round size="small" :loading="refreshing" @click="manualRefresh">刷新状态</van-button>
            <van-button round size="small" type="primary" @click="retryPay">重新支付</van-button>
          </div>
        </section>
      </template>

      <!-- 订单已取消 / 已关闭态 -->
      <template v-else>
        <section class="canceled-card">
          <div class="canceled-circle" aria-hidden="true">
            <van-icon name="cross" size="22" color="var(--sub)" />
          </div>
          <h1 class="canceled-title">订单已取消</h1>
          <p class="canceled-desc">订单已主动取消或超时未支付自动关闭，库存与优惠券已自动退回</p>
          <div class="hero-no">订单号：{{ status.shopOrderNo }}</div>
          <div class="canceled-actions">
            <van-button round class="btn-canceled-home" @click="goHome">返回店铺首页</van-button>
          </div>
        </section>
      </template>
    </main>
  </div>
</template>

<style scoped>
.result-page {
  min-height: 100vh;
  background: var(--bg);
  color: var(--text);
  display: flex;
  flex-direction: column;
}

.state-box {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 40px 16px;
}

.empty-actions {
  display: flex;
  gap: 10px;
}

.content {
  padding: 12px 12px 28px;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.hero-card {
  background: var(--card);
  border-radius: 14px;
  padding: 22px 16px 18px;
  display: flex;
  flex-direction: column;
  align-items: center;
  text-align: center;
  gap: 8px;
}

.ok-circle {
  width: 56px;
  height: 56px;
  border-radius: 50%;
  background: var(--success-soft);
  display: flex;
  align-items: center;
  justify-content: center;
}

.hero-title {
  margin: 0;
  font-size: 18px;
  font-weight: 700;
  color: var(--text);
}

.hero-amt {
  font-size: 28px;
  font-weight: 800;
  color: var(--brand);
}

.hero-amt small {
  font-size: 15px;
  font-weight: 700;
  margin-right: 2px;
}

.hero-no {
  font-size: 12px;
  color: var(--sub);
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
}

.btn-pair {
  width: 100%;
  display: flex;
  gap: 10px;
  margin-top: 8px;
}

.btn-half {
  flex: 1;
  height: 40px;
  font-size: 13px;
  font-weight: 600;
}

.card {
  background: var(--card);
  border-radius: 12px;
  padding: 14px;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.card-title {
  font-size: 14px;
  font-weight: 600;
}

.pill-brand {
  padding: 2px 8px;
  border-radius: 10px;
  background: var(--brand-soft);
  color: var(--brand);
  font-size: 11px;
  font-weight: 600;
}

.kv-row {
  display: flex;
  justify-content: space-between;
  gap: 12px;
  font-size: 12px;
  color: var(--text2);
}

.kv-row strong {
  color: var(--text);
  font-weight: 600;
  text-align: right;
}

.kv-row strong.accent-text {
  color: var(--brand);
}

.code-box {
  background: var(--fill);
  border: 1px dashed var(--brand-border);
  border-radius: 10px;
  padding: 10px 12px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  cursor: pointer;
}

.code-label {
  font-size: 11px;
  color: var(--sub);
  margin-bottom: 2px;
}

.code-tip {
  font-size: 13px;
  font-weight: 600;
  color: var(--text);
}

.code-link {
  font-size: 12px;
  font-weight: 600;
  color: var(--brand);
  flex-shrink: 0;
}

.express-note {
  font-size: 11px;
  color: var(--sub);
  padding-top: 6px;
  border-top: 1px solid var(--line);
}

.pending-card {
  background: var(--card);
  border-radius: 12px;
  padding: 16px 14px;
  border: 1px solid var(--warning-border);
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.pending-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.pending-badge {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 3px 9px;
  border-radius: 12px;
  background: var(--warning-soft);
  color: var(--warning-text);
  font-size: 12px;
  font-weight: 600;
}

.countdown {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: 12px;
  font-weight: 700;
  color: var(--brand);
}

.pending-amount-row {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
}

.pending-amount-label {
  font-size: 12px;
  color: var(--sub);
}

.pending-amount {
  font-size: 22px;
  font-weight: 800;
  color: var(--brand);
}

.pending-amount small {
  font-size: 13px;
  margin-right: 1px;
}

.pending-order-no {
  font-size: 12px;
  color: var(--sub);
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
}

.pending-desc {
  margin: 0;
  font-size: 12px;
  color: var(--text2);
  line-height: 18px;
}

.poll-hint {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  color: var(--sub);
}

.pending-actions {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
  margin-top: 2px;
}

.canceled-card {
  background: var(--card);
  border-radius: 12px;
  padding: 24px 16px 20px;
  border: 1px solid var(--line);
  display: flex;
  flex-direction: column;
  align-items: center;
  text-align: center;
  gap: 8px;
}

.canceled-circle {
  width: 48px;
  height: 48px;
  border-radius: 50%;
  background: var(--bg);
  display: flex;
  align-items: center;
  justify-content: center;
}

.canceled-title {
  margin: 0;
  font-size: 17px;
  font-weight: 700;
  color: var(--text);
}

.canceled-desc {
  margin: 0;
  font-size: 12px;
  color: var(--sub);
  line-height: 18px;
}

.canceled-actions {
  width: 100%;
  margin-top: 8px;
  display: flex;
  justify-content: center;
}

.btn-canceled-home {
  min-width: 156px;
  height: 38px;
  color: var(--text2);
  font-size: 13px;
  font-weight: 600;
}
</style>
