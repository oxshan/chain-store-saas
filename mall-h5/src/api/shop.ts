import { mallHttp } from './index'

export interface ShopPublicInfo {
  shopCode: string
  name: string
  businessMode: 'SINGLE' | 'CHAIN'
  expressEnabled: boolean
  pickupEnabled: boolean
  setupCompleted: boolean
  logoUrl: string | null
  contactPhone: string | null
  contactAddress: string | null
}

export function fetchShopPublicInfo(shopCode: string) {
  return mallHttp(shopCode).get<ShopPublicInfo>('/shop', { silent: true })
}
