export type BannerLinkType = 'PRODUCT' | 'CATEGORY' | 'URL' | 'NONE'
export type FulfillmentType = 'EXPRESS_ONLY' | 'PICKUP_ONLY' | 'BOTH'
export type OptionType = 'SELECT' | 'TEXT'

export interface BannerLink {
  type: BannerLinkType
  id?: string | null
  url?: string | null
}

export interface HomeBanner {
  imageKey: string
  imageUrl: string | null
  title?: string | null
  subtitle?: string | null
  link?: BannerLink | null
}

export interface HomeCategoryEntry {
  categoryId: string
  name?: string | null
  iconKey?: string | null
  iconUrl: string | null
}

export interface BusinessHours {
  weekday: number
  open: string
  close: string
}

export interface MallStoreBrief {
  id: string
  name: string
  code: string
  pickupEnabled: boolean
  address: string | null
  lat: number | null
  lng: number | null
  distanceMeters: number | null
}

export interface MallStore {
  id: string
  name: string
  code: string
  pickupEnabled: boolean
  expressEnabled: boolean
  provinceCode: string | null
  cityCode: string | null
  districtCode: string | null
  address: string | null
  lat: number | null
  lng: number | null
  phone: string | null
  businessHours: BusinessHours[]
  distanceMeters: number | null
  amapUri: string | null
}

export interface MallShopSummary {
  shopCode: string
  name: string
  businessMode: 'SINGLE' | 'CHAIN'
  inventoryMode: 'SHARED' | 'PER_STORE' | null
  expressEnabled: boolean
  pickupEnabled: boolean
  notice: string | null
  requireStoreSelection: boolean
  hideStoreSelector: boolean
  defaultStore: MallStoreBrief | null
}

export interface MallLocationHint {
  enabled: boolean
  province: string | null
  city: string | null
  district: string | null
  address: string | null
  lat: number | null
  lng: number | null
}

export interface MallProductCard {
  hqProductId: string
  productId: string
  categoryId: string
  title: string
  subtitle: string | null
  mainImageKey: string | null
  mainImageUrl: string | null
  minPrice: number
  minOriginalPrice: number
  fulfillmentType: FulfillmentType
  fulfillmentLabels: string[]
  presaleLeadMinutes: number
  presaleHint: string | null
  totalStock: number | null
  soldOut: boolean
}

export interface MallHomeProductGroup {
  title: string
  products: MallProductCard[]
}

export interface MallHome {
  shop: MallShopSummary
  currentStore: MallStoreBrief | null
  banners: HomeBanner[]
  notice: string | null
  categoryEntries: HomeCategoryEntry[]
  productGroups: MallHomeProductGroup[]
  publishedAt: string | null
}

export interface MallCategory {
  id: string
  name: string
  sort: number
  children: MallCategory[]
}

export interface MallSkuOption {
  id: string
  name: string
  type: OptionType
  required: boolean
  choices: string[]
}

export interface MallSku {
  skuId: string
  hqSkuId: string
  specText: string
  imageKey: string | null
  price: number
  originalPrice: number
  onSale: boolean
  availableStock: number | null
  soldOut: boolean
  options: MallSkuOption[]
}

export interface MallProductDetail {
  hqProductId: string
  productId: string
  categoryId: string
  title: string
  subtitle: string | null
  mainImageKey: string | null
  mainImageUrl: string | null
  imageKeys: string[]
  imageUrls: string[]
  minPrice: number
  minOriginalPrice: number
  fulfillmentType: FulfillmentType
  fulfillmentLabels: string[]
  presaleLeadMinutes: number
  presaleHint: string | null
  detailHtml: string | null
  sevenDayReturn: boolean
  totalStock: number | null
  soldOut: boolean
  skus: MallSku[]
}

export interface CursorPage<T> {
  list: T[]
  nextCursor: string | null
  hasMore: boolean
}
