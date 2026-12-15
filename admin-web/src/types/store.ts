export type LocationType = 'STORE' | 'WAREHOUSE'
export type LocationStatus = 'ACTIVE' | 'DISABLED'
export type RelationType = 'DIRECT' | 'FRANCHISE'
export type ProductSyncMode = 'AUTO' | 'MANUAL'
export type BranchStatus = 'ACTIVE' | 'DETACHED'

export interface BusinessHours {
  weekday: number
  open: string
  close: string
}

export interface LocationItem {
  id: string
  type: LocationType
  hqWarehouse: boolean
  name: string
  code: string
  provinceCode: string | null
  provinceName: string | null
  cityCode: string | null
  cityName: string | null
  districtCode: string | null
  districtName: string | null
  address: string | null
  lat: number | null
  lng: number | null
  phone: string | null
  businessHours: BusinessHours[]
  pickupEnabled: boolean
  status: LocationStatus
  relationType: RelationType | null
  productSyncMode: ProductSyncMode | null
  branchStatus: BranchStatus | null
  createdAt: string
  updatedAt: string
}

export interface LocationCreatePayload {
  type: LocationType
  name: string
  code: string
  provinceCode?: string | null
  cityCode?: string | null
  districtCode?: string | null
  address?: string | null
  lat?: number | null
  lng?: number | null
  phone?: string | null
  businessHours?: BusinessHours[]
  pickupEnabled?: boolean
  productSyncMode?: ProductSyncMode
}

export interface LocationUpdatePayload {
  name: string
  code: string
  provinceCode?: string | null
  cityCode?: string | null
  districtCode?: string | null
  address?: string | null
  lat?: number | null
  lng?: number | null
  phone?: string | null
  businessHours?: BusinessHours[]
  pickupEnabled?: boolean
  productSyncMode?: ProductSyncMode
}

export interface PickupSlotRule {
  id: string
  locationId: string
  weekdays: number[]
  startTime: string
  endTime: string
  slotMinutes: number
  capacityPerSlot: number
}

export interface PickupSlotRuleInput {
  weekdays: number[]
  startTime: string
  endTime: string
  slotMinutes: number
  capacityPerSlot: number
}

export interface PickupBlackout {
  id: string
  locationId: string
  blackoutDate: string
  reason: string | null
}

export interface RegionItem {
  code: string
  name: string
  level: number
  leaf: boolean
}
