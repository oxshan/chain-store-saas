import type { components } from '@/types/after-sale'
import { mallHttp, platformMallHttp, type CursorPageResult } from './index'

type Schemas = components['schemas']
export type AfterSale = Schemas['Summary']
export type ReturnShipment = Schemas['ReturnShipment']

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
