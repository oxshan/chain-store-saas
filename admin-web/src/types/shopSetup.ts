export type BusinessMode = 'SINGLE' | 'CHAIN'
export type InventoryMode = 'SHARED' | 'PER_STORE'
export type ShopSetupStepCode = 'BUSINESS_INFO' | 'INVENTORY_MODE' | 'FULFILLMENT' | 'STORE' | 'FREIGHT_TEMPLATE'

export interface ShopSetupStep {
  code: ShopSetupStepCode
  title: string
  description: string
  applicable: boolean
  required: boolean
  completed: boolean
  summary: string
}

export interface ShopSetupStoreSummary {
  id: string
  name: string
  phone: string | null
  address: string | null
  profileCompleted: boolean
}

export interface ShopSetupProgress {
  merchantId: string
  shopCode: string
  shopName: string
  logoKey: string | null
  logoUrl: string | null
  storageEnabled: boolean
  businessMode: BusinessMode
  inventoryMode: InventoryMode
  inventoryModeLocked: boolean
  expressEnabled: boolean
  pickupEnabled: boolean
  activeStoreCount: number
  hasHqWarehouse: boolean
  primaryStore: ShopSetupStoreSummary | null
  freightTemplateCount: number
  completed: boolean
  completedStepCount: number
  totalStepCount: number
  currentStep: ShopSetupStepCode | null
  steps: ShopSetupStep[]
}

export interface ShopSetupBusinessInfoRequest {
  name: string
  logoKey?: string | null
}

export interface ShopSetupInventoryModeRequest {
  inventoryMode: InventoryMode
}

export interface ShopSetupFulfillmentRequest {
  expressEnabled: boolean
  pickupEnabled: boolean
}

export interface ShopSetupLogoUploadRequest {
  contentType: string
  size: number
}

export interface ShopSetupLogoUploadResponse {
  key: string
  url: string
  contentType: string
  contentLength: number
  expiresInSeconds: number
  viewUrl: string
}
