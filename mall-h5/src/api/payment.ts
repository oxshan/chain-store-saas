import type { CreatePaymentRequest, CreatePaymentResult, OrderPaymentStatus } from '@/types/payment'
import { validOrderId } from '@/utils/order'
import { isSafePayUrl, isValidShopCode } from '@/utils/payment'
import { mallHttp } from './index'

const POLL_STATES = new Set(['PENDING', 'SUCCESS', 'CLOSED'])

export async function fetchOrderPaymentStatus(
  shopCode: string,
  payOrderId: string,
  options?: { sync?: boolean; signal?: AbortSignal },
): Promise<OrderPaymentStatus> {
  if (!isValidShopCode(shopCode) || !validOrderId(payOrderId)) {
    throw new Error('订单参数无效')
  }
  const result = await mallHttp(shopCode).get<OrderPaymentStatus>(`/orders/${encodeURIComponent(payOrderId)}/payment-status`, {
    params: { sync: options?.sync ?? true },
    silent: true,
    signal: options?.signal,
  })
  if (!result || result.payOrderId !== payOrderId || !POLL_STATES.has(result.pollState)) {
    throw new Error('支付状态数据异常，请稍后重试')
  }
  return result
}

export async function createPayment(
  shopCode: string,
  request: CreatePaymentRequest,
  idempotencyKey: string,
  signal?: AbortSignal,
): Promise<CreatePaymentResult> {
  if (!isValidShopCode(shopCode) || !validOrderId(request.payOrderId)) {
    throw new Error('订单参数无效')
  }
  if (!idempotencyKey?.trim()) {
    throw new Error('缺少支付防重标识')
  }
  const result = await mallHttp(shopCode).post<CreatePaymentResult>('/payments', request, {
    idempotent: true,
    idempotencyKey,
    silent: true,
    signal,
  })
  if (!result || !isSafePayUrl(result.payUrl)) {
    throw new Error('支付跳转地址异常，请稍后重试')
  }
  return result
}

export async function cancelOrder(
  shopCode: string,
  payOrderId: string,
  idempotencyKey: string,
  signal?: AbortSignal,
): Promise<void> {
  if (!isValidShopCode(shopCode) || !validOrderId(payOrderId)) {
    throw new Error('订单参数无效')
  }
  if (!idempotencyKey?.trim()) {
    throw new Error('缺少取消订单防重标识')
  }
  await mallHttp(shopCode).post<void>(`/orders/${encodeURIComponent(payOrderId)}/cancel`, undefined, {
    idempotent: true,
    idempotencyKey,
    silent: true,
    signal,
  })
}
