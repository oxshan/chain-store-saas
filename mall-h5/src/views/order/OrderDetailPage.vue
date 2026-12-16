<script setup lang="ts">
import { showConfirmDialog, showSuccessToast, showToast } from 'vant'
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import {
  cancelMallOrder,
  confirmReceiveMallOrder,
  deleteMallOrder,
  getMallOrderDetail,
} from '@/api/orders'
import type { MallOrderDetail, OrderItemSummary, OrderShipmentDetail } from '@/types/order'
import { validOrderId } from '@/utils/order'
import {
  copyText,
  formatDateTime,
  formatPickupCode,
  isTerminalOrderStatus,
  orderDetailHeadline,
} from '@/utils/orderDisplay'
import {
  formatExpectedShipDate,
  formatFenFixed,
  formatPickupSchedule,
  isValidShopCode,
} from '@/utils/payment'
import { generateQrDataUrl } from '@/utils/qrcode'

const props = defineProps<{
  shopCode: string
  shopOrderId: string
}>()

const router = useRouter()

const loading = ref(true)
const errorMessage = ref('')
const detail = ref<MallOrderDetail | null>(null)
const qrDataUrl = ref('')
const actionBusy = ref(false)

let activeController: AbortController | null = null
let unmounted = false

const isPickup = computed(() => detail.value?.fulfillmentType === 'PICKUP')
const isVerified = computed(() => detail.value?.pickupCode?.status === 'VERIFIED')
const headline = computed(() =>
  detail.value ? orderDetailHeadline(detail.value.status, detail.value.fulfillmentType) : '',
)
const pickupScheduleText = computed(() =>
  formatPickupSchedule(
    detail.value?.pickupDate,
    detail.value?.pickupSlotStart,
    detail.value?.pickupSlotEnd,
  ),
)
const heroSubtitle = computed(() => {
  const d = detail.value
  if (!d) return ''
  if (d.status === 'CREATED') {
    return d.expiredAt ? `请在 ${formatDateTime(d.expiredAt, false)} 前完成支付` : '超时未支付将自动关闭'
  }
  if (d.fulfillmentType === 'PICKUP') {
    if (d.pickupCode?.status === 'VERIFIED' && d.pickupCode.verifiedAt) {
      return `已于 ${formatDateTime(d.pickupCode.verifiedAt, false)} 完成到店核销`
    }
    return `预约取货：${pickupScheduleText.value}`
  }
  if (d.status === 'PAID') {
    return formatExpectedShipDate(d.expectedShipDate)
  }
  if (d.status === 'SHIPPED') {
    const pkgCount = d.shipments.length
    return pkgCount > 1 ? `商家已分 ${pkgCount} 个包裹发出` : '商品正在配送途中，请注意查收'
  }
  if (d.status === 'CANCELED' && d.cancelReason) {
    return `取消原因：${d.cancelReason}`
  }
  return ''
})

const itemMap = computed(() => {
  const map = new Map<string, OrderItemSummary>()
  for (const item of detail.value?.items ?? []) {
    map.set(item.itemOrderId, item)
  }
  return map
})

const fullShippingAddress = computed(() => {
  const addr = detail.value?.shippingAddress
  if (!addr) return ''
  const city = addr.city && addr.city !== addr.province ? addr.city : ''
  return [addr.province, city, addr.district, addr.street, addr.detail]
    .filter((part): part is string => Boolean(part && part.trim()))
    .join('')
})

const showBottomBar = computed(() => {
  const d = detail.value
  if (!d) return false
  return d.status === 'CREATED' || d.status === 'SHIPPED' || isTerminalOrderStatus(d.status)
})

function abortActive() {
  if (activeController) {
    activeController.abort()
    activeController = null
  }
}

async function refreshQr(order: MallOrderDetail | null) {
  qrDataUrl.value = ''
  if (!order || order.fulfillmentType !== 'PICKUP' || !order.pickupCode) return
  const payload = order.pickupCode.qrPayload || order.pickupCode.code
  if (!payload) return
  try {
    const url = await generateQrDataUrl(payload, 180)
    if (!unmounted) {
      qrDataUrl.value = url
    }
  } catch {
    qrDataUrl.value = ''
  }
}

async function loadDetail() {
  abortActive()
  if (!isValidShopCode(props.shopCode) || !validOrderId(props.shopOrderId)) {
    detail.value = null
    errorMessage.value = '订单参数无效'
    loading.value = false
    return
  }

  loading.value = true
  errorMessage.value = ''
  const controller = new AbortController()
  activeController = controller

  try {
    const data = await getMallOrderDetail(props.shopCode, props.shopOrderId, controller.signal)
    if (unmounted || controller.signal.aborted) return
    detail.value = data
    await refreshQr(data)
  } catch (err) {
    if (unmounted || controller.signal.aborted) return
    errorMessage.value = err instanceof Error && err.message ? err.message : '加载订单详情失败，请稍后重试'
  } finally {
    if (!unmounted && activeController === controller) {
      loading.value = false
    }
  }
}

function goBack() {
  void router.push({ name: 'order-list', params: { shopCode: props.shopCode } })
}

function goPay() {
  if (!detail.value) return
  void router.push({
    name: 'order-pay',
    params: { shopCode: props.shopCode, payOrderId: detail.value.payOrderId },
  })
}

async function handleCopy(text: string, label: string) {
  const ok = await copyText(text)
  if (ok) {
    showSuccessToast(`已复制${label}`)
  } else {
    showToast(`请手动复制${label}`)
  }
}

async function handleCancel() {
  if (!detail.value || actionBusy.value) return
  try {
    await showConfirmDialog({
      title: '取消订单',
      message: '确定取消该未支付订单吗？取消后库存与优惠券将自动退回。',
    })
  } catch {
    return
  }
  actionBusy.value = true
  try {
    await cancelMallOrder(props.shopCode, detail.value.payOrderId)
    showSuccessToast('订单已取消')
    await loadDetail()
  } catch {
    // 请求层已提示
  } finally {
    actionBusy.value = false
  }
}

async function handleConfirmReceive() {
  if (!detail.value || actionBusy.value) return
  try {
    await showConfirmDialog({
      title: '确认收货',
      message: '请确认您已收到商品且核对无误？',
    })
  } catch {
    return
  }
  actionBusy.value = true
  try {
    await confirmReceiveMallOrder(props.shopCode, detail.value.shopOrderId)
    showSuccessToast('已确认收货')
    await loadDetail()
  } catch {
    // 请求层已提示
  } finally {
    actionBusy.value = false
  }
}

async function handleDelete() {
  if (!detail.value || actionBusy.value) return
  try {
    await showConfirmDialog({
      title: '删除订单',
      message: '删除后该订单将不再展示在您的订单列表中，确定删除吗？',
    })
  } catch {
    return
  }
  actionBusy.value = true
  try {
    await deleteMallOrder(props.shopCode, detail.value.shopOrderId)
    showSuccessToast('已删除')
    void router.replace({ name: 'order-list', params: { shopCode: props.shopCode } })
  } catch {
    // 请求层已提示
  } finally {
    actionBusy.value = false
  }
}

function shipmentItemSummary(shipment: OrderShipmentDetail): string {
  if (!shipment.items.length) return '已发商品'
  return shipment.items
    .map((si) => {
      const matched = itemMap.value.get(si.itemOrderId)
      const name = matched ? matched.title : `商品 #${si.itemOrderId}`
      return `${name} ×${si.quantity}`
    })
    .join('、')
}

function trackBadgeClass(state: string | null): string {
  if (state === 'SIGNED' || state === 'DELIVERED') return 'track-signed'
  return 'track-transit'
}

watch(
  () => [props.shopCode, props.shopOrderId] as const,
  () => {
    void loadDetail()
  },
  { immediate: true },
)

onBeforeUnmount(() => {
  unmounted = true
  abortActive()
})
</script>

<template>
  <div class="detail-page">
    <van-nav-bar title="订单详情" left-arrow @click-left="goBack" />

    <div v-if="loading" class="state-box">
      <van-loading size="28" vertical>正在加载订单详情...</van-loading>
    </div>

    <div v-else-if="errorMessage" class="state-box">
      <van-empty image="error" :description="errorMessage">
        <div class="empty-actions">
          <van-button
            v-if="isValidShopCode(shopCode) && validOrderId(shopOrderId)"
            round
            size="small"
            @click="loadDetail"
          >
            重试
          </van-button>
          <van-button round size="small" type="primary" @click="goBack">返回订单列表</van-button>
        </div>
      </van-empty>
    </div>

    <template v-else-if="detail">
      <!-- 顶部状态横幅 -->
      <section class="status-hero">
        <div class="hero-copy">
          <h1 class="hero-title">{{ headline }}</h1>
          <p v-if="heroSubtitle" class="hero-sub">{{ heroSubtitle }}</p>
        </div>
        <van-icon
          :name="isPickup ? 'shop-o' : 'logistics'"
          size="34"
          color="var(--on-brand)"
          class="hero-icon"
        />
      </section>

      <main class="content" :class="{ 'has-bottom-bar': showBottomBar }">
        <!-- 自提履约区（原型 07） -->
        <template v-if="isPickup">
          <section v-if="detail.pickupCode" class="card pickup-code-card" data-testid="pickup-code-card">
            <div class="pickup-pill" :class="{ 'pickup-pill-verified': isVerified }">
              <template v-if="isVerified">
                已核销 · 核销时间 {{ formatDateTime(detail.pickupCode.verifiedAt, false) }}
              </template>
              <template v-else>
                待核销 · 仅限{{ detail.pickupLocationName || '指定门店' }}店员核销
              </template>
            </div>

            <div class="qr-stage">
              <img
                v-if="qrDataUrl"
                :src="qrDataUrl"
                alt="自提核销二维码"
                class="qr-image"
                :class="{ 'qr-dimmed': isVerified }"
                data-testid="pickup-qr-img"
              />
              <div v-else class="qr-fallback">二维码生成中...</div>
              <div v-if="isVerified" class="verified-stamp" data-testid="verified-stamp">已核销</div>
            </div>

            <div class="code-hint">自提核销码（出示给店员扫码或报码核销）</div>
            <div class="code-line">
              <span class="code-digits" data-testid="pickup-code-digits">
                {{ formatPickupCode(detail.pickupCode.code) }}
              </span>
              <van-button
                plain
                type="primary"
                round
                size="mini"
                @click="handleCopy(detail.pickupCode.code, '核销码')"
              >
                复制
              </van-button>
            </div>
            <div class="code-footnote">
              {{
                isVerified
                  ? `已于 ${formatDateTime(detail.pickupCode.verifiedAt)} 完成核销`
                  : '核销后订单自动完成，不可重复核销'
              }}
            </div>
          </section>

          <section class="card">
            <div class="card-head">
              <span class="store-headline">{{ detail.pickupLocationName || '自提门店' }}</span>
              <span class="pickup-tag">到店自提</span>
            </div>
            <div v-if="detail.pickupLocationAddress" class="store-address">
              {{ detail.pickupLocationAddress }}
            </div>
            <div class="store-meta">
              <span>预约时间：{{ pickupScheduleText }}</span>
              <span v-if="detail.pickupLocationPhone">门店电话：{{ detail.pickupLocationPhone }}</span>
            </div>
          </section>
        </template>

        <!-- 快递履约区（原型 06） -->
        <template v-else>
          <section v-if="detail.shipments.length > 0" class="card" data-testid="shipments-card">
            <div class="card-head">
              <span class="card-title">物流包裹（分包发货）</span>
              <span class="sub-label">共 {{ detail.shipments.length }} 个包裹</span>
            </div>

            <div
              v-for="pkg in detail.shipments"
              :key="pkg.shipmentId"
              class="package-box"
              :data-shipment-id="pkg.shipmentId"
            >
              <div class="pkg-top">
                <div class="pkg-carrier">
                  <span class="pkg-seq">包裹 {{ pkg.packageSeq }}</span>
                  <strong class="pkg-company">{{ pkg.companyName }}</strong>
                </div>
                <span class="track-pill" :class="trackBadgeClass(pkg.trackState)">
                  {{ pkg.trackStateName || '已发货' }}
                </span>
              </div>

              <div class="waybill-bar">
                <span class="waybill-no">{{ pkg.waybillNo }}</span>
                <van-button
                  size="mini"
                  round
                  @click="handleCopy(pkg.waybillNo, '运单号')"
                >
                  复制
                </van-button>
              </div>

              <div class="pkg-items">商品：{{ shipmentItemSummary(pkg) }}</div>

              <div v-if="pkg.signedAt" class="pkg-signed-strip">
                已签收 · {{ formatDateTime(pkg.signedAt, false) }}
              </div>
              <div v-else-if="pkg.lastTrackAt || pkg.shippedAt" class="pkg-time">
                {{ pkg.lastTrackAt ? `最新轨迹：${formatDateTime(pkg.lastTrackAt, false)}` : `发货时间：${formatDateTime(pkg.shippedAt, false)}` }}
              </div>
            </div>
          </section>

          <section v-if="detail.shippingAddress" class="card" data-testid="shipping-address-card">
            <div class="addr-who">
              <strong>{{ detail.shippingAddress.name }}</strong>
              <span class="addr-phone">{{ detail.shippingAddress.phone }}</span>
            </div>
            <div class="addr-text">{{ fullShippingAddress }}</div>
          </section>
        </template>

        <!-- 商品明细卡 -->
        <section class="card">
          <div class="card-head">
            <span class="card-title">商品明细（共 {{ detail.quantity }} 件）</span>
            <span class="sub-label">{{ isPickup ? '到店自提' : '快递配送' }}</span>
          </div>

          <div v-for="item in detail.items" :key="item.itemOrderId" class="item-row">
            <img
              v-if="item.imageUrl"
              :src="item.imageUrl"
              :alt="item.title"
              class="item-thumb"
            />
            <div v-else class="item-thumb item-thumb-placeholder" aria-hidden="true">
              <van-icon name="photo-o" size="22" color="var(--sub)" />
            </div>
            <div class="item-info">
              <div class="item-title">{{ item.title }}</div>
              <div class="item-spec">{{ item.specText || '标准规格' }}</div>
            </div>
            <div class="item-price-col">
              <div class="item-unit-price">¥{{ formatFenFixed(item.unitPrice) }}</div>
              <div class="item-qty">×{{ item.quantity }}</div>
            </div>
          </div>
        </section>

        <!-- 金额与优惠明细卡 -->
        <section class="card">
          <div class="kv-row">
            <span>商品总额</span>
            <span>¥{{ formatFenFixed(detail.goodsAmount) }}</span>
          </div>
          <div v-if="detail.promotionSummary && detail.promotionSummary.fullReductionAmount > 0" class="kv-row">
            <span>满减优惠</span>
            <span class="discount-text">-¥{{ formatFenFixed(detail.promotionSummary.fullReductionAmount) }}</span>
          </div>
          <div v-if="detail.promotionSummary && detail.promotionSummary.couponAmount > 0" class="kv-row">
            <span>优惠券抵扣</span>
            <span class="discount-text">-¥{{ formatFenFixed(detail.promotionSummary.couponAmount) }}</span>
          </div>
          <div v-else-if="detail.promotionAmount > 0" class="kv-row">
            <span>活动与券优惠</span>
            <span class="discount-text">-¥{{ formatFenFixed(detail.promotionAmount) }}</span>
          </div>
          <div v-if="detail.pointsAmount > 0" class="kv-row">
            <span>积分抵扣（{{ detail.pointsUsed }} 积分）</span>
            <span class="discount-text">-¥{{ formatFenFixed(detail.pointsAmount) }}</span>
          </div>
          <div class="kv-row">
            <span>运费</span>
            <span>{{ detail.freightAmount > 0 ? `¥${formatFenFixed(detail.freightAmount)}` : '免运费' }}</span>
          </div>
          <div class="pay-total-row">
            <span class="pay-total-label">实付款</span>
            <strong class="pay-total-amount">¥{{ formatFenFixed(detail.payAmount) }}</strong>
          </div>
        </section>

        <!-- 订单信息卡 -->
        <section class="card meta-card">
          <div class="kv-row">
            <span>订单编号</span>
            <span class="mono-with-copy">
              <span class="mono">{{ detail.orderNo }}</span>
              <button
                type="button"
                class="inline-copy"
                @click="handleCopy(detail.orderNo, '订单号')"
              >
                复制
              </button>
            </span>
          </div>
          <div class="kv-row">
            <span>下单时间</span>
            <span>{{ formatDateTime(detail.createdAt) }}</span>
          </div>
          <div v-if="detail.payTime" class="kv-row">
            <span>支付时间</span>
            <span>{{ formatDateTime(detail.payTime) }}</span>
          </div>
          <div v-if="detail.shipTime" class="kv-row">
            <span>发货时间</span>
            <span>{{ formatDateTime(detail.shipTime) }}</span>
          </div>
          <div v-if="detail.receiveTime" class="kv-row">
            <span>收货时间</span>
            <span>{{ formatDateTime(detail.receiveTime) }}</span>
          </div>
          <div v-if="detail.completeTime" class="kv-row">
            <span>完成时间</span>
            <span>{{ formatDateTime(detail.completeTime) }}</span>
          </div>
          <div v-if="detail.cancelTime" class="kv-row">
            <span>取消时间</span>
            <span>{{ formatDateTime(detail.cancelTime) }}</span>
          </div>
          <div v-if="detail.buyerRemark" class="kv-row">
            <span>买家留言</span>
            <span class="remark-text">{{ detail.buyerRemark }}</span>
          </div>
        </section>
      </main>

      <!-- 底部操作栏 -->
      <footer v-if="showBottomBar" class="bottom-bar">
        <template v-if="detail.status === 'CREATED'">
          <van-button round :loading="actionBusy" @click="handleCancel">取消订单</van-button>
          <van-button round type="primary" @click="goPay">去支付</van-button>
        </template>
        <template v-else-if="detail.status === 'SHIPPED'">
          <van-button round type="primary" :loading="actionBusy" @click="handleConfirmReceive">
            确认收货
          </van-button>
        </template>
        <template v-else-if="isTerminalOrderStatus(detail.status)">
          <van-button round :loading="actionBusy" @click="handleDelete">删除订单</van-button>
        </template>
      </footer>
    </template>
  </div>
</template>

<style scoped>
.detail-page {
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
  padding: 48px 16px;
}

.empty-actions {
  display: flex;
  gap: 10px;
}

.status-hero {
  background: var(--brand-header-gradient);
  color: var(--on-brand);
  padding: 18px 16px 28px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.hero-copy {
  min-width: 0;
}

.hero-title {
  margin: 0;
  font-size: 18px;
  font-weight: 700;
}

.hero-sub {
  margin: 6px 0 0;
  font-size: 12px;
  opacity: 0.92;
}

.hero-icon {
  flex-shrink: 0;
  opacity: 0.9;
}

.content {
  margin-top: -14px;
  padding: 0 12px 24px;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.content.has-bottom-bar {
  padding-bottom: 84px;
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
  gap: 8px;
}

.card-title {
  font-size: 14px;
  font-weight: 700;
  color: var(--text);
}

.sub-label {
  font-size: 12px;
  color: var(--sub);
}

/* 自提核销码卡片 */
.pickup-code-card {
  align-items: center;
  text-align: center;
  padding: 18px 16px;
}

.pickup-pill {
  padding: 4px 12px;
  border-radius: 14px;
  background: var(--brand-soft);
  color: var(--brand);
  font-size: 12px;
  font-weight: 600;
}

.pickup-pill-verified {
  background: var(--success-soft);
  color: var(--success);
}

.qr-stage {
  position: relative;
  width: 180px;
  height: 180px;
  border-radius: 12px;
  border: 1px solid var(--line);
  background: var(--card);
  display: flex;
  align-items: center;
  justify-content: center;
  overflow: hidden;
}

.qr-image {
  width: 164px;
  height: 164px;
  display: block;
}

.qr-dimmed {
  opacity: 0.25;
}

.qr-fallback {
  font-size: 12px;
  color: var(--sub);
}

.verified-stamp {
  position: absolute;
  padding: 4px 14px;
  border: 2px solid var(--success);
  border-radius: 8px;
  color: var(--success);
  background: var(--success-soft);
  font-size: 16px;
  font-weight: 800;
  transform: rotate(-12deg);
}

.code-hint {
  font-size: 12px;
  color: var(--sub);
}

.code-line {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 10px;
}

.code-digits {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: 24px;
  font-weight: 800;
  letter-spacing: 1px;
  color: var(--text);
}

.code-footnote {
  width: 100%;
  padding-top: 10px;
  border-top: 1px dashed var(--line);
  font-size: 12px;
  color: var(--sub);
}

.store-headline {
  font-size: 15px;
  font-weight: 700;
  color: var(--text);
}

.pickup-tag {
  font-size: 11px;
  font-weight: 600;
  color: var(--success);
}

.store-address {
  font-size: 13px;
  color: var(--text2);
  line-height: 19px;
}

.store-meta {
  display: flex;
  flex-direction: column;
  gap: 4px;
  font-size: 12px;
  color: var(--sub);
}

/* 快递多包裹 */
.package-box {
  border: 1px solid var(--line);
  border-radius: 10px;
  padding: 12px;
  background: var(--fill);
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.pkg-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.pkg-carrier {
  display: flex;
  align-items: center;
  gap: 6px;
}

.pkg-seq {
  padding: 2px 6px;
  border-radius: 4px;
  background: var(--brand);
  color: var(--on-brand);
  font-size: 11px;
  font-weight: 700;
}

.pkg-company {
  font-size: 14px;
  color: var(--text);
}

.track-pill {
  padding: 2px 8px;
  border-radius: 10px;
  font-size: 11px;
  font-weight: 600;
}

.track-signed {
  background: var(--success-soft);
  color: var(--success);
}

.track-transit {
  background: var(--link-soft);
  color: var(--link);
}

.waybill-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 6px 10px;
  border-radius: 8px;
  background: var(--card);
}

.waybill-no {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: 13px;
  font-weight: 600;
  color: var(--text);
  word-break: break-all;
}

.pkg-items {
  font-size: 12px;
  color: var(--text2);
  line-height: 18px;
}

.pkg-signed-strip {
  padding: 6px 10px;
  border-radius: 6px;
  background: var(--success-soft);
  color: var(--success);
  font-size: 12px;
  font-weight: 600;
}

.pkg-time {
  font-size: 12px;
  color: var(--sub);
}

/* 收货地址 */
.addr-who {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 14px;
  color: var(--text);
}

.addr-phone {
  color: var(--text2);
  font-weight: 600;
}

.addr-text {
  font-size: 13px;
  color: var(--text2);
  line-height: 19px;
}

/* 商品明细 */
.item-row {
  display: flex;
  align-items: flex-start;
  gap: 10px;
}

.item-thumb {
  width: 56px;
  height: 56px;
  border-radius: 8px;
  object-fit: cover;
  flex-shrink: 0;
  background: var(--fill);
}

.item-thumb-placeholder {
  display: flex;
  align-items: center;
  justify-content: center;
}

.item-info {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.item-title {
  font-size: 14px;
  font-weight: 600;
  color: var(--text);
}

.item-spec {
  font-size: 12px;
  color: var(--sub);
}

.item-price-col {
  flex-shrink: 0;
  text-align: right;
}

.item-unit-price {
  font-size: 13px;
  font-weight: 700;
  color: var(--text);
}

.item-qty {
  font-size: 12px;
  color: var(--sub);
}

/* 金额 & 订单信息 */
.kv-row {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  font-size: 13px;
  color: var(--text2);
}

.discount-text {
  color: var(--brand);
  font-weight: 600;
}

.pay-total-row {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  padding-top: 10px;
  border-top: 1px solid var(--line);
}

.pay-total-label {
  font-size: 14px;
  font-weight: 700;
  color: var(--text);
}

.pay-total-amount {
  font-size: 18px;
  font-weight: 800;
  color: var(--brand);
}

.mono-with-copy {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: 12px;
  color: var(--text);
}

.inline-copy {
  border: 1px solid var(--line);
  background: var(--fill);
  color: var(--text2);
  border-radius: 4px;
  padding: 1px 6px;
  font-size: 11px;
  cursor: pointer;
}

.remark-text {
  text-align: right;
  color: var(--text);
}

.bottom-bar {
  position: fixed;
  left: 0;
  right: 0;
  bottom: 0;
  background: var(--card);
  border-top: 1px solid var(--line);
  padding: 10px 14px;
  display: flex;
  justify-content: flex-end;
  gap: 10px;
}
</style>
