import type { OrderCreateRequest, OrderCreateResult, OrderPreview, PreviewRequest } from '@/types/order-preview'
import { validOrderId } from '@/utils/order'
import { mallHttp } from './index'

export function previewOrder(shopCode: string, request: PreviewRequest, signal: AbortSignal) {
  return mallHttp(shopCode).post<OrderPreview>('/orders/preview', request, { signal, silent: true })
}

function validOrderNo(value: string) {
  return typeof value === 'string' && /^\d{18}$/.test(value)
}

export async function createOrder(shopCode: string, request: OrderCreateRequest, idempotencyKey: string, signal: AbortSignal) {
  if (!idempotencyKey?.trim()) throw new Error('缺少下单请求标识')
  const result = await mallHttp(shopCode).post<OrderCreateResult>('/orders', request, {
    idempotent: true, idempotencyKey, silent: true, signal,
  })
  if (!validOrderId(result?.payOrderId) || !validOrderId(result.shopOrderId) ||
      !validOrderNo(result.payOrderNo) || !validOrderNo(result.shopOrderNo) ||
      !(result.status === 'PAID' && result.payAmount === 0 && result.expiredAt === null ||
        result.status === 'CREATED' && Number.isSafeInteger(result.payAmount) && result.payAmount > 0 &&
        typeof result.expiredAt === 'string' && /^\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d(?:\.\d+)?\+08:00$/.test(result.expiredAt) &&
        Number.isFinite(Date.parse(result.expiredAt)))) {
    throw new Error('下单结果异常，请核对订单')
  }
  return result
}
