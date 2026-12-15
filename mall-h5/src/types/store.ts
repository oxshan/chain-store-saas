export interface BusinessHours {
  weekday: number
  open: string
  close: string
}

export interface MallLocationItem {
  id: string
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
  distanceMeters: number | null
}

export interface PickupSlotItem {
  date: string
  start: string
  end: string
  capacity: number
  remaining: number
}
