import type { components } from '@/types/after-sale'
import { mallHttp, platformMallHttp, type CursorPageResult } from './index'

type Schemas = components['schemas']
export type AfterSale = Schemas['Summary']
export type AfterSaleType = AfterSale['type']
export type AfterSaleStatus = AfterSale['status']
export type ReturnShipment = Schemas['ReturnShipment']
export type AfterSalePreviewItemReq = Schemas['AfterSalePreviewItemReq']
export type AfterSalePreviewReq = Schemas['AfterSalePreviewReq']
export type AfterSalePreviewItemRsp = Schemas['AfterSalePreviewItemRsp']
export type AfterSalePreviewRsp = Schemas['AfterSalePreviewRsp']
export type AfterSaleCreateItemReq = Schemas['AfterSaleCreateItemReq']
export type AfterSaleCreateReq = Schemas['AfterSaleCreateReq']
export type AfterSaleCreateRsp = Schemas['AfterSaleCreateRsp']

export function listAfterSales(shopCode: string, cursor: string | undefined, signal: AbortSignal) {
  return mallHttp(shopCode).get<CursorPageResult<AfterSale>>('/after-sales', {
    params: { cursor, pageSize: 15 }, signal, silent: true,
  })
}

export function getAfterSale(shopCode: string, id: string, signal: AbortSignal) {
  return mallHttp(shopCode).get<Schemas['Detail']>(`/after-sales/${encodeURIComponent(id)}`, {
    signal, silent: true,
  })
}

export function listCompanies(signal: AbortSignal) {
  return platformMallHttp().get<Schemas['Company'][]>('/logistics-companies', { signal, silent: true })
}

export function registerReturn(shopCode: string, id: string, body: ReturnShipment, idempotencyKey: string) {
  return mallHttp(shopCode).post<unknown>(`/after-sales/${encodeURIComponent(id)}/return-shipment`, body, {
    idempotent: true, idempotencyKey, silent: true,
  })
}

/** 试算我的售后申请（POST /api/mall/v1/{shopCode}/after-sales/preview）。 */
export function previewAfterSale(shopCode: string, body: AfterSalePreviewReq, signal?: AbortSignal) {
  return mallHttp(shopCode).post<AfterSalePreviewRsp>('/after-sales/preview', body, {
    signal,
    silent: true,
  })
}

/** 提交售后申请（POST /api/mall/v1/{shopCode}/after-sales，带 Idempotency-Key 防重）。 */
export function createAfterSale(
  shopCode: string,
  body: AfterSaleCreateReq,
  idempotencyKey?: string,
  signal?: AbortSignal,
) {
  return mallHttp(shopCode).post<AfterSaleCreateRsp>('/after-sales', body, {
    idempotent: true,
    idempotencyKey,
    signal,
    silent: true,
  })
}
