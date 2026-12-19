import { createPinia, setActivePinia } from 'pinia'
import { effectScope, nextTick } from 'vue'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { useMerchantContextStore } from '@/stores/useMerchantContextStore'
import {
  parseAfterSaleLocationQuery,
  parseAfterSaleStatusQuery,
  useAfterSales,
  validateReturnAddress,
} from './useAfterSales'
import { ApiError } from '@/api/http'

const api = vi.hoisted(() => ({
  list: vi.fn(),
  detail: vi.fn(),
  approve: vi.fn(),
  confirmReceipt: vi.fn(),
  reject: vi.fn(),
}))
vi.mock('@/api/afterSale', () => ({ afterSaleApi: api }))
vi.mock('@/api', () => import('@/api/http'))
vi.mock('@/api/merchantAuth', () => ({ merchantAuthApi: {} }))

let scope: ReturnType<typeof effectScope>
const empty = { list: [], total: 0 }
const first = { list: [{ id: '101' }, { id: '102' }], total: 2 }

beforeEach(() => {
  setActivePinia(createPinia())
  scope = effectScope()
  api.approve.mockReset()
  api.confirmReceipt.mockReset()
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

it('validates returnAddress for blank, exact 255 chars and 256-char overflow', () => {
  expect(validateReturnAddress('')).toEqual({ valid: false, error: '请填写退货地址' })
  expect(validateReturnAddress('   \t\n  ')).toEqual({ valid: false, error: '请填写退货地址' })
  const max = '地'.repeat(255)
  expect(validateReturnAddress(`  ${max}  `)).toEqual({ valid: true, value: max })
  expect(validateReturnAddress('地'.repeat(256))).toEqual({ valid: false, error: '退货地址不能超过 255 个字符' })
})

it.each([
  ['PENDING_REVIEW', ['REJECT'], 'RETURN_REFUND'],
  ['PENDING_REVIEW', [], 'RETURN_REFUND'],
  ['PENDING_RETURN', ['APPROVE'], 'RETURN_REFUND'],
  ['PENDING_RECEIVE', ['APPROVE'], 'RETURN_REFUND'],
  ['PENDING_REVIEW', ['APPROVE'], 'REFUND_ONLY'],
])('hides and blocks approve when %s / %j / %s is not eligible', async (status, allowedActions, type) => {
  const sales = await review(status, allowedActions, type)
  expect(sales.canApprove.value).toBe(false)
  sales.openApproveDialog()
  expect(sales.approveDialogOpen.value).toBe(false)
  sales.returnAddress.value = '上海市静安区愚园路188号'
  await sales.submitApprove()
  expect(api.approve).not.toHaveBeenCalled()
})

it('shows approve only when after-sale:manage and APPROVE allowedAction both match', async () => {
  api.list.mockResolvedValue(first)
  api.detail.mockImplementation(async (id: string) => ({
    summary: { id, type: 'RETURN_REFUND', status: 'PENDING_REVIEW' },
    allowedActions: ['APPROVE', 'REJECT'],
  }))
  const sales = setup()
  await nextTick()
  await nextTick()
  expect(sales.canApprove.value).toBe(false)
  useMerchantContextStore().context!.permissions.push('after-sale:manage')
  expect(sales.canApprove.value).toBe(true)
})

it('trims returnAddress, blocks invalid input, reuses retry key on failure and rotates on edit or reopen', async () => {
  const sales = await review('PENDING_REVIEW', ['APPROVE', 'REJECT'])
  expect(sales.canApprove.value).toBe(true)
  sales.openApproveDialog()
  expect(sales.approveDialogOpen.value).toBe(true)
  expect(sales.approveValidationError.value).toBe('')

  await sales.submitApprove()
  expect(sales.approveValidationError.value).toBe('请填写退货地址')
  expect(api.approve).not.toHaveBeenCalled()

  sales.returnAddress.value = '   '
  expect(sales.approveValidationError.value).toBe('请填写退货地址')
  await sales.submitApprove()
  expect(api.approve).not.toHaveBeenCalled()

  sales.returnAddress.value = '址'.repeat(256)
  expect(sales.approveValidationError.value).toBe('退货地址不能超过 255 个字符')
  await sales.submitApprove()
  expect(api.approve).not.toHaveBeenCalled()

  const maxAddress = '址'.repeat(255)
  api.approve.mockRejectedValue(new Error('network'))
  sales.returnAddress.value = `  ${maxAddress}  `
  expect(sales.validReturnAddress.value).toBe(true)
  await sales.submitApprove()
  expect(sales.approveError.value).toBe('提交失败，请重试')
  expect(sales.approveDialogOpen.value).toBe(true)
  expect(sales.returnAddress.value).toBe(`  ${maxAddress}  `)

  // Retry with same trimmed value reuses idempotencyKey
  sales.returnAddress.value = maxAddress
  await sales.submitApprove()

  // Modifying returnAddress clears error & rotates idempotencyKey
  sales.returnAddress.value = '上海市静安区愚园路188号 静安寺烘焙坊'
  expect(sales.approveError.value).toBe('')
  await sales.submitApprove()

  // Closing and reopening dialog rotates idempotencyKey even for the exact same address
  sales.closeApproveDialog()
  expect(sales.approveDialogOpen.value).toBe(false)
  expect(sales.returnAddress.value).toBe('')
  sales.openApproveDialog()
  sales.returnAddress.value = '上海市静安区愚园路188号 静安寺烘焙坊'
  await sales.submitApprove()

  const keys = api.approve.mock.calls.map(call => call[2])
  expect(api.approve.mock.calls[0]).toEqual(['101', { returnAddress: maxAddress }, expect.any(String)])
  expect(keys[0]).toBe(keys[1])
  expect(keys[2]).not.toBe(keys[1])
  expect(keys[3]).not.toBe(keys[2])
  expect(new Set(keys).size).toBe(3)
})

it('prevents duplicate approve submits while in-flight and discards late writes on context change', async () => {
  const sales = await review('PENDING_REVIEW', ['APPROVE', 'REJECT'])
  const request = deferred<void>()
  api.approve.mockReturnValue(request.promise)
  sales.openApproveDialog()
  sales.returnAddress.value = '上海市静安区愚园路188号'

  const firstSubmit = sales.submitApprove()
  expect(sales.approveSubmitting.value).toBe(true)
  // Duplicate click & close attempt while submitting are ignored
  await sales.submitApprove()
  sales.closeApproveDialog()
  expect(sales.approveDialogOpen.value).toBe(true)
  expect(api.approve).toHaveBeenCalledTimes(1)

  // Switching detail while in-flight discards the late response
  await sales.select('102')
  expect(sales.approveDialogOpen.value).toBe(false)
  expect(sales.approveSubmitting.value).toBe(false)
  expect(sales.returnAddress.value).toBe('')
  api.list.mockClear()
  request.resolve()
  await firstSubmit
  expect(api.list).not.toHaveBeenCalled()
  expect(sales.notice.value).toBe('')
})

it('refreshes list, pending badge and detail after approving return, hiding APPROVE and REJECT actions', async () => {
  const sales = await review('PENDING_REVIEW', ['APPROVE', 'REJECT'])
  sales.filters.orderNo = 'JZ01'
  await sales.search()
  sales.filters.orderNo = 'unsaved-draft'

  sales.openApproveDialog()
  sales.returnAddress.value = ' 上海市静安区愚园路188号 静安寺烘焙坊 '
  api.approve.mockResolvedValueOnce(undefined)
  api.list.mockResolvedValueOnce(empty).mockResolvedValueOnce(first)
  api.detail.mockResolvedValueOnce({
    summary: { id: '101', type: 'RETURN_REFUND', status: 'PENDING_RETURN' },
    allowedActions: ['RETURN_SHIPMENT'],
  })

  await sales.submitApprove()

  expect(api.approve).toHaveBeenCalledWith(
    '101',
    { returnAddress: '上海市静安区愚园路188号 静安寺烘焙坊' },
    expect.any(String),
  )
  expect(sales.approveDialogOpen.value).toBe(false)
  expect(sales.returnAddress.value).toBe('')
  expect(api.list.mock.lastCall?.[0]).toMatchObject({ orderNo: 'JZ01', storeId: '11' })
  expect(sales.pending.value).toBe(0)
  expect(sales.detail.value?.summary.status).toBe('PENDING_RETURN')
  expect(sales.canApprove.value).toBe(false)
  expect(sales.action.value).toBeNull()
  expect(sales.notice.value).toBe('已同意退货，等待顾客寄回商品')
  expect(sales.noticeFailed.value).toBe(false)
})

it.each([
  ['status conflict', new ApiError(163003, '订单状态已变更，请刷新后重试', 200, null, null), '订单状态已变更，请刷新后重试'],
  ['permission denied', new ApiError(100403, '权限不足', 403, null, null), '权限不足'],
  [
    'validation errors',
    new ApiError(100001, '参数错误', 200, { errors: [{ field: 'returnAddress', message: '退货地址不能超过255个字符' }] }, null),
    '退货地址不能超过255个字符',
  ],
])('shows backend %s error and preserves returnAddress input in dialog', async (_label, error, expectedMessage) => {
  const sales = await review('PENDING_REVIEW', ['APPROVE', 'REJECT'])
  sales.openApproveDialog()
  sales.returnAddress.value = '上海市静安区愚园路188号 门店前台'
  api.approve.mockRejectedValueOnce(error)

  await sales.submitApprove()

  expect(sales.approveSubmitting.value).toBe(false)
  expect(sales.approveDialogOpen.value).toBe(true)
  expect(sales.approveError.value).toBe(expectedMessage)
  expect(sales.returnAddress.value).toBe('上海市静安区愚园路188号 门店前台')
})

it('parses status/location query and loads initial status from route query without resetting it', async () => {
  expect(parseAfterSaleStatusQuery('PENDING_REVIEW')).toBe('PENDING_REVIEW')
  expect(parseAfterSaleStatusQuery(['REFUNDED', 'REJECTED'])).toBe('REFUNDED')
  expect(parseAfterSaleStatusQuery('UNKNOWN')).toBe('')
  expect(parseAfterSaleLocationQuery(' 12 ')).toBe('12')

  api.list.mockResolvedValueOnce(first)
  const sales = scope.run(() => useAfterSales({ initialStatus: 'PENDING_REVIEW', initialLocationId: '12' }))!
  await nextTick()
  await nextTick()

  expect(sales.status.value).toBe('PENDING_REVIEW')
  expect(useMerchantContextStore().currentStoreId).toBe('12')
  expect(api.list).toHaveBeenCalledTimes(1)
  expect(api.list).toHaveBeenCalledWith({
    storeId: '12',
    status: 'PENDING_REVIEW',
    pageNo: 1,
    pageSize: 20,
  })
  expect(sales.pending.value).toBe(2)

  // Manual reset clears status back to all
  api.list.mockResolvedValueOnce(empty).mockResolvedValueOnce(empty)
  await sales.reset()
  expect(sales.status.value).toBe('')
})

it.each([
  ['PENDING_RECEIVE', ['REJECT_RECEIPT'], 'RETURN_REFUND'],
  ['PENDING_RECEIVE', [], 'RETURN_REFUND'],
  ['PENDING_REVIEW', ['CONFIRM_RECEIPT'], 'RETURN_REFUND'],
  ['PENDING_RETURN', ['CONFIRM_RECEIPT'], 'RETURN_REFUND'],
  ['REFUNDING', ['CONFIRM_RECEIPT'], 'RETURN_REFUND'],
  ['REFUNDED', ['CONFIRM_RECEIPT'], 'RETURN_REFUND'],
  ['PENDING_RECEIVE', ['CONFIRM_RECEIPT'], 'REFUND_ONLY'],
])('hides and blocks confirmReceipt when %s / %j / %s is not eligible', async (status, allowedActions, type) => {
  const sales = await review(status, allowedActions, type)
  expect(sales.canConfirmReceipt.value).toBe(false)
  sales.openConfirmReceiptDialog()
  expect(sales.confirmReceiptDialogOpen.value).toBe(false)
  await sales.submitConfirmReceipt()
  expect(api.confirmReceipt).not.toHaveBeenCalled()
})

it('shows confirmReceipt only when after-sale:manage and CONFIRM_RECEIPT allowedAction both match', async () => {
  api.list.mockResolvedValue(first)
  api.detail.mockImplementation(async (id: string) => ({
    summary: { id, type: 'RETURN_REFUND', status: 'PENDING_RECEIVE' },
    allowedActions: ['CONFIRM_RECEIPT', 'REJECT_RECEIPT'],
  }))
  const sales = setup()
  await nextTick()
  await nextTick()
  expect(sales.canConfirmReceipt.value).toBe(false)
  useMerchantContextStore().context!.permissions.push('after-sale:manage')
  expect(sales.canConfirmReceipt.value).toBe(true)
})

it('refreshes list, badge and detail after confirming receipt, hiding CONFIRM_RECEIPT and REJECT_RECEIPT actions', async () => {
  const sales = await review('PENDING_RECEIVE', ['CONFIRM_RECEIPT', 'REJECT_RECEIPT'])
  sales.filters.orderNo = 'JZ02'
  await sales.search()
  sales.filters.orderNo = 'unsaved-draft'

  sales.openConfirmReceiptDialog()
  expect(sales.confirmReceiptDialogOpen.value).toBe(true)
  api.confirmReceipt.mockResolvedValueOnce(undefined)
  api.list.mockResolvedValueOnce(empty).mockResolvedValueOnce(first)
  api.detail.mockResolvedValueOnce({
    summary: { id: '101', type: 'RETURN_REFUND', status: 'REFUNDING' },
    allowedActions: ['REFUND_PROCESSING'],
  })

  await sales.submitConfirmReceipt()

  expect(api.confirmReceipt).toHaveBeenCalledWith('101', expect.any(String))
  expect(sales.confirmReceiptDialogOpen.value).toBe(false)
  expect(sales.confirmReceiptSubmitting.value).toBe(false)
  expect(api.list.mock.lastCall?.[0]).toMatchObject({ orderNo: 'JZ02', storeId: '11' })
  expect(sales.pending.value).toBe(0)
  expect(sales.detail.value?.summary.status).toBe('REFUNDING')
  expect(sales.canConfirmReceipt.value).toBe(false)
  expect(sales.action.value).toBeNull()
  expect(sales.notice.value).toBe('已确认收货并触发退款')
  expect(sales.noticeFailed.value).toBe(false)
})

it('reuses idempotency key on confirmReceipt retry and rotates on reopen or switching detail', async () => {
  const sales = await review('PENDING_RECEIVE', ['CONFIRM_RECEIPT', 'REJECT_RECEIPT'])
  api.confirmReceipt
    .mockRejectedValueOnce(new Error('network'))
    .mockRejectedValueOnce(new ApiError(100500, '服务暂时不可用', 500, null, null))
    .mockRejectedValueOnce(new Error('network'))
    .mockRejectedValueOnce(new Error('network'))

  sales.openConfirmReceiptDialog()
  await sales.submitConfirmReceipt()
  expect(sales.confirmReceiptDialogOpen.value).toBe(true)
  expect(sales.confirmReceiptSubmitting.value).toBe(false)
  expect(sales.confirmReceiptError.value).toBe('提交失败，请重试')

  // Retry within same dialog session reuses idempotencyKey
  await sales.submitConfirmReceipt()
  expect(sales.confirmReceiptDialogOpen.value).toBe(true)
  expect(sales.confirmReceiptError.value).toBe('服务暂时不可用')

  // Close & reopen clears error and rotates idempotencyKey
  sales.closeConfirmReceiptDialog()
  expect(sales.confirmReceiptDialogOpen.value).toBe(false)
  expect(sales.confirmReceiptError.value).toBe('')
  sales.openConfirmReceiptDialog()
  await sales.submitConfirmReceipt()

  // Switching detail closes dialog and rotates idempotencyKey
  await sales.select('102')
  expect(sales.confirmReceiptDialogOpen.value).toBe(false)
  sales.openConfirmReceiptDialog()
  await sales.submitConfirmReceipt()

  const keys = api.confirmReceipt.mock.calls.map(call => call[1])
  expect(keys[0]).toBe(keys[1])
  expect(keys[2]).not.toBe(keys[1])
  expect(keys[3]).not.toBe(keys[2])
  expect(new Set(keys).size).toBe(3)
  expect(api.confirmReceipt.mock.calls[3][0]).toBe('102')
})

it.each(['store', 'merchant', 'detail', 'permission', 'dispose'])(
  'prevents duplicate confirmReceipt submits and discards late response after %s changes',
  async (change) => {
    const sales = await review('PENDING_RECEIVE', ['CONFIRM_RECEIPT', 'REJECT_RECEIPT'])
    const store = useMerchantContextStore()
    const request = deferred<void>()
    api.confirmReceipt.mockReturnValue(request.promise)

    sales.openConfirmReceiptDialog()
    const firstSubmit = sales.submitConfirmReceipt()
    expect(sales.confirmReceiptSubmitting.value).toBe(true)

    // Duplicate click & close attempt while submitting are ignored
    await sales.submitConfirmReceipt()
    sales.closeConfirmReceiptDialog()
    expect(sales.confirmReceiptDialogOpen.value).toBe(true)
    expect(api.confirmReceipt).toHaveBeenCalledTimes(1)

    if (change === 'store') store.currentStoreId = '12'
    if (change === 'merchant') store.context!.merchant.id = '3'
    if (change === 'detail') await sales.select('102')
    if (change === 'permission') store.context!.permissions = ['after-sale:view']
    if (change === 'dispose') scope.stop()
    await nextTick()

    expect(sales.confirmReceiptDialogOpen.value).toBe(false)
    expect(sales.confirmReceiptSubmitting.value).toBe(false)
    api.list.mockClear()
    request.resolve()
    await firstSubmit
    expect(api.list).not.toHaveBeenCalled()
    expect(sales.notice.value).toBe('')
  },
)

it.each([
  ['401 unauthorized', new ApiError(100401, '登录已失效', 401, null, null), true],
  ['403 forbidden', new ApiError(100403, '权限失效', 403, null, null), true],
  ['404 not found', new ApiError(100404, '售后单不存在', 404, null, null), false],
  ['163001 order not found', new ApiError(163001, '订单不存在', 200, null, null), false],
  ['163003 status conflict', new ApiError(163003, '订单状态已变更，请刷新后重试', 200, null, null), false],
])('refreshes list and syncs denied state on confirmReceipt %s', async (_label, error, expectDenied) => {
  const sales = await review('PENDING_RECEIVE', ['CONFIRM_RECEIPT', 'REJECT_RECEIPT'])
  sales.openConfirmReceiptDialog()
  api.confirmReceipt.mockRejectedValueOnce(error)
  api.list.mockResolvedValueOnce(empty).mockResolvedValueOnce(first)
  api.detail.mockResolvedValueOnce({
    summary: { id: '101', type: 'RETURN_REFUND', status: expectDenied ? 'PENDING_RECEIVE' : 'REFUNDED' },
    allowedActions: expectDenied ? ['CONFIRM_RECEIPT', 'REJECT_RECEIPT'] : [],
  })

  await sales.submitConfirmReceipt()

  expect(sales.confirmReceiptDialogOpen.value).toBe(false)
  expect(sales.confirmReceiptSubmitting.value).toBe(false)
  expect(sales.notice.value).toBe(error.message)
  expect(sales.noticeFailed.value).toBe(true)
  expect(sales.canConfirmReceipt.value).toBe(false)
  expect(sales.action.value).toBeNull()
})
