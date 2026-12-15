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
  /** 仅编辑时有效：true 时强制覆盖门店已修改的字段 */
  forceOverwrite?: boolean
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
  syncTaskId: string | null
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
  distributedCount: number
  syncPendingCount: number
  syncFailedCount: number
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

// ── 复制模式：下发、同步任务、同步策略、门店商品（F5 ②） ──────────────────────

export type ProductSyncMode = 'AUTO' | 'MANUAL'
export type SyncStatus = 'SYNCED' | 'PENDING' | 'FAILED'
export type SyncTaskType = 'DISTRIBUTE' | 'UPDATE' | 'FORCE_OVERWRITE' | 'WITHDRAW'
export type SyncTaskStatus = 'PENDING' | 'RUNNING' | 'SUCCESS' | 'PARTIAL_FAILED' | 'FAILED'
export type RevokedFieldAction = 'KEEP' | 'RESTORE_HQ'

export interface DistributeTargetRsp {
  locationId: string
  name: string
  code: string
  productSyncMode: ProductSyncMode
  distributedCount: number
}

export interface SyncTaskIdRsp {
  taskId: string
}

export interface SyncTaskRsp {
  id: string
  taskType: SyncTaskType
  status: SyncTaskStatus
  total: number
  success: number
  failed: number
  productTitles: string[]
  productCount: number
  locationCount: number
  operatorId: string | null
  createdAt: string
  finishedAt: string | null
}

export interface SyncTaskResultRsp {
  hqProductId: string
  productTitle: string
  locationId: string
  locationName: string
  syncStatus: SyncStatus
  syncedVersion: number
  failReason: string | null
  lastSyncedAt: string | null
}

export interface SyncTaskDetailRsp extends SyncTaskRsp {
  results: SyncTaskResultRsp[]
}

export interface SyncFieldRsp {
  key: string
  label: string
}

export interface SyncPolicyRsp {
  branchEditableFields: string[]
  autoDistributeNew: boolean
  availableFields: SyncFieldRsp[]
}

export interface SyncPolicySaveReq {
  branchEditableFields: string[]
  autoDistributeNew: boolean
  revokedFieldAction?: RevokedFieldAction
}

export interface SyncPolicySaveRsp {
  policy: SyncPolicyRsp
  forceTaskId: string | null
}

export interface SyncPolicyOverrideRsp {
  locationCount: number
  productCount: number
}

export interface BranchLocationRsp {
  locationId: string
  name: string
  code: string
}

export interface BranchProductPageReq {
  locationId: string
  pageNo: number
  pageSize: number
  keyword?: string
}

export interface BranchProductListRsp {
  id: string
  hqProductId: string
  locationId: string
  title: string
  mainImageUrl: string | null
  categoryName: string
  minPrice: number
  maxPrice: number
  hqMinPrice: number
  hqMaxPrice: number
  status: ProductStatus
  hqStatus: ProductStatus
  onSale: boolean
  overriddenFields: string[]
  syncStatus: SyncStatus
  updatedAt: string
}

export interface BranchProductSkuRsp {
  id: string
  hqSkuId: string
  specText: string
  price: number
  hqPrice: number
  originalPrice: number
  status: SkuStatus
  priceOverridden: boolean
}

export interface BranchProductRsp {
  id: string
  hqProductId: string
  locationId: string
  categoryName: string
  fulfillmentType: FulfillmentType
  title: string
  hqTitle: string
  mainImageKey: string
  mainImageUrl: string | null
  hqMainImageUrl: string | null
  detailHtml: string
  hqDetailHtml: string
  presaleLeadMinutes: number
  hqPresaleLeadMinutes: number
  status: ProductStatus
  hqStatus: ProductStatus
  skus: BranchProductSkuRsp[]
  editableFields: string[]
  overriddenFields: string[]
  syncStatus: SyncStatus
  syncedVersion: number
  hqVersion: number
}

export interface BranchProductSkuReq {
  hqSkuId: string
  price: number
}

export interface BranchProductUpdateReq {
  title?: string
  mainImageKey?: string
  detailHtml?: string
  presaleLeadMinutes?: number
  status?: ProductStatus
  skus?: BranchProductSkuReq[]
}
