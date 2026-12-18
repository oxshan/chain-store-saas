import type { InternalAxiosRequestConfig } from 'axios'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { mallHttp } from '@/api'
import {
  createAfterSale,
  previewAfterSale,
  type AfterSaleCreateReq,
  type AfterSaleCreateRsp,
  type AfterSalePreviewReq,
  type AfterSalePreviewRsp,
} from '@/api/afterSale'
import { ApiError } from '@/api/http'
import { clearToken, setToken } from '@/api/session'
import type { MallOrderDetail, OrderStatus } from '@/types/order'
import {
  canApplyAfterSaleStatus,
  defaultAfterSaleType,
  formatAfterSaleSubmitSuccess,
  validateAfterSaleForm,
} from '@/utils/afterSale'

vi.mock('@/router', () => ({ default: {} }))

const shopCode = 'orange-cake'

function makeOrder(overrides?: Partial<MallOrderDetail>): MallOrderDetail {
  return {
    shopOrderId: '9007199254742001',
    payOrderId: '9007199254741001',
    orderNo: '202612161400001001',
    status: 'PAID',
    statusEx: null,
    reverseStatus: 'NONE',
    fulfillmentType: 'EXPRESS',
    locationId: '101',
    locationName: '线上发货仓',
    pickupLocationId: null,
    pickupLocationName: null,
    pickupLocationAddress: null,
    pickupLocationPhone: null,
    quantity: 2,
    goodsAmount: 20000,
    promotionAmount: 0,
    pointsUsed: 100,
    pointsAmount: 1000,
    freightAmount: 1200,
    payAmount: 20200,
    promotionSummary: null,
    pickupDate: null,
    pickupSlotStart: null,
    pickupSlotEnd: null,
    expectedShipDate: null,
    buyerRemark: null,
    receiveType: null,
    cancelReason: null,
    createdAt: '2026-12-16T10:00:00+08:00',
    payTime: '2026-12-16T10:01:00+08:00',
    shipTime: null,
    receiveTime: null,
    completeTime: null,
    cancelTime: null,
    expiredAt: null,
    shippingAddress: null,
    pickupCode: null,
    items: [],
    shipments: [],
    ...overrides,
  }
}

beforeEach(() => {
  vi.stubGlobal('localStorage', {
    setItem: vi.fn(),
    removeItem: vi.fn(),
    getItem: vi.fn(() => null),
  })
  setToken('buyer-token')
})

afterEach(() => {
  clearToken()
  vi.unstubAllGlobals()
})

describe('afterSale API 契约', () => {
  it('previewAfterSale 发送 POST /after-sales/preview 并解析试算响应', async () => {
    const captured: InternalAxiosRequestConfig[] = []
    const response: AfterSalePreviewRsp = {
      items: [
        {
          itemOrderId: '9001',
          availableQuantity: 2,
          quantity: 1,
          refundAmount: 10800,
          refundPoints: 50,
        },
      ],
      freightAmount: 1200,
      refundAmount: 12000,
      refundPoints: 50,
    }
    mallHttp(shopCode).axios.defaults.adapter = async (config) => {
      captured.push(config)
      return {
        config,
        status: 200,
        statusText: 'OK',
        headers: {},
        data: { code: 0, msg: 'ok', data: response, traceId: null },
      }
    }

    const req: AfterSalePreviewReq = {
      shopOrderId: '9007199254742001',
      type: 'REFUND_ONLY',
      items: [{ itemOrderId: '9001', quantity: 1 }],
    }
    const controller = new AbortController()
    const result = await previewAfterSale(shopCode, req, controller.signal)

    expect(result).toEqual(response)
    expect(captured).toHaveLength(1)
    expect(captured[0].method).toBe('post')
    expect(captured[0].baseURL).toBe(`/api/mall/v1/${shopCode}`)
    expect(captured[0].url).toBe('/after-sales/preview')
    expect(captured[0].signal).toBe(controller.signal)
    expect(JSON.parse(String(captured[0].data))).toEqual(req)
    expect(captured[0].headers.get('Idempotency-Key')).toBeUndefined()
  })

  it('createAfterSale 发送 POST /after-sales 并携带 Idempotency-Key 请求头', async () => {
    const captured: InternalAxiosRequestConfig[] = []
    const response: AfterSaleCreateRsp = {
      id: '9007199254749001',
      afterSaleNo: 'AS202612160001',
      type: 'RETURN_REFUND',
      status: 'PENDING_REVIEW',
      refundAmount: 10800,
      refundPoints: 50,
    }
    mallHttp(shopCode).axios.defaults.adapter = async (config) => {
      captured.push(config)
      return {
        config,
        status: 200,
        statusText: 'OK',
        headers: {},
        data: { code: 0, msg: 'ok', data: response, traceId: null },
      }
    }

    const req: AfterSaleCreateReq = {
      shopOrderId: '9007199254742001',
      type: 'RETURN_REFUND',
      items: [{ itemOrderId: '9001', quantity: 1 }],
      reason: '商品包装破损',
      description: '外箱一角受压',
    }
    const result = await createAfterSale(shopCode, req, 'idem-key-1')

    expect(result).toEqual(response)
    expect(captured).toHaveLength(1)
    expect(captured[0].method).toBe('post')
    expect(captured[0].url).toBe('/after-sales')
    expect(captured[0].headers.get('Idempotency-Key')).toBe('idem-key-1')
    expect(JSON.parse(String(captured[0].data))).toEqual(req)
  })

  it('createAfterSale 未显式传 key 时仍自动生成 Idempotency-Key 且透传业务错误', async () => {
    const captured: InternalAxiosRequestConfig[] = []
    mallHttp(shopCode).axios.defaults.adapter = async (config) => {
      captured.push(config)
      return {
        config,
        status: 200,
        statusText: 'OK',
        headers: {},
        data: { code: 163003, msg: '订单状态已变更，请刷新后重试', data: null, traceId: 't-1' },
      }
    }

    const req: AfterSaleCreateReq = {
      shopOrderId: '9007199254742001',
      type: 'REFUND_ONLY',
      items: [{ itemOrderId: '9001', quantity: 1 }],
      reason: '不想要了',
    }
    await expect(createAfterSale(shopCode, req)).rejects.toMatchObject({
      name: ApiError.name,
      code: 163003,
      message: '订单状态已变更，请刷新后重试',
    })
    expect(typeof captured[0].headers.get('Idempotency-Key')).toBe('string')
    expect(String(captured[0].headers.get('Idempotency-Key')).length).toBeGreaterThan(0)
  })
})

describe('afterSale 工具函数', () => {
  it.each<[OrderStatus, boolean]>([
    ['CREATED', false],
    ['PAID', true],
    ['SHIPPED', true],
    ['RECEIVED', true],
    ['COMPLETED', true],
    ['CANCELED', false],
    ['CLOSED', false],
  ])('订单状态 %s 是否允许显示申请售后入口 -> %s', (status, expected) => {
    expect(canApplyAfterSaleStatus(status)).toBe(expected)
  })

  it('根据订单发货状态给出默认售后类型', () => {
    expect(defaultAfterSaleType(makeOrder({ status: 'PAID' }))).toBe('REFUND_ONLY')
    expect(defaultAfterSaleType(makeOrder({ status: 'SHIPPED' }))).toBe('RETURN_REFUND')
    expect(defaultAfterSaleType(makeOrder({ status: 'RECEIVED' }))).toBe('RETURN_REFUND')
    expect(defaultAfterSaleType(makeOrder({ status: 'PAID', fulfillmentType: 'PICKUP' }))).toBe('REFUND_ONLY')
  })

  it('校验申请原因与补充说明的必填、去空白与长度上限', () => {
    expect(validateAfterSaleForm('   ', '')).toEqual({ ok: false, error: '请填写申请原因' })
    expect(validateAfterSaleForm('a'.repeat(65), '')).toEqual({
      ok: false,
      error: '申请原因不能超过 64 个字符',
    })
    expect(validateAfterSaleForm(`  ${'a'.repeat(64)}  `, '   ')).toEqual({
      ok: true,
      reason: 'a'.repeat(64),
    })
    expect(validateAfterSaleForm('包装破损', 'b'.repeat(501))).toEqual({
      ok: false,
      error: '补充说明不能超过 500 个字符',
    })
    expect(validateAfterSaleForm('  包装破损  ', `  ${'b'.repeat(500)}  `)).toEqual({
      ok: true,
      reason: '包装破损',
      description: 'b'.repeat(500),
    })
  })

  it('按创建响应生成明确提示文案', () => {
    expect(
      formatAfterSaleSubmitSuccess({
        id: '1',
        afterSaleNo: 'AS1',
        type: 'REFUND_ONLY',
        status: 'REFUNDED',
        refundAmount: 1000,
        refundPoints: 0,
      }),
    ).toContain('退款已完成')
    expect(
      formatAfterSaleSubmitSuccess({
        id: '2',
        afterSaleNo: 'AS2',
        type: 'REFUND_ONLY',
        status: 'REFUNDING',
        refundAmount: 1000,
        refundPoints: 0,
      }),
    ).toContain('退款处理中')
    expect(
      formatAfterSaleSubmitSuccess({
        id: '3',
        afterSaleNo: 'AS3',
        type: 'RETURN_REFUND',
        status: 'PENDING_REVIEW',
        refundAmount: 1000,
        refundPoints: 0,
      }),
    ).toContain('待商家审核')
  })
})
