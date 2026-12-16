import { mallHttp } from './index'
import type { MallLocationItem, PickupSlotItem } from '@/types/store'

export interface MallLocationQuery {
  lat?: number
  lng?: number
  keyword?: string
}

export interface PickupSlotQuery {
  date?: string
  days?: number
  leadMinutes?: number
}

export function listMallLocations(shopCode: string, params?: MallLocationQuery): Promise<MallLocationItem[]> {
  return mallHttp(shopCode).get<MallLocationItem[]>('/locations', { params })
}

export function listMallPickupSlots(
  shopCode: string,
  locationId: string,
  params?: PickupSlotQuery,
  signal?: AbortSignal,
): Promise<PickupSlotItem[]> {
  return mallHttp(shopCode).get<PickupSlotItem[]>(`/locations/${encodeURIComponent(locationId)}/pickup-slots`, {
    params, signal, silent: !!signal,
  })
}
