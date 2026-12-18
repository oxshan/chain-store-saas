import { createPinia, setActivePinia } from 'pinia'
import { effectScope, nextTick } from 'vue'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { DashboardOverview } from '@/api/dashboard'
import { ApiError } from '@/api/http'
import { useMerchantContextStore } from '@/stores/useMerchantContextStore'
import type { MeContext } from '@/types/merchantAuth'
import {
  formatDashboardYuan,
  formatTodayAvgOrderAmount,
  useMerchantDashboard,
} from './useMerchantDashboard'

const api = vi.hoisted(() => ({ overview: vi.fn() }))
vi.mock('@/api/dashboard', () => ({ dashboardApi: api }))
vi.mock('@/api', () => import('@/api/http'))
vi.mock('@/api/merchantAuth', () => ({ merchantAuthApi: {} }))

function makeContext(overrides: Partial<MeContext> = {}): MeContext {
  return {
    merchant: {
      id: '1001',
      shopCode: 'JZDG01',
      name: '橘子蛋糕',
      businessMode: 'CHAIN',
      inventoryMode: 'PER_STORE',
      status: 'ACTIVE',
      planExpireAt: null,
      planExpired: false,
    },
    staff: { id: '2001', name: '陈晓橙', phone: '13800138000', role: 'OWNER' },
    passwordSet: true,
    allLocations: true,
    stores: [
      { id: '11', code: 'S01', name: '静安寺烘焙坊', type: 'STORE', status: 'ACTIVE' },
      { id: '12', code: 'S02', name: '新天地手作店', type: 'STORE', status: 'ACTIVE' },
      { id: '13', code: 'S03', name: '徐家汇港汇店', type: 'STORE', status: 'ACTIVE' },
    ],
    permissions: ['dashboard:view', 'order:view', 'after-sale:view', 'inventory:view'],
    ...overrides,
  }
}

function makeOverview(overrides: Partial<DashboardOverview> = {}): DashboardOverview {
  return {
    pending: {
      pendingShipmentCount: 14,
      pendingPickupCount: 23,
      overduePickupCount: 2,
      pendingAfterSaleCount: 3,
      stockWarningCount: 4,
    },
    today: {
      paidAmount: 1864200,
      orderCount: 86,
      avgOrderAmount: 21676,
      newMemberCount: 29,
    },
    storeOrders: [
      { locationId: '11', locationName: '静安寺烘焙坊', orderCount: 39, paidAmount: 872000 },
      { locationId: '12', locationName: '新天地手作店', orderCount: 29, paidAmount: 648200 },
      { locationId: '13', locationName: '徐家汇港汇店', orderCount: 18, paidAmount: 344000 },
    ],
    ...overrides,
  }
}

function deferred<T>() {
  let resolve!: (value: T) => void
  let reject!: (reason?: unknown) => void
  const promise = new Promise<T>((res, rej) => {
    resolve = res
    reject = rej
  })
  return { promise, resolve, reject }
}

describe('formatDashboardYuan & formatTodayAvgOrderAmount', () => {
  it('formats cents to yuan and handles zero, null, undefined, NaN and negative values', () => {
    expect(formatDashboardYuan(0)).toBe('¥0.00')
    expect(formatDashboardYuan(1864200)).toBe('¥18,642.00')
    expect(formatDashboardYuan(21677)).toBe('¥216.77')
    expect(formatDashboardYuan(5)).toBe('¥0.05')
    expect(formatDashboardYuan(-125)).toBe('-¥1.25')
    expect(formatDashboardYuan(null)).toBe('¥0.00')
    expect(formatDashboardYuan(undefined)).toBe('¥0.00')
    expect(formatDashboardYuan(Number.NaN)).toBe('¥0.00')
  })

  it('always shows ¥0.00 for average order amount when orderCount is 0', () => {
    expect(formatTodayAvgOrderAmount(null)).toBe('¥0.00')
    expect(formatTodayAvgOrderAmount({ paidAmount: 0, orderCount: 0, avgOrderAmount: 0, newMemberCount: 5 })).toBe('¥0.00')
    expect(formatTodayAvgOrderAmount({ paidAmount: 999, orderCount: 0, avgOrderAmount: 999, newMemberCount: 0 })).toBe('¥0.00')
    expect(formatTodayAvgOrderAmount({ paidAmount: 1864200, orderCount: 86, avgOrderAmount: 21676, newMemberCount: 29 })).toBe('¥216.76')
  })
})

describe('useMerchantDashboard', () => {
  let scope: ReturnType<typeof effectScope>

  beforeEach(() => {
    setActivePinia(createPinia())
    scope = effectScope()
    api.overview.mockReset().mockResolvedValue(makeOverview())
  })

  afterEach(() => {
    scope.stop()
  })

  function setup(ctx: MeContext = makeContext(), currentStoreId: string | null = null) {
    const store = useMerchantContextStore()
    store.context = ctx
    store.currentStoreId = currentStoreId
    return { store, dashboard: scope.run(useMerchantDashboard)! }
  }

  it('loads all-store overview for multi-store owner and switches stores cleanly', async () => {
    const store11Overview = makeOverview({
      pending: { pendingShipmentCount: 7, pendingPickupCount: 11, overduePickupCount: 1, pendingAfterSaleCount: 1, stockWarningCount: 2 },
      today: { paidAmount: 872000, orderCount: 39, avgOrderAmount: 22358, newMemberCount: 29 },
      storeOrders: [{ locationId: '11', locationName: '静安寺烘焙坊', orderCount: 39, paidAmount: 872000 }],
    })
    api.overview.mockResolvedValueOnce(makeOverview()).mockResolvedValueOnce(store11Overview).mockResolvedValueOnce(makeOverview())

    const { store, dashboard } = setup()
    await nextTick()
    await nextTick()

    expect(dashboard.canSwitchStore.value).toBe(true)
    expect(dashboard.selectedLocationId.value).toBe('')
    expect(dashboard.activeScopeLabel.value).toBe('全部门店（3 家）')
    expect(api.overview).toHaveBeenCalledTimes(1)
    expect(api.overview).toHaveBeenLastCalledWith(undefined)
    expect(dashboard.todayMetrics.value.paidAmountText).toBe('¥18,642.00')
    expect(dashboard.todayMetrics.value.avgOrderAmountText).toBe('¥216.76')

    dashboard.selectLocation('11')
    await nextTick()
    await nextTick()

    expect(dashboard.selectedLocationId.value).toBe('11')
    expect(store.currentStoreId).toBe('11')
    expect(dashboard.activeScopeLabel.value).toBe('静安寺烘焙坊')
    expect(api.overview).toHaveBeenLastCalledWith('11')
    expect(dashboard.overview.value?.pending.pendingShipmentCount).toBe(7)
    expect(dashboard.pendingCards.value[0].to).toEqual({
      name: 'merchant-orders',
      query: { fulfillmentType: 'EXPRESS', status: 'PAID', locationId: '11' },
    })

    // Switching back to all stores
    dashboard.selectLocation('')
    await nextTick()
    await nextTick()

    expect(dashboard.selectedLocationId.value).toBe('')
    expect(store.currentStoreId).toBeNull()
    expect(api.overview).toHaveBeenLastCalledWith(undefined)
    expect(dashboard.pendingCards.value[0].to).toEqual({
      name: 'merchant-orders',
      query: { fulfillmentType: 'EXPRESS', status: 'PAID' },
    })
  })

  it('locks scope for store manager and single-store owner and ignores cross-store switching', async () => {
    const managerCtx = makeContext({
      staff: { id: '2002', name: '林店长', phone: '13900139000', role: 'STORE_MANAGER' },
      allLocations: false,
      stores: [{ id: '11', code: 'S01', name: '静安寺烘焙坊', type: 'STORE', status: 'ACTIVE' }],
    })
    const { dashboard } = setup(managerCtx, '11')
    await nextTick()
    await nextTick()

    expect(dashboard.canSwitchStore.value).toBe(false)
    expect(dashboard.selectedLocationId.value).toBe('11')
    expect(dashboard.activeScopeLabel.value).toBe('静安寺烘焙坊')
    expect(api.overview).toHaveBeenCalledTimes(1)
    expect(api.overview).toHaveBeenLastCalledWith('11')

    dashboard.selectLocation('12')
    await nextTick()
    expect(dashboard.selectedLocationId.value).toBe('11')
    expect(api.overview).toHaveBeenCalledTimes(1)
  })

  it('disables store switcher for single-store owner and requests merchant-wide overview', async () => {
    const singleCtx = makeContext({
      merchant: {
        id: '1002',
        shopCode: 'SINGLE01',
        name: '单店烘焙',
        businessMode: 'SINGLE',
        inventoryMode: 'SHARED',
        status: 'ACTIVE',
        planExpireAt: null,
        planExpired: false,
      },
      allLocations: true,
      stores: [{ id: '21', code: 'S01', name: '总店', type: 'STORE', status: 'ACTIVE' }],
    })
    const { dashboard } = setup(singleCtx, null)
    await nextTick()
    await nextTick()

    expect(dashboard.canSwitchStore.value).toBe(false)
    expect(dashboard.selectedLocationId.value).toBe('')
    expect(dashboard.activeScopeLabel.value).toBe('总店')
    expect(api.overview).toHaveBeenCalledWith(undefined)
  })

  it('discards stale responses and stale errors when store switches or refresh races', async () => {
    const slowAll = deferred<DashboardOverview>()
    const fastStore11 = deferred<DashboardOverview>()
    const store11Data = makeOverview({
      today: { paidAmount: 50000, orderCount: 5, avgOrderAmount: 10000, newMemberCount: 3 },
    })

    api.overview.mockReturnValueOnce(slowAll.promise).mockReturnValueOnce(fastStore11.promise)

    const { dashboard } = setup()
    expect(dashboard.loading.value).toBe(true)

    dashboard.selectLocation('11')
    await nextTick()

    // Fast store 11 resolves first
    fastStore11.resolve(store11Data)
    await fastStore11.promise
    await nextTick()

    expect(dashboard.overview.value).toEqual(store11Data)
    expect(dashboard.loading.value).toBe(false)

    // Slow all-store response resolves late -> MUST be discarded
    slowAll.resolve(makeOverview({ today: { paidAmount: 9999999, orderCount: 999, avgOrderAmount: 10000, newMemberCount: 99 } }))
    await slowAll.promise
    await nextTick()

    expect(dashboard.overview.value).toEqual(store11Data)

    // Race on refresh(): first refresh fails late after second refresh succeeds
    const slowFail = deferred<DashboardOverview>()
    const fastSuccess = deferred<DashboardOverview>()
    const freshData = makeOverview({ today: { paidAmount: 12300, orderCount: 1, avgOrderAmount: 12300, newMemberCount: 1 } })
    api.overview.mockReturnValueOnce(slowFail.promise).mockReturnValueOnce(fastSuccess.promise)

    const p1 = dashboard.refresh()
    const p2 = dashboard.refresh()
    fastSuccess.resolve(freshData)
    await p2
    expect(dashboard.overview.value).toEqual(freshData)
    expect(dashboard.error.value).toBe('')

    slowFail.reject(new ApiError(500001, '旧请求超时', 500, null, null))
    await p1
    expect(dashboard.error.value).toBe('')
    expect(dashboard.overview.value).toEqual(freshData)
  })

  it('handles failure and recovers on retry refresh', async () => {
    api.overview
      .mockRejectedValueOnce(new ApiError(100500, '服务繁忙，请稍后再试', 500, null, null))
      .mockResolvedValueOnce(makeOverview({ today: { paidAmount: 0, orderCount: 0, avgOrderAmount: 0, newMemberCount: 0 } }))

    const { dashboard } = setup()
    await nextTick()
    await nextTick()

    expect(dashboard.error.value).toBe('服务繁忙，请稍后再试')
    expect(dashboard.overview.value).toBeNull()
    expect(dashboard.loading.value).toBe(false)

    await dashboard.refresh()
    expect(dashboard.error.value).toBe('')
    expect(dashboard.overview.value?.today.orderCount).toBe(0)
    expect(dashboard.todayMetrics.value.avgOrderAmountText).toBe('¥0.00')
  })

  it('skips requests without dashboard:view and reflects per-card permissions', async () => {
    const noDashCtx = makeContext({ permissions: ['order:view'] })
    const { store, dashboard } = setup(noDashCtx)
    await nextTick()

    expect(dashboard.canViewDashboard.value).toBe(false)
    expect(api.overview).not.toHaveBeenCalled()
    expect(dashboard.overview.value).toBeNull()

    // Grant dashboard:view + order:view only (no after-sale:view / inventory:view)
    store.context = makeContext({ permissions: ['dashboard:view', 'order:view'] })
    await nextTick()
    await nextTick()

    expect(api.overview).toHaveBeenCalledTimes(1)
    const cards = dashboard.pendingCards.value
    expect(cards.map((c) => [c.key, c.allowed])).toEqual([
      ['shipment', true],
      ['pickup', true],
      ['afterSale', false],
      ['stockWarning', false],
    ])
  })

  it('discards in-flight response after scope disposal', async () => {
    const pending = deferred<DashboardOverview>()
    api.overview.mockReturnValueOnce(pending.promise)
    const { dashboard } = setup()
    scope.stop()
    pending.resolve(makeOverview())
    await pending.promise
    await nextTick()
    expect(dashboard.overview.value).toBeNull()
  })
})
