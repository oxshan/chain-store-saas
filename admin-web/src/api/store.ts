import { commonHttp, merchantHttp } from './index'
import type {
  LocationCreatePayload,
  LocationItem,
  LocationStatus,
  LocationType,
  LocationUpdatePayload,
  PickupBlackout,
  PickupSlotRule,
  PickupSlotRuleInput,
  RegionItem,
} from '@/types/store'

export interface LocationListParams {
  type?: LocationType
  status?: LocationStatus
  keyword?: string
}

export const storeApi = {
  list(params?: LocationListParams): Promise<LocationItem[]> {
    return merchantHttp.get<LocationItem[]>('/locations', { params })
  },

  get(id: string): Promise<LocationItem> {
    return merchantHttp.get<LocationItem>(`/locations/${encodeURIComponent(id)}`)
  },

  create(payload: LocationCreatePayload): Promise<LocationItem> {
    return merchantHttp.post<LocationItem>('/locations', payload)
  },

  update(id: string, payload: LocationUpdatePayload): Promise<LocationItem> {
    return merchantHttp.put<LocationItem>(`/locations/${encodeURIComponent(id)}`, payload)
  },

  updateStatus(id: string, status: LocationStatus): Promise<LocationItem> {
    return merchantHttp.patch<LocationItem>(`/locations/${encodeURIComponent(id)}/status`, { status })
  },

  listPickupSlotRules(locationId: string): Promise<PickupSlotRule[]> {
    return merchantHttp.get<PickupSlotRule[]>(`/locations/${encodeURIComponent(locationId)}/pickup-slot-rules`)
  },

  savePickupSlotRules(locationId: string, rules: PickupSlotRuleInput[]): Promise<PickupSlotRule[]> {
    return merchantHttp.put<PickupSlotRule[]>(`/locations/${encodeURIComponent(locationId)}/pickup-slot-rules`, { rules })
  },

  listPickupBlackouts(locationId: string): Promise<PickupBlackout[]> {
    return merchantHttp.get<PickupBlackout[]>(`/locations/${encodeURIComponent(locationId)}/pickup-blackouts`)
  },

  createPickupBlackout(locationId: string, payload: { blackoutDate: string; reason?: string }): Promise<PickupBlackout> {
    return merchantHttp.post<PickupBlackout>(`/locations/${encodeURIComponent(locationId)}/pickup-blackouts`, payload)
  },

  deletePickupBlackout(locationId: string, blackoutId: string): Promise<void> {
    return merchantHttp.delete<void>(
      `/locations/${encodeURIComponent(locationId)}/pickup-blackouts/${encodeURIComponent(blackoutId)}`,
    )
  },

  listRegions(parentCode?: string): Promise<RegionItem[]> {
    return commonHttp.get<RegionItem[]>('/regions', { params: parentCode ? { parentCode } : undefined })
  },
}
