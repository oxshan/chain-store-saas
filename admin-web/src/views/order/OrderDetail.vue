<script setup lang="ts">
import { ElMessage } from 'element-plus'
import { computed, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ApiError } from '@/api'
import { orderApi } from '@/api/order'
import { useMerchantContextStore } from '@/stores/useMerchantContextStore'
import type {
  LogisticsCompany,
  MerchantOrderDetail,
  OrderItemSummary,
  OrderShipmentDetail,
  ShipmentTraceSummary,
} from '@/types/order'
import { formatDate, formatDateTime } from '@/utils/format'
import ShipmentDialog from './ShipmentDialog.vue'
import {
  buildOrderProgress,
  canShipOrder,
  formatAddress,
  formatPickupSlot,
  formatYuan,
  FULFILLMENT_LABEL,
  isAbnormalShipment,
  isPartialShipped,
  isSignedShipment,
  operateTypeLabel,
  operatorTypeLabel,
  orderShipSummary,
  orderStatusLabel,
  orderStatusTagType,
  pickupCodeStatusLabel,
  shipmentTrackLabel,
  shipmentTrackTagType,
  validateSellerRemark,
} from './order'

const props = defineProps<{
  id: string
}>()

const router = useRouter()
const contextStore = useMerchantContextStore()

const canManage = computed(() => contextStore.can('order:manage'))
const canVerifyPickup = computed(() => contextStore.can('pickup:verify'))

const detail = ref<MerchantOrderDetail | null>(null)
const loading = ref(false)
const companies = ref<LogisticsCompany[]>([])

// 卖家备注编辑
const remarkInput = ref('')
const remarkSaving = ref(false)
const remarkError = ref('')

// 分包发货弹窗
const shipDialogVisible = ref(false)

// 包裹物流轨迹展开与加载状态（按 shipmentId 独立维护，支持多包裹同时展开）
interface ShipmentTracePanelState {
  expanded: boolean
  loading: boolean
  refreshing: boolean
  error: string
  summary: ShipmentTraceSummary | null
}

const traceStates = ref<Record<string, ShipmentTracePanelState>>({})

function getTraceState(shipmentId: string): ShipmentTracePanelState {
  const existing = traceStates.value[shipmentId]
  if (existing) {
    return existing
  }
  const initial: ShipmentTracePanelState = {
    expanded: false,
    loading: false,
    refreshing: false,
    error: '',
    summary: null,
  }
  traceStates.value[shipmentId] = initial
  return initial
}

function isTraceExpanded(shipmentId: string): boolean {
  return Boolean(traceStates.value[shipmentId]?.expanded)
}

function syncShipmentFromSummary(summary: ShipmentTraceSummary) {
  if (!detail.value) {
    return
  }
  detail.value = {
    ...detail.value,
    shipments: detail.value.shipments.map((pkg) =>
      pkg.shipmentId === summary.shipmentId
        ? {
            ...pkg,
            trackState: summary.trackState,
            trackStateName: summary.trackStateName,
            lastTrackAt: summary.lastTrackAt,
            signedAt: summary.signedAt,
          }
        : pkg,
    ),
  }
}

async function fetchShipmentTrace(shipmentId: string, refresh: boolean) {
  const state = getTraceState(shipmentId)
  if (state.loading || state.refreshing) {
    return
  }
  if (refresh) {
    state.refreshing = true
  } else {
    state.loading = true
  }
  state.error = ''
  try {
    const summary = await orderApi.getShipmentTraces(shipmentId, refresh)
    state.summary = summary
    syncShipmentFromSummary(summary)
    if (refresh) {
      ElMessage.success('已刷新最新物流轨迹')
    }
  } catch (e) {
    state.error = e instanceof ApiError || e instanceof Error ? e.message : '物流轨迹加载失败，请稍后重试'
  } finally {
    state.loading = false
    state.refreshing = false
  }
}

function toggleShipmentTrace(pkg: OrderShipmentDetail) {
  const state = getTraceState(pkg.shipmentId)
  state.expanded = !state.expanded
  if (state.expanded && !state.summary && !state.loading) {
    void fetchShipmentTrace(pkg.shipmentId, false)
  }
}

function traceNodeType(pkg: OrderShipmentDetail, index: number): 'danger' | 'success' | 'primary' | 'info' {
  if (index > 0) {
    return 'info'
  }
  if (isAbnormalShipment(pkg)) {
    return 'danger'
  }
  if (isSignedShipment(pkg)) {
    return 'success'
  }
  return 'primary'
}

const progress = computed(() => (detail.value ? buildOrderProgress(detail.value) : { activeIndex: 0, steps: [] }))
const shipSummary = computed(() => (detail.value ? orderShipSummary(detail.value.items) : { totalQty: 0, shippedQty: 0, remainingQty: 0 }))
const canShip = computed(() => (detail.value ? canManage.value && canShipOrder(detail.value) : false))
const nextPackageSeq = computed(() => (detail.value?.shipments.length ?? 0) + 1)

const itemMap = computed(() => {
  const map = new Map<string, OrderItemSummary>()
  for (const item of detail.value?.items ?? []) {
    map.set(item.itemOrderId, item)
  }
  return map
})

async function loadDetail() {
  loading.value = true
  try {
    const res = await orderApi.detail(props.id)
    detail.value = res
    remarkInput.value = res.sellerRemark ?? ''
    remarkError.value = ''
  } finally {
    loading.value = false
  }
}

async function ensureCompanies() {
  if (companies.value.length > 0) {
    return
  }
  companies.value = await orderApi.listLogisticsCompanies().catch(() => [])
}

async function openShipDialog() {
  await ensureCompanies()
  shipDialogVisible.value = true
}

function onShipped() {
  void loadDetail()
}

async function saveRemark() {
  if (!detail.value) {
    return
  }
  const checked = validateSellerRemark(remarkInput.value)
  if ('error' in checked) {
    remarkError.value = checked.error
    return
  }
  remarkError.value = ''
  remarkSaving.value = true
  try {
    const res = await orderApi.updateSellerRemark(detail.value.shopOrderId, { sellerRemark: checked.sellerRemark })
    detail.value = {
      ...detail.value,
      sellerRemark: res.sellerRemark,
    }
    remarkInput.value = res.sellerRemark ?? ''
    ElMessage.success('卖家备注已保存')
    await loadDetail()
  } catch (e) {
    if (e instanceof ApiError) {
      remarkError.value = e.message
    } else {
      throw e
    }
  } finally {
    remarkSaving.value = false
  }
}

function goBack() {
  void router.push({ name: 'merchant-orders' })
}

function goPickup() {
  void router.push({ name: 'merchant-pickup' })
}

function shipmentItemLabel(itemOrderId: string, quantity: number): string {
  const item = itemMap.value.get(itemOrderId)
  if (!item) {
    return `商品 #${itemOrderId} ×${quantity}`
  }
  const spec = item.specText ? `（${item.specText}）` : ''
  return `${item.title}${spec} ×${quantity}`
}

watch(
  () => props.id,
  () => {
    traceStates.value = {}
    void loadDetail()
  },
)

onMounted(() => {
  void loadDetail()
})
</script>

<template>
  <div v-loading="loading" class="order-detail-page">
    <div class="page-head">
      <div class="head-left">
        <el-button link @click="goBack">← 返回订单列表</el-button>
        <h2 v-if="detail">订单详情 · {{ detail.orderNo }}</h2>
        <h2 v-else>订单详情</h2>
        <template v-if="detail">
          <el-tag :type="orderStatusTagType(detail.status, detail.fulfillmentType)" size="small">
            {{ orderStatusLabel(detail.status, detail.fulfillmentType) }}
          </el-tag>
          <el-tag v-if="isPartialShipped(detail.status, detail.statusEx)" type="primary" effect="plain" size="small">
            部分发货
          </el-tag>
          <el-tag v-if="detail.pickupOverdue" type="danger" effect="light" size="small">
            超期未取
          </el-tag>
        </template>
      </div>
      <div v-if="detail" class="head-actions">
        <el-button v-if="canShip" type="primary" @click="openShipDialog">
          {{ detail.shipments.length > 0 ? `继续发新包裹（包裹 ${nextPackageSeq}）` : '分包发货' }}
        </el-button>
        <el-button
          v-else-if="canVerifyPickup && detail.fulfillmentType === 'PICKUP' && detail.status === 'PAID'"
          type="primary"
          @click="goPickup"
        >
          前往自提核销
        </el-button>
      </div>
    </div>

    <template v-if="detail">
      <!-- 状态进度条 -->
      <el-card shadow="never" class="section-card">
        <el-steps :active="progress.activeIndex" finish-status="success" align-center>
          <el-step
            v-for="step in progress.steps"
            :key="step.title"
            :title="step.title"
            :description="step.time ? formatDateTime(step.time) : ''"
          />
        </el-steps>
        <div v-if="detail.cancelReason" class="cancel-reason">
          取消原因：{{ detail.cancelReason }}
        </div>
      </el-card>

      <!-- 核心信息两栏：履约/收货信息 + 金额与卖家备注 -->
      <div class="info-grid">
        <el-card shadow="never" class="info-card">
          <template #header>
            <div class="card-title">
              <span>{{ detail.fulfillmentType === 'PICKUP' ? '自提与核销信息' : '收货与配送信息' }}</span>
              <el-tag :type="detail.fulfillmentType === 'EXPRESS' ? 'primary' : 'warning'" size="small" effect="light">
                {{ FULFILLMENT_LABEL[detail.fulfillmentType] }}
              </el-tag>
            </div>
          </template>

          <el-descriptions :column="1" size="small" border>
            <el-descriptions-item label="履约门店">
              {{ detail.pickupLocationName || detail.locationName || '—' }}
            </el-descriptions-item>

            <template v-if="detail.fulfillmentType === 'EXPRESS'">
              <el-descriptions-item label="收货人">
                {{ detail.shippingAddress?.name || '—' }} {{ detail.shippingAddress?.phone || '' }}
              </el-descriptions-item>
              <el-descriptions-item label="收货地址">
                {{ formatAddress(detail.shippingAddress) }}
              </el-descriptions-item>
              <el-descriptions-item v-if="detail.expectedShipDate" label="预计发货日期">
                {{ formatDate(detail.expectedShipDate) }}
              </el-descriptions-item>
            </template>

            <template v-else>
              <el-descriptions-item label="自提地址">
                {{ detail.pickupLocationAddress || '—' }}
              </el-descriptions-item>
              <el-descriptions-item label="门店电话">
                {{ detail.pickupLocationPhone || '—' }}
              </el-descriptions-item>
              <el-descriptions-item label="预约时段">
                <span :class="{ 'overdue-text': detail.pickupOverdue }">
                  {{ formatPickupSlot(detail.pickupDate, detail.pickupSlotStart, detail.pickupSlotEnd) }}
                </span>
                <el-tag v-if="detail.pickupOverdue" type="danger" size="small" class="ml-6">超期未取</el-tag>
              </el-descriptions-item>
              <el-descriptions-item label="核销码摘要">
                <template v-if="detail.pickupCode">
                  <span class="mono">{{ detail.pickupCode.maskedCode }}</span>
                  <el-tag
                    size="small"
                    class="ml-6"
                    :type="detail.pickupCode.status === 'USED' ? 'success' : detail.pickupCode.status === 'VOID' ? 'info' : 'warning'"
                  >
                    {{ pickupCodeStatusLabel(detail.pickupCode.status) }}
                  </el-tag>
                  <span v-if="detail.pickupCode.verifiedAt" class="sub-inline">
                    核销于 {{ formatDateTime(detail.pickupCode.verifiedAt) }}
                  </span>
                </template>
                <span v-else>—</span>
              </el-descriptions-item>
            </template>

            <el-descriptions-item label="买家信息">
              {{ detail.customerNickname || '微信用户' }} · {{ detail.customerMaskedPhone || '—' }}
            </el-descriptions-item>
            <el-descriptions-item label="买家留言">
              {{ detail.buyerRemark || '无' }}
            </el-descriptions-item>
          </el-descriptions>
        </el-card>

        <el-card shadow="never" class="info-card">
          <template #header>
            <div class="card-title">
              <span>金额拆解与卖家备注</span>
              <span class="pay-highlight">实付 {{ formatYuan(detail.payAmount) }}</span>
            </div>
          </template>

          <div class="amount-list">
            <div class="amount-row">
              <span>商品总额（共 {{ detail.quantity }} 件）</span>
              <span>{{ formatYuan(detail.goodsAmount) }}</span>
            </div>
            <div v-if="(detail.promotionSummary?.fullReductionAmount ?? 0) > 0" class="amount-row">
              <span>满减优惠</span>
              <span class="discount">-{{ formatYuan(detail.promotionSummary?.fullReductionAmount) }}</span>
            </div>
            <div v-if="(detail.promotionSummary?.couponAmount ?? 0) > 0" class="amount-row">
              <span>优惠券抵扣</span>
              <span class="discount">-{{ formatYuan(detail.promotionSummary?.couponAmount) }}</span>
            </div>
            <div
              v-if="detail.promotionAmount > 0 && !detail.promotionSummary"
              class="amount-row"
            >
              <span>促销优惠</span>
              <span class="discount">-{{ formatYuan(detail.promotionAmount) }}</span>
            </div>
            <div v-if="detail.pointsAmount > 0" class="amount-row">
              <span>积分抵扣（使用 {{ detail.pointsUsed }} 积分）</span>
              <span class="discount">-{{ formatYuan(detail.pointsAmount) }}</span>
            </div>
            <div class="amount-row">
              <span>运费</span>
              <span>{{ formatYuan(detail.freightAmount) }}</span>
            </div>
            <div class="amount-row total">
              <span>订单实付</span>
              <span class="pay-highlight">{{ formatYuan(detail.payAmount) }}</span>
            </div>
          </div>

          <div class="remark-box">
            <div class="remark-label">卖家备注（仅商家内部可见）</div>
            <template v-if="canManage">
              <el-input
                v-model="remarkInput"
                type="textarea"
                :rows="2"
                maxlength="255"
                show-word-limit
                placeholder="填写内部备注，例如：客户要求冷链加冰袋"
              />
              <div class="remark-footer">
                <span v-if="remarkError" class="remark-error">{{ remarkError }}</span>
                <span v-else class="remark-hint">修改后将记入订单操作日志</span>
                <el-button type="primary" size="small" :loading="remarkSaving" @click="saveRemark">保存备注</el-button>
              </div>
            </template>
            <div v-else class="remark-readonly">{{ detail.sellerRemark || '暂无卖家备注' }}</div>
          </div>
        </el-card>
      </div>

      <!-- 快递包裹列表（仅快递单展示） -->
      <el-card v-if="detail.fulfillmentType === 'EXPRESS'" shadow="never" class="section-card">
        <template #header>
          <div class="card-title">
            <span>已发包裹与物流状态（{{ detail.shipments.length }} 个）</span>
            <div class="shipment-head-right">
              <span class="hint">异常件（疑难 / 退回 / 拒签）以红色标签高亮</span>
              <el-button v-if="canShip" type="primary" size="small" @click="openShipDialog">
                {{ detail.shipments.length > 0 ? `继续发包裹 ${nextPackageSeq}` : '立即发货' }}
              </el-button>
            </div>
          </div>
        </template>

        <div v-if="detail.shipments.length > 0" class="shipment-list">
          <div
            v-for="pkg in detail.shipments"
            :key="pkg.shipmentId"
            class="shipment-card"
            :class="{ abnormal: isAbnormalShipment(pkg) }"
          >
            <div class="shipment-top">
              <div class="shipment-title">
                <strong>包裹 {{ pkg.packageSeq }}</strong>
                <span>· {{ pkg.companyName }}</span>
                <span class="mono">· {{ pkg.waybillNo }}</span>
                <el-tag
                  v-if="isAbnormalShipment(pkg)"
                  type="danger"
                  effect="dark"
                  size="small"
                  class="abnormal-pill"
                >
                  物流异常
                </el-tag>
              </div>
              <div class="shipment-top-actions">
                <el-tag :type="shipmentTrackTagType(pkg)" size="small" effect="light">
                  {{ shipmentTrackLabel(pkg) }}
                </el-tag>
                <el-button
                  size="small"
                  plain
                  :data-testid="`toggle-trace-${pkg.shipmentId}`"
                  @click="toggleShipmentTrace(pkg)"
                >
                  {{ isTraceExpanded(pkg.shipmentId) ? '收起物流轨迹' : '查看物流轨迹' }}
                </el-button>
              </div>
            </div>
            <div class="shipment-items">
              商品：{{ pkg.items.map((i) => shipmentItemLabel(i.itemOrderId, i.quantity)).join('；') }}
            </div>
            <div class="shipment-times">
              <span>发货时间：{{ formatDateTime(pkg.shippedAt) }}</span>
              <span v-if="pkg.lastTrackAt">最近轨迹：{{ formatDateTime(pkg.lastTrackAt) }}</span>
              <span v-if="pkg.signedAt" class="signed-time">签收时间：{{ formatDateTime(pkg.signedAt) }}</span>
            </div>

            <!-- 包裹物流轨迹时间线 -->
            <div
              v-if="isTraceExpanded(pkg.shipmentId)"
              class="trace-panel"
              :data-testid="`trace-panel-${pkg.shipmentId}`"
            >
              <div class="trace-toolbar">
                <span class="trace-meta">
                  <template v-if="getTraceState(pkg.shipmentId).summary?.lastTrackAt">
                    最近更新：{{ formatDateTime(getTraceState(pkg.shipmentId).summary?.lastTrackAt) }}
                  </template>
                  <template v-else>物流轨迹按时间倒序展示</template>
                </span>
                <el-button
                  size="small"
                  type="primary"
                  plain
                  :loading="getTraceState(pkg.shipmentId).refreshing"
                  :disabled="getTraceState(pkg.shipmentId).loading || getTraceState(pkg.shipmentId).refreshing"
                  :data-testid="`refresh-trace-${pkg.shipmentId}`"
                  @click="fetchShipmentTrace(pkg.shipmentId, true)"
                >
                  刷新最新轨迹
                </el-button>
              </div>

              <el-skeleton
                v-if="getTraceState(pkg.shipmentId).loading && !getTraceState(pkg.shipmentId).summary"
                :rows="3"
                animated
              />

              <div v-else-if="getTraceState(pkg.shipmentId).error" class="trace-error">
                <el-alert
                  :title="getTraceState(pkg.shipmentId).error"
                  type="error"
                  show-icon
                  :closable="false"
                />
                <el-button
                  size="small"
                  class="trace-retry-btn"
                  @click="fetchShipmentTrace(pkg.shipmentId, false)"
                >
                  重试
                </el-button>
              </div>

              <el-timeline
                v-else-if="(getTraceState(pkg.shipmentId).summary?.traces.length ?? 0) > 0"
                class="trace-timeline"
              >
                <el-timeline-item
                  v-for="(node, idx) in getTraceState(pkg.shipmentId).summary?.traces ?? []"
                  :key="node.id"
                  :timestamp="formatDateTime(node.traceTime)"
                  :type="traceNodeType(pkg, idx)"
                  :hollow="idx > 0"
                  placement="top"
                >
                  <div class="trace-node-head">
                    <el-tag
                      v-if="node.state"
                      size="small"
                      :type="idx === 0 ? shipmentTrackTagType(pkg) : 'info'"
                      effect="plain"
                    >
                      {{ node.state }}
                    </el-tag>
                    <span v-if="node.areaName" class="trace-area">{{ node.areaName }}</span>
                  </div>
                  <div class="trace-context" :class="{ latest: idx === 0, abnormal: idx === 0 && isAbnormalShipment(pkg) }">
                    {{ node.context }}
                  </div>
                </el-timeline-item>
              </el-timeline>

              <div v-else class="trace-empty">
                暂无物流轨迹，可点击「刷新最新轨迹」主动同步
              </div>
            </div>
          </div>
        </div>
        <el-empty v-else description="暂未发出任何包裹" :image-size="60" />

        <div v-if="shipSummary.remainingQty > 0" class="remaining-bar">
          <span>待发商品：共 <strong>{{ shipSummary.remainingQty }}</strong> 件（已发 {{ shipSummary.shippedQty }} / {{ shipSummary.totalQty }} 件）</span>
          <el-button v-if="canShip" link type="primary" @click="openShipDialog">去分包发货 →</el-button>
        </div>
      </el-card>

      <!-- 商品明细表 -->
      <el-card shadow="never" class="section-card">
        <template #header>
          <div class="card-title">
            <span>商品明细</span>
            <span class="hint">共 {{ detail.quantity }} 件商品</span>
          </div>
        </template>

        <el-table :data="detail.items" row-key="itemOrderId">
          <el-table-column label="商品信息" min-width="260">
            <template #default="{ row }">
              <div class="item-title">{{ row.title }}</div>
              <div v-if="row.specText" class="item-spec">{{ row.specText }}</div>
            </template>
          </el-table-column>
          <el-table-column label="单价" width="110" align="right">
            <template #default="{ row }">{{ formatYuan(row.unitPrice) }}</template>
          </el-table-column>
          <el-table-column prop="quantity" label="购买数量" width="96" align="right" />
          <el-table-column v-if="detail.fulfillmentType === 'EXPRESS'" prop="shippedQty" label="已发数量" width="96" align="right" />
          <el-table-column v-if="detail.fulfillmentType === 'EXPRESS'" label="剩余可发" width="104" align="right">
            <template #default="{ row }">
              <span :class="{ 'remaining-highlight': row.remainingShipQty > 0 }">{{ row.remainingShipQty }}</span>
            </template>
          </el-table-column>
          <el-table-column label="实付小计" width="120" align="right">
            <template #default="{ row }">
              <strong>{{ formatYuan(row.payAmount) }}</strong>
            </template>
          </el-table-column>
        </el-table>
      </el-card>

      <!-- 操作日志时间轴 -->
      <el-card shadow="never" class="section-card">
        <template #header>
          <div class="card-title">
            <span>操作日志</span>
            <span class="hint">按时间记录状态流转、分包发货、备注与核销</span>
          </div>
        </template>

        <el-timeline v-if="detail.operateLogs.length > 0" class="log-timeline">
          <el-timeline-item
            v-for="log in detail.operateLogs"
            :key="log.id"
            :timestamp="formatDateTime(log.createdAt)"
            placement="top"
          >
            <div class="log-title">
              <strong>{{ operateTypeLabel(log.operateType) }}</strong>
              <el-tag size="small" type="info" effect="plain" class="ml-6">{{ operatorTypeLabel(log.operatorType) }}</el-tag>
            </div>
            <div v-if="log.remark" class="log-remark">{{ log.remark }}</div>
          </el-timeline-item>
        </el-timeline>
        <el-empty v-else description="暂无操作日志" :image-size="60" />
      </el-card>

      <ShipmentDialog
        v-model="shipDialogVisible"
        :shop-order-id="detail.shopOrderId"
        :order-no="detail.orderNo"
        :next-package-seq="nextPackageSeq"
        :items="detail.items"
        :companies="companies"
        @shipped="onShipped"
      />
    </template>
  </div>
</template>

<style scoped>
.page-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 16px;
}
.head-left {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
.head-left h2 {
  margin: 0;
  font-size: 18px;
}
.head-actions {
  display: flex;
  gap: 8px;
}
.section-card {
  margin-bottom: 16px;
}
.cancel-reason {
  margin-top: 12px;
  padding: 8px 12px;
  border-radius: 6px;
  background: var(--el-fill-color-light);
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
.info-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 16px;
  margin-bottom: 16px;
}
@media (max-width: 1080px) {
  .info-grid {
    grid-template-columns: 1fr;
  }
}
.card-title {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  font-size: 14px;
  font-weight: 600;
}
.hint {
  font-size: 12px;
  font-weight: 400;
  color: var(--el-text-color-secondary);
}
.overdue-text {
  color: var(--el-color-danger);
  font-weight: 500;
}
.ml-6 {
  margin-left: 6px;
}
.mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
}
.sub-inline {
  margin-left: 8px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.amount-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding-bottom: 12px;
  border-bottom: 1px solid var(--el-border-color-lighter);
}
.amount-row {
  display: flex;
  justify-content: space-between;
  font-size: 13px;
  color: var(--el-text-color-regular);
}
.amount-row.total {
  margin-top: 4px;
  padding-top: 8px;
  border-top: 1px dashed var(--el-border-color);
  font-size: 14px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}
.discount {
  color: var(--el-color-danger);
}
.pay-highlight {
  color: var(--el-color-primary);
  font-weight: 600;
}
.remark-box {
  margin-top: 14px;
}
.remark-label {
  font-size: 13px;
  font-weight: 500;
  margin-bottom: 8px;
}
.remark-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: 8px;
}
.remark-hint {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.remark-error {
  font-size: 12px;
  color: var(--el-color-danger);
}
.remark-readonly {
  font-size: 13px;
  color: var(--el-text-color-regular);
  padding: 8px 10px;
  border-radius: 6px;
  background: var(--el-fill-color-light);
}
.shipment-head-right {
  display: flex;
  align-items: center;
  gap: 12px;
}
.shipment-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.shipment-card {
  padding: 12px 14px;
  border-radius: 8px;
  border: 1px solid var(--el-border-color-lighter);
  background: var(--el-fill-color-blank);
}
.shipment-card.abnormal {
  border-color: var(--el-color-danger-light-7);
  background: var(--el-color-danger-light-9);
}
.shipment-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
.shipment-title {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  font-size: 14px;
}
.shipment-top-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-shrink: 0;
}
.abnormal-pill {
  font-weight: 600;
}
.shipment-items {
  margin-top: 6px;
  font-size: 13px;
  color: var(--el-text-color-regular);
}
.shipment-times {
  margin-top: 6px;
  display: flex;
  flex-wrap: wrap;
  gap: 16px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.signed-time {
  color: var(--el-color-success);
  font-weight: 500;
}
.trace-panel {
  margin-top: 12px;
  padding-top: 12px;
  border-top: 1px dashed var(--el-border-color);
}
.trace-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 12px;
}
.trace-meta {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.trace-error {
  display: flex;
  align-items: center;
  gap: 10px;
}
.trace-retry-btn {
  flex-shrink: 0;
}
.trace-timeline {
  padding-left: 4px;
}
.trace-node-head {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 4px;
}
.trace-area {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.trace-context {
  font-size: 13px;
  line-height: 1.5;
  color: var(--el-text-color-regular);
}
.trace-context.latest {
  color: var(--el-text-color-primary);
  font-weight: 500;
}
.trace-context.latest.abnormal {
  color: var(--el-color-danger);
}
.trace-empty {
  padding: 14px 12px;
  text-align: center;
  font-size: 13px;
  color: var(--el-text-color-secondary);
  background: var(--el-fill-color-light);
  border-radius: 6px;
}
.remaining-bar {
  margin-top: 12px;
  padding: 10px 12px;
  border-radius: 6px;
  background: var(--cs-banner-bg);
  border: 1px solid var(--cs-banner-border);
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 13px;
}
.item-title {
  font-weight: 500;
}
.item-spec {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  margin-top: 2px;
}
.remaining-highlight {
  color: var(--el-color-warning);
  font-weight: 600;
}
.log-timeline {
  padding-left: 4px;
}
.log-title {
  display: flex;
  align-items: center;
  font-size: 13px;
}
.log-remark {
  margin-top: 4px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
</style>
