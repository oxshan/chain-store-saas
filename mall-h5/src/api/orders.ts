import type {
  MallOrderConfirmReceiveRsp,
  MallOrderDetail,
  MallOrderListItem,
  MallOrderTab,
  ShipmentTraceSummary,
} from '@/types/order'
import { mallHttp, type CursorPageResult } from './index'

export interface MallOrderListParams {
  tab?: MallOrderTab
  cursor?: string
  pageSize?: number
}

/** 游标分页查询我的订单列表（GET /api/mall/v1/{shopCode}/orders）。 */
export function listMallOrders(
  shopCode: string,
  params: MallOrderListParams = {},
  signal?: AbortSignal,
): Promise<CursorPageResult<MallOrderListItem>> {
  return mallHttp(shopCode).get<CursorPageResult<MallOrderListItem>>('/orders', {
    params: {
      tab: params.tab ?? 'ALL',
      ...(params.cursor ? { cursor: params.cursor } : {}),
      ...(params.pageSize ? { pageSize: params.pageSize } : {}),
    },
    signal,
    silent: true,
  })
}

/** 查询我的订单详情（GET /api/mall/v1/{shopCode}/orders/{shopOrderId}）。 */
export function getMallOrderDetail(
  shopCode: string,
  shopOrderId: string,
  signal?: AbortSignal,
): Promise<MallOrderDetail> {
  return mallHttp(shopCode).get<MallOrderDetail>(`/orders/${encodeURIComponent(shopOrderId)}`, {
    signal,
    silent: true,
  })
}

/** 买家确认收货（POST /api/mall/v1/{shopCode}/orders/{shopOrderId}/confirm-receive）。 */
export function confirmReceiveMallOrder(
  shopCode: string,
  shopOrderId: string,
  idempotencyKey?: string,
): Promise<MallOrderConfirmReceiveRsp> {
  return mallHttp(shopCode).post<MallOrderConfirmReceiveRsp>(
    `/orders/${encodeURIComponent(shopOrderId)}/confirm-receive`,
    undefined,
    {
      idempotent: true,
      idempotencyKey,
    },
  )
}

/** 买家取消未支付订单（POST /api/mall/v1/{shopCode}/orders/{payOrderId}/cancel）。 */
export function cancelMallOrder(
  shopCode: string,
  payOrderId: string,
  idempotencyKey?: string,
): Promise<void> {
  return mallHttp(shopCode).post<void>(`/orders/${encodeURIComponent(payOrderId)}/cancel`, undefined, {
    idempotent: true,
    idempotencyKey,
  })
}

/** 删除（软隐藏）终态订单（DELETE /api/mall/v1/{shopCode}/orders/{shopOrderId}）。 */
export function deleteMallOrder(shopCode: string, shopOrderId: string): Promise<void> {
  return mallHttp(shopCode).delete<void>(`/orders/${encodeURIComponent(shopOrderId)}`)
}

/** 查询我的订单指定包裹物流轨迹（GET /api/mall/v1/{shopCode}/orders/{shopOrderId}/shipments/{shipmentId}/traces）。 */
export function fetchShipmentTraces(
  shopCode: string,
  shopOrderId: string,
  shipmentId: string,
  refresh = false,
  signal?: AbortSignal,
): Promise<ShipmentTraceSummary> {
  return mallHttp(shopCode).get<ShipmentTraceSummary>(
    `/orders/${encodeURIComponent(shopOrderId)}/shipments/${encodeURIComponent(shipmentId)}/traces`,
    {
      params: refresh ? { refresh: true } : undefined,
      signal,
      silent: true,
    },
  )
}
