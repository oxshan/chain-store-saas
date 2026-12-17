import { expect, it, vi } from 'vitest'
import { afterSaleApi } from './afterSale'

const get = vi.hoisted(() => vi.fn())
vi.mock('./index', () => ({ merchantHttp: { get } }))

it('queries merchant after-sales and reads return tracking from detail without another request', async () => {
  const params = { pageNo: 2, pageSize: 20, storeId: '9912345678901234567', orderNo: 'S01', afterSaleNo: 'R01' }
  await afterSaleApi.list(params)
  expect(get).toHaveBeenCalledWith('/after-sales', { params, silent: true })
  get.mockResolvedValueOnce({ returnShipment: { traces: [] } })
  expect((await afterSaleApi.detail('9007199254740993/1')).returnShipment?.traces).toEqual([])
  expect(get).toHaveBeenLastCalledWith('/after-sales/9007199254740993%2F1', { silent: true })
  expect(get).toHaveBeenCalledTimes(2)
})
