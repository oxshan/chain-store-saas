import { createPinia, setActivePinia } from 'pinia'
import { effectScope, nextTick } from 'vue'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { useMerchantContextStore } from '@/stores/useMerchantContextStore'
import { useAfterSales } from './useAfterSales'

const api = vi.hoisted(() => ({ list: vi.fn(), detail: vi.fn() }))
vi.mock('@/api/afterSale', () => ({ afterSaleApi: api }))
vi.mock('@/api', () => ({ ApiError: class extends Error {} }))
vi.mock('@/api/merchantAuth', () => ({ merchantAuthApi: {} }))

let scope: ReturnType<typeof effectScope>
const empty = { list: [], total: 0 }
const first = { list: [{ id: '101' }, { id: '102' }], total: 2 }

beforeEach(() => {
  setActivePinia(createPinia())
  scope = effectScope()
  api.list.mockReset().mockResolvedValue(empty)
  api.detail.mockReset().mockImplementation(async (id: string) => ({ summary: { id } }))
  const store = useMerchantContextStore()
  store.context = {
    merchant: { id: '1', name: '商户', businessMode: 'CHAIN', inventoryMode: 'SHARED', shopCode: 'demo',
      status: 'ACTIVE', planExpired: false, planExpireAt: null },
    staff: { id: '2', name: '店长', phone: '', role: 'STORE_MANAGER' },
    allLocations: false, passwordSet: true, permissions: ['after-sale:view'],
    stores: ['11', '12'].map(id => ({ id, code: id, name: id, status: 'ACTIVE', type: 'STORE' })),
  }
  store.currentStoreId = '11'
})
afterEach(() => scope.stop())

function setup() {
  return scope.run(useAfterSales)!
}

function deferred<T>() {
  let resolve!: (value: T) => void
  const promise = new Promise<T>(accept => { resolve = accept })
  return { promise, resolve }
}

it('uses identical store and exact number filters for the badge and paged results', async () => {
  const sales = setup()
  sales.filters.orderNo = '  JD01 '
  sales.filters.afterSaleNo = ' RF01 '
  sales.status.value = 'REFUNDED'
  await sales.search()
  sales.filters.orderNo = 'not submitted'
  api.list.mockResolvedValueOnce({ ...empty, total: 5 }).mockResolvedValueOnce(first)
  await sales.load(2)
  const filters = { storeId: '11', orderNo: 'JD01', afterSaleNo: 'RF01' }
  expect(api.list.mock.calls.slice(-2)).toEqual([
    [{ ...filters, status: 'PENDING_REVIEW', pageNo: 1, pageSize: 1 }],
    [{ ...filters, status: 'REFUNDED', pageNo: 2, pageSize: 20 }],
  ])
  expect(sales.pending.value).toBe(5)
  api.list.mockClear().mockResolvedValueOnce(first)
  sales.status.value = 'PENDING_REVIEW'
  await sales.search()
  expect(api.list).toHaveBeenCalledTimes(1)
  expect(sales.pending.value).toBe(2)
  expect(sales.pageNo.value).toBe(1)
})

it('ignores previous store results, counts and late detail responses', async () => {
  const oldCount = deferred<typeof empty>()
  const oldList = deferred<typeof first>()
  const oldDetail = deferred<unknown>()
  api.list.mockReturnValueOnce(oldCount.promise).mockReturnValueOnce(oldList.promise)
  api.detail.mockReturnValueOnce(oldDetail.promise)
  const sales = setup()
  api.list.mockResolvedValueOnce(empty).mockResolvedValueOnce(first)
  const store = useMerchantContextStore()
  store.currentStoreId = '12'
  await nextTick()
  await sales.select('102')
  oldCount.resolve({ ...empty, total: 99 })
  oldList.resolve({ list: [{ id: '999' }], total: 1 })
  oldDetail.resolve({ summary: { id: '101' } })
  await nextTick()
  expect(sales.pending.value).toBe(0)
  expect(sales.rows.value).toEqual(first.list)
  expect(sales.detail.value?.summary.id).toBe('102')
  store.currentStoreId = '11'
  await nextTick()
  expect(sales.detail.value).toBeNull()
  expect(sales.selected.value).toBe('')
})

it('blocks unauthorized scopes and clears data on permission loss', async () => {
  const store = useMerchantContextStore()
  store.currentStoreId = null
  const sales = setup()
  store.currentStoreId = '99'
  await nextTick()
  expect(api.list).not.toHaveBeenCalled()
  store.currentStoreId = null
  store.context!.allLocations = true
  api.list.mockResolvedValueOnce(empty).mockResolvedValueOnce(first)
  await nextTick()
  expect(api.list.mock.lastCall?.[0].storeId).toBeUndefined()
  expect(sales.rows.value).toEqual(first.list)
  store.context!.permissions = []
  await nextTick()
  expect(sales.rows.value).toEqual([])
  expect(sales.detail.value).toBeNull()
  expect(api.list).toHaveBeenCalledTimes(2)
})

it('keeps failed counts distinct from zero and supports detail and list retries', async () => {
  api.list.mockRejectedValueOnce(new Error()).mockResolvedValueOnce(first)
  api.detail.mockRejectedValueOnce(new Error())
  const sales = setup()
  await nextTick()
  await nextTick()
  expect(sales.countFailed.value).toBe(true)
  expect(sales.pending.value).toBeNull()
  expect(sales.detailError.value).toBe('加载失败，请重试')
  await sales.select('101')
  expect(sales.detail.value?.summary.id).toBe('101')
  api.list.mockResolvedValueOnce(empty).mockRejectedValueOnce(new Error())
  await sales.search()
  expect(sales.error.value).toBe('加载失败，请重试')
  expect(sales.detail.value).toBeNull()
  await sales.reset()
  expect(sales.error.value).toBe('')
  expect(sales.rows.value).toEqual([])
})
