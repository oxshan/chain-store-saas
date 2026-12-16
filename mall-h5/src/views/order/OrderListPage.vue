<script setup lang="ts">
import { showConfirmDialog, showSuccessToast, showToast } from 'vant'
import { onBeforeUnmount, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  cancelMallOrder,
  confirmReceiveMallOrder,
  deleteMallOrder,
  listMallOrders,
} from '@/api/orders'
import type { MallOrderListItem, MallOrderTab } from '@/types/order'
import {
  isTerminalOrderStatus,
  isValidMallOrderTab,
  MALL_ORDER_TABS,
  orderStatusLabel,
} from '@/utils/orderDisplay'
import {
  formatFenFixed,
  formatPickupSchedule,
  isValidShopCode,
} from '@/utils/payment'

const props = defineProps<{ shopCode: string }>()

const route = useRoute()
const router = useRouter()

const activeTab = ref<MallOrderTab>(
  isValidMallOrderTab(route.query.tab) ? route.query.tab : 'ALL',
)
const orders = ref<MallOrderListItem[]>([])
const nextCursor = ref<string | null>(null)
const hasMore = ref(false)
const loading = ref(true)
const loadingMore = ref(false)
const errorMessage = ref('')
const busyOrderId = ref<string | null>(null)

let activeController: AbortController | null = null
let unmounted = false

function abortActive() {
  if (activeController) {
    activeController.abort()
    activeController = null
  }
}

async function fetchOrders(reset: boolean) {
  if (!isValidShopCode(props.shopCode)) {
    errorMessage.value = '店铺参数无效'
    loading.value = false
    return
  }

  if (reset) {
    abortActive()
    loading.value = true
    errorMessage.value = ''
    orders.value = []
    nextCursor.value = null
    hasMore.value = false
  } else {
    if (loadingMore.value || !hasMore.value || !nextCursor.value) return
    loadingMore.value = true
  }

  const controller = new AbortController()
  activeController = controller

  try {
    const res = await listMallOrders(
      props.shopCode,
      {
        tab: activeTab.value,
        cursor: reset ? undefined : (nextCursor.value ?? undefined),
        pageSize: 15,
      },
      controller.signal,
    )
    if (unmounted || controller.signal.aborted) return
    orders.value = reset ? res.list : [...orders.value, ...res.list]
    nextCursor.value = res.nextCursor
    hasMore.value = res.hasMore
  } catch (err) {
    if (unmounted || controller.signal.aborted) return
    const msg = err instanceof Error && err.message ? err.message : '加载订单失败，请稍后重试'
    if (reset) {
      errorMessage.value = msg
    } else {
      showToast(msg)
    }
  } finally {
    if (!unmounted && activeController === controller) {
      loading.value = false
      loadingMore.value = false
    }
  }
}

function handleTabChange(name: string | number) {
  const tab = isValidMallOrderTab(name) ? name : 'ALL'
  activeTab.value = tab
  if (route.query.tab !== tab) {
    void router.replace({
      name: 'order-list',
      params: { shopCode: props.shopCode },
      query: tab === 'ALL' ? {} : { tab },
    })
  }
  void fetchOrders(true)
}

function goBack() {
  void router.push({ name: 'profile', params: { shopCode: props.shopCode } })
}

function openDetail(order: MallOrderListItem) {
  void router.push({
    name: 'order-detail',
    params: { shopCode: props.shopCode, shopOrderId: order.shopOrderId },
  })
}

function goPay(order: MallOrderListItem) {
  void router.push({
    name: 'order-pay',
    params: { shopCode: props.shopCode, payOrderId: order.payOrderId },
  })
}

async function handleCancel(order: MallOrderListItem) {
  if (busyOrderId.value) return
  try {
    await showConfirmDialog({
      title: '取消订单',
      message: '确定取消该未支付订单吗？取消后库存与优惠券将自动退回。',
    })
  } catch {
    return
  }
  busyOrderId.value = order.shopOrderId
  try {
    await cancelMallOrder(props.shopCode, order.payOrderId)
    showSuccessToast('订单已取消')
    await fetchOrders(true)
  } catch {
    // 请求层已提示
  } finally {
    busyOrderId.value = null
  }
}

async function handleConfirmReceive(order: MallOrderListItem) {
  if (busyOrderId.value) return
  try {
    await showConfirmDialog({
      title: '确认收货',
      message: '请确认您已收到商品且核对无误？',
    })
  } catch {
    return
  }
  busyOrderId.value = order.shopOrderId
  try {
    await confirmReceiveMallOrder(props.shopCode, order.shopOrderId)
    showSuccessToast('已确认收货')
    await fetchOrders(true)
  } catch {
    // 请求层已提示
  } finally {
    busyOrderId.value = null
  }
}

async function handleDelete(order: MallOrderListItem) {
  if (busyOrderId.value) return
  try {
    await showConfirmDialog({
      title: '删除订单',
      message: '删除后该订单将不再展示在您的订单列表中，确定删除吗？',
    })
  } catch {
    return
  }
  busyOrderId.value = order.shopOrderId
  try {
    await deleteMallOrder(props.shopCode, order.shopOrderId)
    orders.value = orders.value.filter((item) => item.shopOrderId !== order.shopOrderId)
    showSuccessToast('已删除')
  } catch {
    // 请求层已提示
  } finally {
    busyOrderId.value = null
  }
}

function storeTitle(order: MallOrderListItem): string {
  return order.pickupLocationName || order.locationName || '线上门店'
}

watch(
  () => [props.shopCode, route.query.tab] as const,
  ([, queryTab]) => {
    const next = isValidMallOrderTab(queryTab) ? queryTab : 'ALL'
    if (next !== activeTab.value) {
      activeTab.value = next
    }
    void fetchOrders(true)
  },
  { immediate: true },
)

onBeforeUnmount(() => {
  unmounted = true
  abortActive()
})
</script>

<template>
  <div class="order-list-page">
    <van-nav-bar title="我的订单" left-arrow @click-left="goBack" />

    <van-tabs
      :active="activeTab"
      class="order-tabs"
      shrink
      @change="handleTabChange"
    >
      <van-tab
        v-for="tab in MALL_ORDER_TABS"
        :key="tab.key"
        :name="tab.key"
        :title="tab.label"
      />
    </van-tabs>

    <div v-if="loading" class="state-box">
      <van-loading size="28" vertical>正在加载订单...</van-loading>
    </div>

    <div v-else-if="errorMessage" class="state-box">
      <van-empty image="error" :description="errorMessage">
        <van-button round size="small" type="primary" @click="fetchOrders(true)">重试</van-button>
      </van-empty>
    </div>

    <div v-else-if="orders.length === 0" class="state-box">
      <van-empty description="暂无相关订单">
        <van-button
          round
          size="small"
          type="primary"
          @click="router.push({ name: 'shop-home', params: { shopCode } })"
        >
          去逛逛
        </van-button>
      </van-empty>
    </div>

    <main v-else class="list-body">
      <article
        v-for="order in orders"
        :key="order.shopOrderId"
        class="order-card"
        :data-order-id="order.shopOrderId"
      >
        <div class="card-head" @click="openDetail(order)">
          <div class="head-left">
            <span class="store-name">{{ storeTitle(order) }}</span>
            <span
              class="fulfillment-pill"
              :class="order.fulfillmentType === 'PICKUP' ? 'pill-pickup' : 'pill-express'"
            >
              {{ order.fulfillmentType === 'PICKUP' ? '到店自提' : '快递配送' }}
            </span>
          </div>
          <span
            class="status-text"
            :class="{
              'status-muted': order.status === 'CANCELED' || order.status === 'CLOSED',
              'status-done': order.status === 'COMPLETED' || order.status === 'RECEIVED',
            }"
          >
            {{ orderStatusLabel(order.status, order.fulfillmentType) }}
          </span>
        </div>

        <div class="items-wrap" @click="openDetail(order)">
          <div v-for="item in order.items" :key="item.itemOrderId" class="item-row">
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
              <div class="item-spec">
                {{ item.specText || '标准规格' }}
              </div>
            </div>

            <div class="item-price-col">
              <div class="item-unit-price">¥{{ formatFenFixed(item.unitPrice) }}</div>
              <div class="item-qty">×{{ item.quantity }}</div>
            </div>
          </div>
        </div>

        <div
          v-if="order.status === 'CREATED'"
          class="strip strip-pay"
          @click="openDetail(order)"
        >
          <span>待支付，超时将自动关闭订单</span>
          <span class="strip-accent">尽快支付</span>
        </div>

        <div
          v-else-if="order.status === 'PAID' && order.fulfillmentType === 'PICKUP'"
          class="strip strip-pickup"
          @click="openDetail(order)"
        >
          <span>预约取货：{{ formatPickupSchedule(order.pickupDate, order.pickupSlotStart, order.pickupSlotEnd) }}</span>
          <span class="strip-accent">{{ order.pickupLocationName || '查看核销码' }}</span>
        </div>

        <div
          v-else-if="order.status === 'SHIPPED' && order.fulfillmentType === 'EXPRESS'"
          class="strip strip-express"
          @click="openDetail(order)"
        >
          <span>包裹已发出，点击查看物流包裹详情</span>
          <van-icon name="arrow" size="12" />
        </div>

        <div class="card-foot">
          <div class="pay-summary">
            <span class="pay-label">共 {{ order.quantity }} 件 · 实付</span>
            <strong class="pay-amount">¥{{ formatFenFixed(order.payAmount) }}</strong>
          </div>

          <div class="actions">
            <template v-if="order.status === 'CREATED'">
              <van-button
                size="small"
                round
                :loading="busyOrderId === order.shopOrderId"
                @click="handleCancel(order)"
              >
                取消订单
              </van-button>
              <van-button size="small" round type="primary" @click="goPay(order)">
                去支付
              </van-button>
            </template>

            <template v-else-if="order.status === 'PAID' && order.fulfillmentType === 'PICKUP'">
              <van-button size="small" round type="primary" @click="openDetail(order)">
                查看核销码
              </van-button>
            </template>

            <template v-else-if="order.status === 'SHIPPED'">
              <van-button size="small" round @click="openDetail(order)">查看物流</van-button>
              <van-button
                size="small"
                round
                type="primary"
                :loading="busyOrderId === order.shopOrderId"
                @click="handleConfirmReceive(order)"
              >
                确认收货
              </van-button>
            </template>

            <template v-else-if="isTerminalOrderStatus(order.status)">
              <van-button
                size="small"
                round
                :loading="busyOrderId === order.shopOrderId"
                @click="handleDelete(order)"
              >
                删除订单
              </van-button>
              <van-button size="small" round @click="openDetail(order)">查看详情</van-button>
            </template>

            <template v-else>
              <van-button size="small" round @click="openDetail(order)">查看详情</van-button>
            </template>
          </div>
        </div>
      </article>

      <div class="load-more-wrap">
        <van-button
          v-if="hasMore"
          round
          size="small"
          :loading="loadingMore"
          @click="fetchOrders(false)"
        >
          加载更多
        </van-button>
        <span v-else class="no-more-text">没有更多订单了</span>
      </div>
    </main>
  </div>
</template>

<style scoped>
.order-list-page {
  min-height: 100vh;
  background: var(--bg);
  color: var(--text);
  display: flex;
  flex-direction: column;
}

.order-tabs {
  background: var(--card);
  border-bottom: 1px solid var(--line);
}

.state-box {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 48px 16px;
}

.list-body {
  padding: 10px 12px 28px;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.order-card {
  background: var(--card);
  border-radius: 12px;
  padding: 12px 14px;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  cursor: pointer;
}

.head-left {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
}

.store-name {
  font-size: 14px;
  font-weight: 700;
  color: var(--text);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.fulfillment-pill {
  flex-shrink: 0;
  padding: 1px 6px;
  border-radius: 4px;
  font-size: 10px;
  font-weight: 600;
}

.pill-pickup {
  background: var(--brand-soft);
  color: var(--brand);
}

.pill-express {
  background: var(--link-soft);
  color: var(--link);
}

.status-text {
  flex-shrink: 0;
  font-size: 12px;
  font-weight: 600;
  color: var(--brand);
}

.status-done {
  color: var(--success);
}

.status-muted {
  color: var(--sub);
}

.items-wrap {
  display: flex;
  flex-direction: column;
  gap: 10px;
  cursor: pointer;
}

.item-row {
  display: flex;
  align-items: flex-start;
  gap: 10px;
}

.item-thumb {
  width: 60px;
  height: 60px;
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
  line-height: 19px;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.item-spec {
  font-size: 12px;
  color: var(--sub);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.item-price-col {
  flex-shrink: 0;
  text-align: right;
  display: flex;
  flex-direction: column;
  gap: 2px;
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

.strip {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 8px 10px;
  border-radius: 8px;
  font-size: 12px;
  cursor: pointer;
}

.strip-pay {
  background: var(--brand-soft);
  color: var(--brand);
}

.strip-pickup {
  background: var(--fill);
  color: var(--text2);
}

.strip-express {
  background: var(--link-soft);
  color: var(--link);
}

.strip-accent {
  font-weight: 600;
  color: var(--brand);
  flex-shrink: 0;
}

.card-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding-top: 8px;
  border-top: 1px solid var(--line);
}

.pay-summary {
  display: flex;
  align-items: baseline;
  gap: 4px;
  flex-wrap: wrap;
}

.pay-label {
  font-size: 12px;
  color: var(--sub);
}

.pay-amount {
  font-size: 15px;
  font-weight: 700;
  color: var(--text);
}

.actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-shrink: 0;
}

.load-more-wrap {
  display: flex;
  justify-content: center;
  padding: 10px 0 8px;
}

.no-more-text {
  font-size: 12px;
  color: var(--sub);
}
</style>
