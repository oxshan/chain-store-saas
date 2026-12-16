import { beforeEach, describe, expect, it, vi } from 'vitest'

const { getMock, postMock, patchMock } = vi.hoisted(() => ({
  getMock: vi.fn(),
  postMock: vi.fn(),
  patchMock: vi.fn(),
}))

vi.mock('./index', () => ({
  merchantHttp: {
    get: getMock,
    post: postMock,
    patch: patchMock,
  },
}))

import { orderApi, pickupApi } from './order'

describe('orderApi & pickupApi', () => {
  beforeEach(() => {
    getMock.mockReset()
    postMock.mockReset()
    patchMock.mockReset()
  })

  it('calls order endpoints with expected paths, methods, and idempotency options', async () => {
    getMock.mockResolvedValue({ list: [], pageNo: 1, pageSize: 20, total: 0 })
    patchMock.mockResolvedValue({ shopOrderId: '1', sellerRemark: '加冰袋', updatedAt: '' })
    postMock.mockResolvedValue({ shipmentId: '99', allShipped: false })

    await orderApi.list({ status: 'PAID', fulfillmentType: 'EXPRESS', pageNo: 1, pageSize: 20 })
    expect(getMock).toHaveBeenCalledWith('/orders', {
      params: { status: 'PAID', fulfillmentType: 'EXPRESS', pageNo: 1, pageSize: 20 },
    })

    await orderApi.detail('123456')
    expect(getMock).toHaveBeenCalledWith('/orders/123456')

    await orderApi.updateSellerRemark('123456', { sellerRemark: '加冰袋' })
    expect(patchMock).toHaveBeenCalledWith('/orders/123456/seller-remark', { sellerRemark: '加冰袋' }, { silent: true })

    await orderApi.createShipment(
      '123456',
      { companyCode: 'SF', waybillNo: 'SF001', items: [{ itemOrderId: '1', quantity: 1 }] },
      'idem-ship-1',
    )
    expect(postMock).toHaveBeenCalledWith(
      '/orders/123456/shipments',
      { companyCode: 'SF', waybillNo: 'SF001', items: [{ itemOrderId: '1', quantity: 1 }] },
      { idempotent: true, idempotencyKey: 'idem-ship-1', silent: true },
    )

    await orderApi.listLogisticsCompanies()
    expect(getMock).toHaveBeenCalledWith('/logistics-companies')

    await orderApi.getShipmentTraces('7001')
    expect(getMock).toHaveBeenCalledWith('/shipments/7001/traces', {
      params: undefined,
      silent: true,
    })

    await orderApi.getShipmentTraces('7001', true)
    expect(getMock).toHaveBeenCalledWith('/shipments/7001/traces', {
      params: { refresh: true },
      silent: true,
    })
  })

  it('calls pickup endpoints with expected paths and idempotency options', async () => {
    getMock.mockResolvedValue({})
    postMock.mockResolvedValue({})

    await pickupApi.preview('849261053321')
    expect(getMock).toHaveBeenCalledWith('/pickups/849261053321', { silent: true })

    await pickupApi.verify({ code: '849261053321' }, 'idem-pickup-1')
    expect(postMock).toHaveBeenCalledWith(
      '/pickups/verify',
      { code: '849261053321' },
      { idempotent: true, idempotencyKey: 'idem-pickup-1', silent: true },
    )

    await pickupApi.records({ locationId: '501', from: '2026-12-16', to: '2026-12-16', pageNo: 1, pageSize: 10 })
    expect(getMock).toHaveBeenCalledWith('/pickups/records', {
      params: { locationId: '501', from: '2026-12-16', to: '2026-12-16', pageNo: 1, pageSize: 10 },
    })
  })
})
