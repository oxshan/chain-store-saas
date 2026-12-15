// 商品（F5）接口类型：/api/merchant/v1/categories、/hq-products、/files/presign

export type FulfillmentType = 'EXPRESS_ONLY' | 'PICKUP_ONLY' | 'BOTH'
export type ProductStatus = 'ON_SALE' | 'OFF_SHELF'
export type SkuStatus = 'ACTIVE' | 'DISABLED'
export type OptionType = 'SELECT' | 'TEXT'

export interface CategoryRsp {
  id: string
  /** '0' = 一级 */
  parentId: string
  name: string
  sort: number
  productCount: number
  children: CategoryRsp[]
}

export interface CategorySaveReq {
  parentId?: string
  name: string
  sort?: number
}

export interface HqProductSkuReq {
  id?: string
  /** 规格，按规格项顺序；单规格为 {} */
  spec: Record<string, string>
  skuCode?: string
  /** 划线价（分） */
  originalPrice?: number
  /** 售价（分） */
  price: number
  weightGrams?: number
  status?: SkuStatus
}

export interface HqProductOptionReq {
  id?: string
  name: string
  type: OptionType
  required: boolean
  choices?: string[]
}

export interface HqProductSaveReq {
  categoryId: string
  title: string
  subtitle?: string
  mainImageKey?: string
  imageKeys: string[]
  detailHtml?: string
  fulfillmentType: FulfillmentType
  presaleLeadMinutes: number
  sevenDayReturn: boolean
  freightTemplateId?: string | null
  status?: ProductStatus
  sort?: number
  skus: HqProductSkuReq[]
  options: HqProductOptionReq[]
}

export interface HqProductSkuRsp {
  id: string
  spec: Record<string, string>
  specText: string
  skuCode: string
  originalPrice: number
  price: number
  weightGrams: number
  status: SkuStatus
}

export interface ProductOptionRsp {
  id: string
  name: string
  type: OptionType
  required: boolean
  choices: string[]
}

export interface HqProductRsp {
  id: string
  categoryId: string
  title: string
  subtitle: string
  mainImageKey: string
  mainImageUrl: string | null
  imageKeys: string[]
  imageUrls: (string | null)[]
  detailHtml: string
  fulfillmentType: FulfillmentType
  presaleLeadMinutes: number
  sevenDayReturn: boolean
  freightTemplateId: string | null
  status: ProductStatus
  sort: number
  contentVersion: number
  skus: HqProductSkuRsp[]
  options: ProductOptionRsp[]
  createdAt: string
  updatedAt: string
}

export interface HqProductListRsp {
  id: string
  title: string
  mainImageUrl: string | null
  categoryId: string
  categoryName: string
  minPrice: number
  maxPrice: number
  activeSkuCount: number
  specSummary: string
  fulfillmentType: FulfillmentType
  presaleLeadMinutes: number
  status: ProductStatus
  sort: number
  updatedAt: string
}

export interface HqProductPageReq {
  pageNo: number
  pageSize: number
  keyword?: string
  categoryId?: string
  status?: ProductStatus
}

export interface HqProductStatusRsp {
  updatedCount: number
}

export interface FilePresignRsp {
  key: string
  url: string
  contentType: string
  contentLength: number
  expiresInSeconds: number
  viewUrl: string
}
