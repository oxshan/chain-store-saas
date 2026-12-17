import { createPinia, setActivePinia } from 'pinia'
import { effectScope, nextTick } from 'vue'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { useMerchantContextStore } from '@/stores/useMerchantContextStore'
import { useAfterSales } from './useAfterSales'
import { ApiError } from '@/api/http'

const api = vi.hoisted(() => ({ list: vi.fn(), detail: vi.fn(), reject: vi.fn() }))
vi.mock('@/api/afterSale', () => ({ afterSaleApi: api }))
vi.mock('@/api', () => import('@/api/http'))
vi.mock('@/api/merchantAuth', () => ({ merchantAuthApi: {} }))

let scope: ReturnType<typeof effectScope>
const empty = { list: [], total: 0 }
const first = { list: [{ id: '101' }, { id: '102' }], total: 2 }

beforeEach(() => {
  setActivePinia(createPinia())
  scope = effectScope()
  api.reject.mockReset()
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

async function review(status = 'PENDING_REVIEW', allowedActions = ['REJECT'], type = 'RETURN_REFUND') {
  api.list.mockResolvedValue(first)
  api.detail.mockImplementation(async (id: string) => ({ summary: { id, type, status }, allowedActions }))
  const sales = setup()
  await nextTick()
  await nextTick()
  expect(sales.action.value).toBeNull()
  useMerchantContextStore().context!.permissions.push('after-sale:manage')
  return sales
}

it.each([
  ['PENDING_REVIEW', 'REJECT_RECEIPT', 'RETURN_REFUND'],
  ['PENDING_RECEIVE', 'REJECT', 'RETURN_REFUND'],
  ['PENDING_REVIEW', 'REJECT', 'REFUND_ONLY'],
  ['REJECTED', 'REJECT', 'RETURN_REFUND'],
])('blocks inconsistent %s / %s / %s', async (status, action, type) => {
  const sales = await review(status, [action], type)
  expect(sales.action.value).toBeNull()
  sales.reason.value = '原因'
  sales.confirming.value = true
  await sales.submit()
  expect(api.reject).not.toHaveBeenCalled()
})

it('requires confirmation, trims before validation and scopes retries to the same intent', async () => {
  const sales = await review()
  api.reject.mockRejectedValue(new Error())
  for (const reason of ['  ', '字'.repeat(256)]) {
    sales.reason.value = reason
    sales.confirming.value = true
    await sales.submit()
  }
  const valid = '字'.repeat(255)
  sales.reason.value = ` ${valid} `
  await sales.submit()
  expect(api.reject).not.toHaveBeenCalled()
  for (const reason of [valid, ` ${valid}`, '新原因']) {
    sales.reason.value = reason
    sales.confirming.value = true
    await sales.submit()
    expect(sales.rejectError.value).toBe('提交失败，请重试')
    expect(sales.confirming.value).toBe(false)
  }
  await sales.select('102')
  expect(sales.reason.value).toBe('')
  sales.reason.value = '新原因'
  sales.confirming.value = true
  await sales.submit()
  const keys = api.reject.mock.calls.map(call => call[3])
  expect(api.reject.mock.calls[0]).toEqual(['101', 'REJECT', { reason: valid }, expect.any(String)])
  expect(keys[0]).toBe(keys[1])
  expect(new Set(keys).size).toBe(3)
})

it.each(['store', 'merchant', 'detail', 'permission', 'dispose'])('discards late writes after %s changes', async change => {
  const sales = await review()
  const store = useMerchantContextStore()
  const request = deferred<void>()
  api.reject.mockReturnValue(request.promise)
  sales.reason.value = '原因'
  sales.confirming.value = true
  const submission = sales.submit()
  await sales.submit()
  expect(api.reject).toHaveBeenCalledTimes(1)
  if (change === 'store') store.currentStoreId = '12'
  if (change === 'merchant') store.context!.merchant.id = '3'
  if (change === 'detail') await sales.select('102')
  if (change === 'permission') store.context!.permissions = ['after-sale:view']
  if (change === 'dispose') scope.stop()
  await nextTick()
  expect(sales.reason.value).toBe('')
  expect(sales.submitting.value).toBe(false)
  expect(sales.confirming.value).toBe(false)
  api.list.mockClear()
  request.resolve()
  await submission
  expect(api.list).not.toHaveBeenCalled()
  expect(sales.notice.value).toBe('')
})

it('refreshes the applied query, badge and selected detail after refusing receipt', async () => {
  const sales = await review('PENDING_RECEIVE', ['REJECT_RECEIPT'])
  sales.filters.orderNo = 'JD'
  await sales.search()
  await sales.select('102')
  sales.filters.orderNo = 'draft'
  sales.reason.value = ' 包裹破损 '
  sales.confirming.value = true
  api.list.mockResolvedValueOnce(empty)
  api.detail.mockResolvedValueOnce({ summary: { id: '102', status: 'REJECTED' } })
  await sales.submit()
  expect(api.reject).toHaveBeenCalledWith('102', 'REJECT_RECEIPT', { reason: '包裹破损' }, expect.any(String))
  expect(api.list.mock.lastCall?.[0]).toMatchObject({ orderNo: 'JD', storeId: '11' })
  expect(sales.pending.value).toBe(0)
  expect(sales.detail.value?.summary.status).toBe('REJECTED')
  expect(sales.action.value).toBeNull()
  expect(sales.notice.value).toBe('已拒收退货')
  await sales.select('101')
  expect(sales.notice.value).toBe('')
})

it('drops the removed selection and returns from an empty page to the first', async () => {
  const sales = await review()
  sales.status.value = 'PENDING_REVIEW'
  await sales.load(2)
  await nextTick()
  sales.reason.value = '原因'
  sales.confirming.value = true
  api.list.mockResolvedValueOnce(empty).mockResolvedValueOnce({ list: [{ id: '102' }], total: 1 })
  await sales.submit()
  expect(sales.selected.value).toBe('102')
  expect(sales.pending.value).toBe(1)
  expect(sales.pageNo.value).toBe(1)
})

it('clears stale controls on server permission loss and keeps refresh errors separate', async () => {
  const sales = await review()
  sales.reason.value = '原因'
  sales.confirming.value = true
  api.reject.mockRejectedValueOnce(new ApiError(1, '权限失效', 403, null, null))
  api.list.mockRejectedValueOnce(new Error())
  await sales.submit()
  expect(sales.action.value).toBeNull()
  expect(sales.notice.value).toBe('权限失效')
  expect(sales.countFailed.value).toBe(true)
  expect(sales.reason.value).toBe('')
})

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
