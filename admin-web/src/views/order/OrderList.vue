<script setup lang="ts">
import { computed, inject, onMounted, reactive, ref, watch } from 'vue'
import { routeLocationKey, useRouter } from 'vue-router'
import { orderApi } from '@/api/order'
import { useMerchantContextStore } from '@/stores/useMerchantContextStore'
import type { LogisticsCompany, MerchantOrderListItem } from '@/types/order'
import { formatDateTime } from '@/utils/format'
import ShipmentDialog from './ShipmentDialog.vue'
import {
  buildOrderListQuery,
  canShipOrder,
  createDefaultOrderFilters,
  formatPickupSlot,
  formatYuan,
  FULFILLMENT_LABEL,
  isPartialShipped,
  ORDER_LIST_TABS,
  orderShipSummary,
  orderStatusLabel,
  orderStatusTagType,
  resolveOrderListInitialState,
  summarizeOrderItems,
  validateBuyerPhoneFilter,
  type OrderListTabKey,
} from './order'

const route = inject(routeLocationKey, null)
const router = useRouter()
const contextStore = useMerchantContextStore()

const canManage = computed(() => contextStore.can('order:manage'))
const canVerifyPickup = computed(() => contextStore.can('pickup:verify'))
const stores = computed(() => contextStore.context?.stores ?? [])
const allLocations = computed(() => contextStore.context?.allLocations ?? false)

const activeTab = ref<OrderListTabKey>('ALL')
const filters = reactive(createDefaultOrderFilters())
const phoneError = ref('')
const page = reactive({ pageNo: 1, pageSize: 20 })
const orders = ref<MerchantOrderListItem[]>([])
const total = ref(0)
const loading = ref(false)

const tabLocksFulfillment = computed(() => activeTab.value === 'PAID_EXPRESS' || activeTab.value === 'PAID_PICKUP')

// 快捷分包发货弹窗
const companies = ref<LogisticsCompany[]>([])
const shipDialogVisible = ref(false)
const shippingOrder = ref<MerchantOrderListItem | null>(null)
const shippingNextSeq = ref(1)

async function ensureCompanies() {
  if (companies.value.length > 0) {
    return
  }
  companies.value = await orderApi.listLogisticsCompanies().catch(() => [])
}

async function loadOrders() {
  phoneError.value = validateBuyerPhoneFilter(filters.buyerPhone)
  if (phoneError.value) {
    return
  }
  loading.value = true
  try {
    const query = buildOrderListQuery(activeTab.value, filters, page.pageNo, page.pageSize, contextStore.currentStoreId)
    const res = await orderApi.list(query)
    orders.value = res.list
    total.value = res.total
  } finally {
    loading.value = false
  }
}

function handleTabChange() {
  if (activeTab.value === 'PAID_EXPRESS') {
    filters.fulfillmentType = 'EXPRESS'
  } else if (activeTab.value === 'PAID_PICKUP') {
    filters.fulfillmentType = 'PICKUP'
  } else if (filters.fulfillmentType && !tabLocksFulfillment.value) {
    // 保留用户主动选择的履约方式筛选
  }
  page.pageNo = 1
  void loadOrders()
}

function handleSearch() {
  page.pageNo = 1
  void loadOrders()
}

function handleReset() {
  Object.assign(filters, createDefaultOrderFilters())
  if (activeTab.value === 'PAID_EXPRESS') {
    filters.fulfillmentType = 'EXPRESS'
  } else if (activeTab.value === 'PAID_PICKUP') {
    filters.fulfillmentType = 'PICKUP'
  }
  phoneError.value = ''
  page.pageNo = 1
  void loadOrders()
}

function handlePageChange(pageNo: number) {
  page.pageNo = pageNo
  void loadOrders()
}

function handleSizeChange(pageSize: number) {
  page.pageSize = pageSize
  page.pageNo = 1
  void loadOrders()
}

function goDetail(order: MerchantOrderListItem) {
  void router.push({ name: 'merchant-order-detail', params: { id: order.shopOrderId } })
}

function goPickup() {
  void router.push({ name: 'merchant-pickup' })
}

async function openQuickShip(order: MerchantOrderListItem) {
  await ensureCompanies()
  // 从详情获取当前已有包裹数，以便弹窗标题显示准确的「包裹 N」
  const detail = await orderApi.detail(order.shopOrderId).catch(() => null)
  shippingOrder.value = detail
    ? {
        ...order,
        items: detail.items,
      }
    : order
  shippingNextSeq.value = (detail?.shipments.length ?? 0) + 1
  shipDialogVisible.value = true
}

function onShipped() {
  void loadOrders()
}

function applyRouteQuery() {
  const initial = resolveOrderListInitialState(
    (route?.query ?? {}) as Record<string, unknown>,
    stores.value.map((s) => s.id),
  )
  activeTab.value = initial.tab
  Object.assign(filters, initial.filters)
}

watch(
  () => contextStore.currentStoreId,
  (nextStoreId) => {
    if (filters.locationId && filters.locationId !== (nextStoreId ?? '')) {
      filters.locationId = ''
    }
    page.pageNo = 1
    void loadOrders()
  },
)

watch(
  () => route?.fullPath,
  () => {
    applyRouteQuery()
    page.pageNo = 1
    void loadOrders()
  },
)

onMounted(() => {
  applyRouteQuery()
  void loadOrders()
})
</script>

<template>
  <div class="order-list-page">
    <div class="page-head">
      <h2>订单列表</h2>
      <span class="hint">不新增「部分发货」状态：待发货内以标签区分，超期未取不自动退款</span>
    </div>

    <el-card shadow="never" class="main-card">
      <el-tabs v-model="activeTab" class="status-tabs" @tab-change="handleTabChange">
        <el-tab-pane v-for="tab in ORDER_LIST_TABS" :key="tab.key" :label="tab.label" :name="tab.key" />
      </el-tabs>

      <el-form class="filter-bar" inline @submit.prevent="handleSearch">
        <el-form-item>
          <el-input
            v-model="filters.orderNo"
            placeholder="订单号（精确或前缀）"
            clearable
            style="width: 200px"
            @clear="handleSearch"
          />
        </el-form-item>
        <el-form-item :error="phoneError">
          <el-input
            v-model="filters.buyerPhone"
            placeholder="买家 11 位手机号"
            clearable
            maxlength="11"
            style="width: 170px"
            @clear="handleSearch"
          />
        </el-form-item>
        <el-form-item>
          <el-select
            v-model="filters.fulfillmentType"
            placeholder="履约方式：全部"
            clearable
            :disabled="tabLocksFulfillment"
            style="width: 150px"
            @change="handleSearch"
          >
            <el-option value="EXPRESS" label="快递配送" />
            <el-option value="PICKUP" label="到店自提" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="stores.length > 0">
          <el-select
            v-model="filters.locationId"
            :placeholder="allLocations ? '门店：全部门店' : '选择门店'"
            clearable
            style="width: 170px"
            @change="handleSearch"
          >
            <el-option v-for="s in stores" :key="s.id" :value="s.id" :label="s.name" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-date-picker
            v-model="filters.createdRange"
            type="daterange"
            value-format="YYYY-MM-DD"
            start-placeholder="下单开始日期"
            end-placeholder="结束日期"
            style="width: 240px"
          />
        </el-form-item>
        <el-form-item>
          <el-checkbox v-model="filters.pickupOverdue" @change="handleSearch">仅看逾期未自提</el-checkbox>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" native-type="submit">筛选</el-button>
          <el-button @click="handleReset">重置</el-button>
        </el-form-item>
      </el-form>

      <el-table v-loading="loading" :data="orders" row-key="shopOrderId" empty-text="暂无符合条件的订单">
        <el-table-column label="订单编号 / 商品摘要" min-width="220">
          <template #default="{ row }">
            <div class="order-no-row">
              <button type="button" class="order-no-link" @click="goDetail(row)">{{ row.orderNo }}</button>
              <el-tag v-if="row.sellerRemark" size="small" type="info" effect="plain">有备注</el-tag>
            </div>
            <div class="item-summary" :title="summarizeOrderItems(row.items)">
              {{ summarizeOrderItems(row.items) }}
            </div>
          </template>
        </el-table-column>

        <el-table-column label="履约方式" width="92">
          <template #default="{ row }">
            <el-tag :type="row.fulfillmentType === 'EXPRESS' ? 'primary' : 'warning'" effect="light" size="small">
              {{ FULFILLMENT_LABEL[row.fulfillmentType as 'EXPRESS' | 'PICKUP'] }}
            </el-tag>
          </template>
        </el-table-column>

        <el-table-column label="履约门店" min-width="108">
          <template #default="{ row }">
            {{ row.pickupLocationName || row.locationName || '—' }}
          </template>
        </el-table-column>

        <el-table-column label="买家与时间" min-width="175">
          <template #default="{ row }">
            <div class="buyer-line">
              <span>{{ row.customerNickname || '微信用户' }}</span>
              <span class="phone">{{ row.customerMaskedPhone || '—' }}</span>
            </div>
            <div v-if="row.fulfillmentType === 'PICKUP'" class="sub-line" :class="{ overdue: row.pickupOverdue, slot: !row.pickupOverdue && row.status === 'PAID' }">
              预约：{{ formatPickupSlot(row.pickupDate, row.pickupSlotStart, row.pickupSlotEnd) }}
            </div>
            <div v-else-if="isPartialShipped(row.status, row.statusEx)" class="sub-line">
              已发 {{ orderShipSummary(row.items).shippedQty }}/{{ orderShipSummary(row.items).totalQty }} 件 · 剩余 {{ orderShipSummary(row.items).remainingQty }} 件待发
            </div>
            <div v-else class="sub-line">
              下单：{{ formatDateTime(row.createdAt) }}
            </div>
          </template>
        </el-table-column>

        <el-table-column label="实付金额" width="106" align="right">
          <template #default="{ row }">
            <div class="pay-amount">{{ formatYuan(row.payAmount) }}</div>
            <div v-if="row.freightAmount > 0" class="sub-line">含运费 {{ formatYuan(row.freightAmount) }}</div>
          </template>
        </el-table-column>

        <el-table-column label="状态与标签" width="144">
          <template #default="{ row }">
            <div class="tag-group">
              <el-tag :type="orderStatusTagType(row.status, row.fulfillmentType)" size="small">
                {{ orderStatusLabel(row.status, row.fulfillmentType) }}
              </el-tag>
              <el-tag v-if="isPartialShipped(row.status, row.statusEx)" type="primary" effect="plain" size="small">
                部分发货
              </el-tag>
              <el-tag v-if="row.pickupOverdue" type="danger" effect="light" size="small">
                超期未取
              </el-tag>
            </div>
          </template>
        </el-table-column>

        <el-table-column label="操作" width="120">
          <template #default="{ row }">
            <div class="actions">
              <el-button
                v-if="canManage && canShipOrder(row)"
                link
                type="primary"
                @click="openQuickShip(row)"
              >
                {{ isPartialShipped(row.status, row.statusEx) ? '继续发货' : '发货' }}
              </el-button>
              <el-button
                v-else-if="canVerifyPickup && row.fulfillmentType === 'PICKUP' && row.status === 'PAID'"
                link
                type="primary"
                @click="goPickup"
              >
                去核销
              </el-button>
              <el-button link type="primary" @click="goDetail(row)">详情</el-button>
            </div>
          </template>
        </el-table-column>
      </el-table>

      <el-pagination
        v-if="total > 0"
        class="pager"
        layout="total, sizes, prev, pager, next"
        :total="total"
        :page-sizes="[10, 20, 50]"
        :page-size="page.pageSize"
        :current-page="page.pageNo"
        @current-change="handlePageChange"
        @size-change="handleSizeChange"
      />
    </el-card>

    <ShipmentDialog
      v-if="shippingOrder"
      v-model="shipDialogVisible"
      :shop-order-id="shippingOrder.shopOrderId"
      :order-no="shippingOrder.orderNo"
      :next-package-seq="shippingNextSeq"
      :items="shippingOrder.items"
      :companies="companies"
      @shipped="onShipped"
    />
  </div>
</template>

<style scoped>
.page-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 16px;
}
.page-head h2 {
  margin: 0;
  font-size: 18px;
}
.hint {
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
.main-card :deep(.el-card__body) {
  padding-top: 8px;
}
.status-tabs {
  margin-bottom: 8px;
}
.filter-bar {
  margin-bottom: 4px;
}
.filter-bar :deep(.el-form-item) {
  margin-right: 10px;
  margin-bottom: 12px;
}
.order-no-row {
  display: flex;
  align-items: center;
  gap: 8px;
}
.order-no-link {
  border: 0;
  padding: 0;
  background: transparent;
  color: var(--el-text-color-primary);
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
}
.order-no-link:hover {
  color: var(--el-color-primary);
}
.item-summary {
  margin-top: 4px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.buyer-line {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
}
.phone {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.sub-line {
  margin-top: 3px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.sub-line.slot {
  color: var(--el-color-primary);
}
.sub-line.overdue {
  color: var(--el-color-danger);
  font-weight: 500;
}
.pay-amount {
  font-size: 14px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}
.tag-group {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}
.actions {
  display: flex;
  align-items: center;
  gap: 4px;
}
.pager {
  margin-top: 16px;
  justify-content: flex-end;
}
</style>
