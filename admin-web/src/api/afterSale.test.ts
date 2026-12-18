import { expect, it, vi } from 'vitest'
import { afterSaleApi } from './afterSale'

const { get, post } = vi.hoisted(() => ({ get: vi.fn(), post: vi.fn() }))
vi.mock('./index', () => ({ merchantHttp: { get, post } }))

it('posts approve with encoded id, returnAddress body and supplied idempotency key', async () => {
  await afterSaleApi.approve('9007199254740993/1', { returnAddress: '上海市静安区愚园路188号' }, 'approve-key')
  expect(post).toHaveBeenLastCalledWith(
    '/after-sales/9007199254740993%2F1/approve',
    { returnAddress: '上海市静安区愚园路188号' },
    { silent: true, idempotent: true, idempotencyKey: 'approve-key' },
  )
})

it('posts confirmReceipt with encoded id, empty body and supplied idempotency key', async () => {
  await afterSaleApi.confirmReceipt('9007199254740993/1', 'confirm-receipt-key')
  expect(post).toHaveBeenLastCalledWith(
    '/after-sales/9007199254740993%2F1/confirm-receipt',
    undefined,
    { silent: true, idempotent: true, idempotencyKey: 'confirm-receipt-key' },
  )
})

it.each([['REJECT', 'reject'], ['REJECT_RECEIPT', 'reject-receipt']] as const)(
  'posts %s with the supplied retry key', async (action, path) => {
    await afterSaleApi.reject('9007199254740993/1', action, { reason: '商品不符' }, 'retry-key')
    expect(post).toHaveBeenLastCalledWith(`/after-sales/9007199254740993%2F1/${path}`, { reason: '商品不符' },
      { silent: true, idempotent: true, idempotencyKey: 'retry-key' })
  },
)

it('queries merchant after-sales and reads return tracking from detail without another request', async () => {
  const params = { pageNo: 2, pageSize: 20, storeId: '9912345678901234567', orderNo: 'S01', afterSaleNo: 'R01' }
  await afterSaleApi.list(params)
  expect(get).toHaveBeenCalledWith('/after-sales', { params, silent: true })
  get.mockResolvedValueOnce({ returnShipment: { traces: [] } })
  expect((await afterSaleApi.detail('9007199254740993/1')).returnShipment?.traces).toEqual([])
  expect(get).toHaveBeenLastCalledWith('/after-sales/9007199254740993%2F1', { silent: true })
  expect(get).toHaveBeenCalledTimes(2)
})
