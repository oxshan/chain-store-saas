import { merchantHttp, type PageResult } from './index'
import type {
  LogisticsCompany,
  MerchantOrderDetail,
  MerchantOrderListItem,
  MerchantOrderPageParams,
  OrderShipmentCreateReq,
  OrderShipmentRsp,
  PickupPreview,
  PickupRecord,
  PickupRecordPageParams,
  PickupVerifyReq,
  PickupVerifyRsp,
  SellerRemarkRsp,
  SellerRemarkUpdateReq,
} from '@/types/order'

export const orderApi = {
  list(params?: MerchantOrderPageParams): Promise<PageResult<MerchantOrderListItem>> {
    return merchantHttp.get<PageResult<MerchantOrderListItem>>('/orders', { params })
  },

  detail(shopOrderId: string): Promise<MerchantOrderDetail> {
    return merchantHttp.get<MerchantOrderDetail>(`/orders/${encodeURIComponent(shopOrderId)}`)
  },

  updateSellerRemark(shopOrderId: string, payload: SellerRemarkUpdateReq): Promise<SellerRemarkRsp> {
    return merchantHttp.patch<SellerRemarkRsp>(`/orders/${encodeURIComponent(shopOrderId)}/seller-remark`, payload, {
      silent: true,
    })
  },

  createShipment(
    shopOrderId: string,
    payload: OrderShipmentCreateReq,
    idempotencyKey?: string,
  ): Promise<OrderShipmentRsp> {
    return merchantHttp.post<OrderShipmentRsp>(`/orders/${encodeURIComponent(shopOrderId)}/shipments`, payload, {
      idempotent: true,
      idempotencyKey,
      silent: true,
    })
  },

  listLogisticsCompanies(): Promise<LogisticsCompany[]> {
    return merchantHttp.get<LogisticsCompany[]>('/logistics-companies')
  },
}

export const pickupApi = {
  preview(code: string): Promise<PickupPreview> {
    return merchantHttp.get<PickupPreview>(`/pickups/${encodeURIComponent(code)}`, { silent: true })
  },

  verify(payload: PickupVerifyReq, idempotencyKey?: string): Promise<PickupVerifyRsp> {
    return merchantHttp.post<PickupVerifyRsp>('/pickups/verify', payload, {
      idempotent: true,
      idempotencyKey,
      silent: true,
    })
  },

  records(params?: PickupRecordPageParams): Promise<PageResult<PickupRecord>> {
    return merchantHttp.get<PageResult<PickupRecord>>('/pickups/records', { params })
  },
}
