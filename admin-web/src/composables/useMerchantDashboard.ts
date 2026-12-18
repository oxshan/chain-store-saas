import { computed, onScopeDispose, ref, watch } from 'vue'
import { ApiError } from '@/api'
import {
  dashboardApi,
  type DashboardOverview,
  type DashboardPending,
  type DashboardStoreOrder,
  type DashboardToday,
} from '@/api/dashboard'
import { useMerchantContextStore } from '@/stores/useMerchantContextStore'

const SHANGHAI_OFFSET_MS = 8 * 3600 * 1000

export type PendingCardKey = 'shipment' | 'pickup' | 'afterSale' | 'stockWarning'

export interface PendingCardRoute {
  name: string
  query: Record<string, string>
}

export interface PendingCardItem {
  key: PendingCardKey
  label: string
  actionLabel: string
  count: number
  overdueCount: number
  danger: boolean
  hint: string
  permission: string
  allowed: boolean
  disabledReason: string
  to: PendingCardRoute
}

/** 金额分转人民币元格式化（如 1864200 → ¥18,642.00，0 / null / NaN → ¥0.00）。 */
export function formatDashboardYuan(fen: number | null | undefined): string {
  const value = typeof fen === 'number' && Number.isFinite(fen) ? fen : 0
  const sign = value < 0 ? '-' : ''
  const formatted = (Math.abs(value) / 100).toLocaleString('en-US', {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  })
  return `${sign}¥${formatted}`
}

/** 今日客单价展示：0 单稳定显示 ¥0.00。 */
export function formatTodayAvgOrderAmount(today: DashboardToday | null | undefined): string {
  if (!today || today.orderCount <= 0) {
    return formatDashboardYuan(0)
  }
  return formatDashboardYuan(today.avgOrderAmount)
}

function formatShanghaiTimestamp(now: Date = new Date()): string {
  const shanghai = new Date(now.getTime() + SHANGHAI_OFFSET_MS)
  const y = shanghai.getUTCFullYear()
  const m = String(shanghai.getUTCMonth() + 1).padStart(2, '0')
  const d = String(shanghai.getUTCDate()).padStart(2, '0')
  const hh = String(shanghai.getUTCHours()).padStart(2, '0')
  const mm = String(shanghai.getUTCMinutes()).padStart(2, '0')
  const ss = String(shanghai.getUTCSeconds()).padStart(2, '0')
  return `${y}-${m}-${d} ${hh}:${mm}:${ss}`
}

function formatLoadError(cause: unknown): string {
  if (cause instanceof ApiError && cause.message) {
    return cause.message
  }
  return '加载经营概况失败，请重试'
}

const EMPTY_PENDING: DashboardPending = {
  pendingShipmentCount: 0,
  pendingPickupCount: 0,
  overduePickupCount: 0,
  pendingAfterSaleCount: 0,
  stockWarningCount: 0,
}

export function useMerchantDashboard() {
  const store = useMerchantContextStore()

  const canViewDashboard = computed(() => store.can('dashboard:view'))
  const allLocations = computed(() => Boolean(store.context?.allLocations))
  const stores = computed(() => store.context?.stores ?? [])
  /** 全门店权限且门店数 > 1 时可自由切换门店；店长与单店锁定当前可见范围 */
  const canSwitchStore = computed(() => allLocations.value && stores.value.length > 1)

  function resolveSelectedLocationId(): string {
    const ctx = store.context
    if (!ctx) {
      return ''
    }
    if (ctx.allLocations) {
      if (ctx.stores.length <= 1) {
        return ''
      }
      return store.currentStoreId && ctx.stores.some((s) => s.id === store.currentStoreId) ? store.currentStoreId : ''
    }
    if (store.currentStoreId && ctx.stores.some((s) => s.id === store.currentStoreId)) {
      return store.currentStoreId
    }
    return ctx.stores[0]?.id ?? ''
  }

  const selectedLocationId = ref<string>(resolveSelectedLocationId())
  const effectiveLocationId = computed<string | undefined>(() => selectedLocationId.value || undefined)

  const activeScopeLabel = computed(() => {
    const ctx = store.context
    if (!ctx) {
      return ''
    }
    if (canSwitchStore.value) {
      if (selectedLocationId.value) {
        return ctx.stores.find((s) => s.id === selectedLocationId.value)?.name ?? selectedLocationId.value
      }
      return `全部门店（${ctx.stores.length} 家）`
    }
    if (ctx.allLocations) {
      return ctx.stores.length === 1 ? ctx.stores[0].name : '全部门店'
    }
    if (selectedLocationId.value) {
      return ctx.stores.find((s) => s.id === selectedLocationId.value)?.name ?? selectedLocationId.value
    }
    return ctx.stores.length ? ctx.stores.map((s) => s.name).join('、') : '暂未分配门店'
  })

  const overview = ref<DashboardOverview | null>(null)
  const loading = ref(false)
  const error = ref('')
  const lastUpdatedAt = ref('')

  let requestSeq = 0

  async function load(options?: { clearData?: boolean }): Promise<void> {
    const seq = ++requestSeq
    if (!store.context || !canViewDashboard.value) {
      overview.value = null
      error.value = ''
      loading.value = false
      return
    }
    if (options?.clearData) {
      overview.value = null
    }
    loading.value = true
    error.value = ''
    try {
      const data = await dashboardApi.overview(effectiveLocationId.value)
      if (seq !== requestSeq) {
        return
      }
      overview.value = data
      lastUpdatedAt.value = formatShanghaiTimestamp()
    } catch (cause) {
      if (seq !== requestSeq) {
        return
      }
      error.value = formatLoadError(cause)
    } finally {
      if (seq === requestSeq) {
        loading.value = false
      }
    }
  }

  function refresh(): Promise<void> {
    return load()
  }

  function selectLocation(locationId: string) {
    if (!canSwitchStore.value) {
      return
    }
    const normalized = locationId && stores.value.some((s) => s.id === locationId) ? locationId : ''
    if (normalized === selectedLocationId.value) {
      return
    }
    selectedLocationId.value = normalized
    const nextStoreId = normalized || null
    if (typeof localStorage !== 'undefined') {
      store.selectStore(nextStoreId)
    } else {
      store.currentStoreId = nextStoreId
    }
  }

  watch(
    [() => store.context, () => store.context?.merchant.id, () => store.currentStoreId],
    () => {
      selectedLocationId.value = resolveSelectedLocationId()
    },
    { flush: 'sync' },
  )

  const scopeKey = computed<string | null>(() => {
    if (!store.context || !canViewDashboard.value) {
      return null
    }
    return `${store.context.merchant.id}:${effectiveLocationId.value ?? 'ALL'}`
  })

  watch(
    scopeKey,
    (next, prev) => {
      void load({ clearData: prev !== undefined && next !== prev })
    },
    { immediate: true },
  )

  onScopeDispose(() => {
    requestSeq++
  })

  const pendingCards = computed<PendingCardItem[]>(() => {
    const pending = overview.value?.pending ?? EMPTY_PENDING
    const locQuery: Record<string, string> = effectiveLocationId.value ? { locationId: effectiveLocationId.value } : {}
    const canOrder = store.can('order:view')
    const canAfterSale = store.can('after-sale:view')
    const canInventory = store.can('inventory:view')

    return [
      {
        key: 'shipment',
        label: '待发货',
        actionLabel: '去发货',
        count: pending.pendingShipmentCount,
        overdueCount: 0,
        danger: false,
        hint: '快递配送待发货订单',
        permission: 'order:view',
        allowed: canOrder,
        disabledReason: '暂无订单查看权限',
        to: {
          name: 'merchant-orders',
          query: { fulfillmentType: 'EXPRESS', status: 'PAID', ...locQuery },
        },
      },
      {
        key: 'pickup',
        label: '待自提',
        actionLabel: '去查看',
        count: pending.pendingPickupCount,
        overdueCount: pending.overduePickupCount,
        danger: pending.overduePickupCount > 0,
        hint: pending.overduePickupCount > 0 ? `含 ${pending.overduePickupCount} 单超期未取` : '到店自提待核销订单',
        permission: 'order:view',
        allowed: canOrder,
        disabledReason: '暂无订单查看权限',
        to: {
          name: 'merchant-orders',
          query: { fulfillmentType: 'PICKUP', status: 'PAID', ...locQuery },
        },
      },
      {
        key: 'afterSale',
        label: '售后待审核',
        actionLabel: '去审核',
        count: pending.pendingAfterSaleCount,
        overdueCount: 0,
        danger: false,
        hint: '待商户审核售后申请',
        permission: 'after-sale:view',
        allowed: canAfterSale,
        disabledReason: '暂无售后查看权限',
        to: {
          name: 'merchant-after-sales',
          query: { status: 'PENDING_REVIEW', ...locQuery },
        },
      },
      {
        key: 'stockWarning',
        label: '库存预警',
        actionLabel: '去补货',
        count: pending.stockWarningCount,
        overdueCount: 0,
        danger: pending.stockWarningCount > 0,
        hint: '低于或等于预警阈值 SKU',
        permission: 'inventory:view',
        allowed: canInventory,
        disabledReason: '暂无库存查看权限',
        to: {
          name: 'merchant-inventory',
          query: { lowStockOnly: 'true', ...locQuery },
        },
      },
    ]
  })

  const todayMetrics = computed(() => {
    const today = overview.value?.today
    return {
      paidAmountText: formatDashboardYuan(today?.paidAmount),
      orderCount: today?.orderCount ?? 0,
      avgOrderAmountText: formatTodayAvgOrderAmount(today),
      newMemberCount: today?.newMemberCount ?? 0,
    }
  })

  const storeOrders = computed<DashboardStoreOrder[]>(() => overview.value?.storeOrders ?? [])

  return {
    canViewDashboard,
    allLocations,
    stores,
    canSwitchStore,
    selectedLocationId,
    effectiveLocationId,
    activeScopeLabel,
    overview,
    loading,
    error,
    lastUpdatedAt,
    pendingCards,
    todayMetrics,
    storeOrders,
    load,
    refresh,
    selectLocation,
  }
}
