// C 端商品浏览（F5）接口类型：/api/mall/v1/{shopCode}/categories、/products

export type FulfillmentType = 'EXPRESS_ONLY' | 'PICKUP_ONLY' | 'BOTH'
export type OptionType = 'SELECT' | 'TEXT'

export interface MallCategory {
  id: string
  name: string
  children: MallCategory[]
}

export interface MallProductCard {
  /** 总部商品 ID：商品链接、购物车用，切换门店不变 */
  hqProductId: string
  productId: string
  categoryId: string
  title: string
  subtitle: string
  mainImageUrl: string | null
  /** 在售 SKU 的最低售价（分） */
  minPrice: number
  minOriginalPrice: number
  fulfillmentType: FulfillmentType
  presaleLeadMinutes: number
}

export interface MallSpecGroup {
  name: string
  values: string[]
}

export interface MallSku {
  hqSkuId: string
  skuId: string
  spec: Record<string, string>
  specText: string
  price: number
  originalPrice: number
  onSale: boolean
}

export interface MallProductOption {
  id: string
  name: string
  type: OptionType
  required: boolean
  choices: string[]
}

export interface MallProductDetail extends MallProductCard {
  imageUrls: (string | null)[]
  /** 保存时已在后端按白名单清洗 */
  detailHtml: string
  sevenDayReturn: boolean
  specs: MallSpecGroup[]
  skus: MallSku[]
  options: MallProductOption[]
}

export interface ShopInfo {
  shopCode: string
  name: string
  businessMode: 'SINGLE' | 'CHAIN'
  expressEnabled: boolean
  pickupEnabled: boolean
}
