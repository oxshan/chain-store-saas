<script setup lang="ts">
import { showConfirmDialog, showToast } from 'vant'
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ApiError } from '@/api/http'
import { cancelOrder, createPayment, fetchOrderPaymentStatus } from '@/api/payment'
import { fetchShopPublicInfo } from '@/api/shop'
import { useCountdown } from '@/composables/useCountdown'
import type { OrderPaymentStatus } from '@/types/payment'
import { validOrderId } from '@/utils/order'
import {
  buildPayResultPath,
  calcRemainingSeconds,
  defaultNavigateToPayUrl,
  formatCountdownMmSs,
  formatFenFixed,
  isSafePayUrl,
  isValidShopCode,
  resolvePayUrlRedirect,
  type PayUrlNavigator,
} from '@/utils/payment'

const props = withDefaults(
  defineProps<{
    shopCode: string
    payOrderId: string
    navigate?: PayUrlNavigator
  }>(),
  {
    navigate: defaultNavigateToPayUrl,
  },
)

const router = useRouter()
const countdown = useCountdown()

const loading = ref(true)
const errorMessage = ref('')
const status = ref<OrderPaymentStatus | null>(null)
const shopName = ref('')
const paying = ref(false)
const cancelling = ref(false)
const expiredRefreshTriggered = ref(false)
const payIdempotencyKey = ref<string | null>(null)
const cancelIdempotencyKey = ref<string | null>(null)

let activeController: AbortController | null = null
let unmounted = false

const merchantDisplay = computed(() => {
  const pickupName = status.value?.pickupLocationName?.trim()
  if (shopName.value && pickupName && pickupName !== shopName.value) {
    return `${shopName.value} · ${pickupName}`
  }
  return shopName.value || pickupName || '当前店铺'
})

const payAmountText = computed(() => formatFenFixed(status.value?.payAmount ?? 0))
const payNoDisplay = computed(() => status.value?.latestPayNo || status.value?.payOrderNo || '')
const countdownText = computed(() => formatCountdownMmSs(countdown.remaining.value))
const isExpired = computed(() => Boolean(status.value?.expiredAt) && countdown.remaining.value <= 0)
const canPay = computed(
  () => status.value?.pollState === 'PENDING' && !paying.value && !cancelling.value && !isExpired.value,
)

function abortActive() {
  if (activeController) {
    activeController.abort()
    activeController = null
  }
}

function redirectToResult() {
  countdown.stop()
  void router.replace({
    name: 'order-pay-result',
    params: { shopCode: props.shopCode, payOrderId: props.payOrderId },
  })
}

async function fetchStatus(isInitial: boolean) {
  if (!isValidShopCode(props.shopCode) || !validOrderId(props.payOrderId)) {
    countdown.stop()
    status.value = null
    errorMessage.value = '订单参数无效'
    loading.value = false
    return
  }

  abortActive()
  const controller = new AbortController()
  activeController = controller

  if (isInitial) {
    loading.value = true
    errorMessage.value = ''
    expiredRefreshTriggered.value = false
    payIdempotencyKey.value = null
    cancelIdempotencyKey.value = null
  }

  try {
    const data = await fetchOrderPaymentStatus(props.shopCode, props.payOrderId, {
      sync: true,
      signal: controller.signal,
    })
    if (unmounted || controller.signal.aborted) return

    if (data.pollState !== 'PENDING') {
      status.value = data
      redirectToResult()
      return
    }

    status.value = data
    errorMessage.value = ''
    const remaining = calcRemainingSeconds(data.expiredAt)
    if (remaining > 0) {
      expiredRefreshTriggered.value = false
      countdown.start(remaining)
    } else {
      countdown.stop()
    }
  } catch (err) {
    if (unmounted || controller.signal.aborted) return
    const message = err instanceof Error && err.message ? err.message : '加载订单支付信息失败，请稍后重试'
    if (isInitial || !status.value) {
      errorMessage.value = message
    } else {
      showToast(message)
    }
  } finally {
    if (!unmounted && activeController === controller) {
      loading.value = false
    }
  }
}

async function loadShopInfo() {
  if (!isValidShopCode(props.shopCode)) return
  try {
    const info = await fetchShopPublicInfo(props.shopCode)
    if (!unmounted && info?.name) {
      shopName.value = info.name
    }
  } catch {
    // 店铺名获取失败不影响支付主流程
  }
}

watch(
  () => [props.shopCode, props.payOrderId] as const,
  () => {
    shopName.value = ''
    void loadShopInfo()
    void fetchStatus(true)
  },
  { immediate: true },
)

watch(countdown.remaining, (next, prev) => {
  if (prev > 0 && next === 0 && status.value?.pollState === 'PENDING' && !expiredRefreshTriggered.value) {
    expiredRefreshTriggered.value = true
    void fetchStatus(false)
  }
})

onBeforeUnmount(() => {
  unmounted = true
  countdown.stop()
  abortActive()
})

async function handlePay() {
  if (!canPay.value || !status.value) return
  paying.value = true
  const key = payIdempotencyKey.value ?? crypto.randomUUID()
  payIdempotencyKey.value = key
  const returnUrl = buildPayResultPath(props.shopCode, props.payOrderId)

  try {
    const res = await createPayment(
      props.shopCode,
      { payOrderId: props.payOrderId, scene: 'H5', returnUrl },
      key,
      activeController?.signal,
    )
    if (unmounted) return
    if (!isSafePayUrl(res.payUrl)) {
      payIdempotencyKey.value = null
      showToast('支付跳转地址异常，请稍后重试')
      return
    }
    payIdempotencyKey.value = null
    props.navigate(resolvePayUrlRedirect(res.payUrl, props.shopCode))
  } catch (err) {
    if (unmounted) return
    if (err instanceof ApiError && err.httpStatus === 200) {
      payIdempotencyKey.value = null
    }
    showToast(err instanceof Error && err.message ? err.message : '发起支付失败，请稍后重试')
  } finally {
    if (!unmounted) {
      paying.value = false
    }
  }
}

async function handleCancel() {
  if (paying.value || cancelling.value || !status.value) return
  try {
    await showConfirmDialog({
      title: '确认取消订单？',
      message: '取消后库存与优惠券将自动退回，确定取消该订单吗？',
      confirmButtonText: '确认取消',
      cancelButtonText: '再想想',
    })
  } catch {
    return
  }

  cancelling.value = true
  const key = cancelIdempotencyKey.value ?? crypto.randomUUID()
  cancelIdempotencyKey.value = key

  try {
    await cancelOrder(props.shopCode, props.payOrderId, key, activeController?.signal)
    if (unmounted) return
    cancelIdempotencyKey.value = null
    redirectToResult()
  } catch (err) {
    if (unmounted) return
    if (err instanceof ApiError && err.httpStatus === 200) {
      cancelIdempotencyKey.value = null
    }
    showToast(err instanceof Error && err.message ? err.message : '取消订单失败，请稍后重试')
  } finally {
    if (!unmounted) {
      cancelling.value = false
    }
  }
}

function goBack() {
  if (window.history.state?.back) {
    router.back()
  } else if (isValidShopCode(props.shopCode)) {
    void router.replace({ name: 'shop-home', params: { shopCode: props.shopCode } })
  } else {
    void router.replace({ name: 'landing' })
  }
}

function goHome() {
  if (isValidShopCode(props.shopCode)) {
    void router.replace({ name: 'shop-home', params: { shopCode: props.shopCode } })
  } else {
    void router.replace({ name: 'landing' })
  }
}
</script>

<template>
  <div class="cashier-page">
    <van-nav-bar title="收银台" left-arrow @click-left="goBack" />

    <div v-if="loading" class="state-box">
      <van-loading size="28" vertical>正在加载订单支付信息...</van-loading>
    </div>

    <div v-else-if="errorMessage" class="state-box">
      <van-empty image="error" :description="errorMessage">
        <div class="empty-actions">
          <van-button v-if="isValidShopCode(shopCode) && validOrderId(payOrderId)" round size="small" @click="fetchStatus(true)">
            重新加载
          </van-button>
          <van-button round size="small" type="primary" @click="goHome">返回店铺首页</van-button>
        </div>
      </van-empty>
    </div>

    <template v-else-if="status && status.pollState === 'PENDING'">
      <main class="content">
        <section class="pay-hero-card">
          <div class="countdown-pill" :class="{ expired: isExpired }">
            <van-icon name="clock-o" size="14" />
            <template v-if="isExpired">
              <span>支付已超时，正在确认订单状态</span>
            </template>
            <template v-else>
              <span>剩余支付时间</span>
              <span class="countdown-time">{{ countdownText }}</span>
            </template>
          </div>

          <div class="amt-wrap">
            <div class="amt-label">订单实付金额</div>
            <div class="amt-value"><small>¥</small>{{ payAmountText }}</div>
          </div>

          <div class="order-summary">
            <div class="kv-row">
              <span>收款商户</span>
              <span class="kv-val">{{ merchantDisplay }}</span>
            </div>
            <div class="kv-row">
              <span>订单编号</span>
              <span class="kv-mono">{{ status.shopOrderNo }}</span>
            </div>
            <div class="kv-row">
              <span>支付单号</span>
              <span class="kv-mono">{{ payNoDisplay }}</span>
            </div>
          </div>
        </section>

        <section class="method-card">
          <div class="card-title">选择支付方式</div>
          <div class="method-item" role="radio" aria-checked="true" tabindex="0">
            <div class="method-left">
              <div class="wx-icon" aria-hidden="true">
                <van-icon name="wechat-pay" size="22" color="var(--on-brand)" />
              </div>
              <div class="method-info">
                <div class="method-name-row">
                  <span class="method-name">微信支付</span>
                  <span class="rec-tag">推荐</span>
                </div>
                <div class="method-sub">推荐使用微信安全支付</div>
              </div>
            </div>
            <div class="radio-checked" aria-hidden="true">
              <van-icon name="success" size="13" color="var(--on-brand)" />
            </div>
          </div>
        </section>

        <div class="safe-tip">
          <van-icon name="shield-o" size="14" />
          <span>超时未支付订单将自动关闭，库存与优惠券自动退回</span>
        </div>
      </main>

      <footer class="bottom-bar">
        <van-button
          class="btn-pay-primary"
          type="primary"
          round
          block
          :loading="paying"
          :disabled="!canPay"
          @click="handlePay"
        >
          立即支付 ¥{{ payAmountText }}
        </van-button>
        <van-button
          class="btn-cancel-order"
          round
          block
          :loading="cancelling"
          :disabled="paying || cancelling"
          @click="handleCancel"
        >
          取消订单
        </van-button>
      </footer>
    </template>
  </div>
</template>

<style scoped>
.cashier-page {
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
  flex: 1;
  padding: 12px 12px calc(136px + env(safe-area-inset-bottom));
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.pay-hero-card {
  background: var(--card);
  border-radius: 14px;
  padding: 20px 16px 16px;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 10px;
}

.countdown-pill {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 5px 12px;
  border-radius: 16px;
  background: var(--warning-soft);
  border: 1px solid var(--warning-border);
  font-size: 12px;
  color: var(--warning-text);
  font-weight: 600;
}

.countdown-pill.expired {
  background: var(--danger-soft);
  border-color: var(--brand-border);
  color: var(--danger);
}

.countdown-time {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: 13px;
  font-weight: 700;
  color: var(--brand);
  letter-spacing: 0.5px;
}

.amt-wrap {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 2px;
  padding: 6px 0 4px;
}

.amt-label {
  font-size: 12px;
  color: var(--sub);
}

.amt-value {
  font-size: 36px;
  font-weight: 800;
  color: var(--brand);
  line-height: 1.15;
  letter-spacing: -0.5px;
}

.amt-value small {
  font-size: 18px;
  font-weight: 700;
  margin-right: 2px;
}

.order-summary {
  width: 100%;
  margin-top: 6px;
  padding-top: 12px;
  border-top: 1px solid var(--line);
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.kv-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  font-size: 12px;
  color: var(--text2);
}

.kv-val {
  color: var(--text);
  font-weight: 500;
  text-align: right;
}

.kv-mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  color: var(--text);
  font-size: 12px;
  word-break: break-all;
  text-align: right;
}

.method-card {
  background: var(--card);
  border-radius: 14px;
  padding: 14px 16px;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.card-title {
  font-size: 14px;
  font-weight: 600;
  color: var(--text);
}

.method-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 12px;
  border-radius: 12px;
  background: var(--brand-soft);
  border: 1px solid var(--brand-border);
}

.method-left {
  display: flex;
  align-items: center;
  gap: 12px;
}

.wx-icon {
  width: 36px;
  height: 36px;
  border-radius: 10px;
  background: var(--wx-green);
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.method-info {
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.method-name-row {
  display: flex;
  align-items: center;
  gap: 6px;
}

.method-name {
  font-size: 15px;
  font-weight: 600;
  color: var(--text);
}

.rec-tag {
  padding: 1px 6px;
  border-radius: 4px;
  background: var(--success-soft);
  color: var(--success);
  font-size: 10px;
  font-weight: 600;
}

.method-sub {
  font-size: 12px;
  color: var(--sub);
}

.radio-checked {
  width: 22px;
  height: 22px;
  border-radius: 50%;
  background: var(--brand);
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.safe-tip {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  padding: 4px 8px;
  font-size: 11px;
  color: var(--sub);
}

.bottom-bar {
  position: fixed;
  inset: auto 0 0;
  background: var(--card);
  border-top: 1px solid var(--line);
  padding: 12px 14px calc(16px + env(safe-area-inset-bottom));
  display: flex;
  flex-direction: column;
  gap: 10px;
  z-index: 10;
}

.btn-pay-primary {
  height: 44px;
  font-size: 15px;
  font-weight: 600;
  box-shadow: 0 4px 12px var(--brand-shadow);
}

.btn-cancel-order {
  height: 40px;
  font-size: 13px;
  font-weight: 500;
  color: var(--text2);
}
</style>
