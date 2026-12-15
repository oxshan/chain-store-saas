export type BannerLinkType = 'PRODUCT' | 'CATEGORY' | 'URL' | 'NONE'

export interface BannerLink {
  type: BannerLinkType
  id?: string | null
  url?: string | null
}

export interface HomeBanner {
  imageKey: string
  title?: string | null
  subtitle?: string | null
  link: BannerLink
}

export interface HomeCategoryEntry {
  categoryId: string
  name?: string | null
  iconKey?: string | null
}

export interface HomeProductGroup {
  title: string
  hqProductIds: string[]
}

export interface HomeConfig {
  banners: HomeBanner[]
  categoryEntries: HomeCategoryEntry[]
  notice: string | null
  productGroups: HomeProductGroup[]
  publishedAt: string | null
}

export interface HomeConfigSaveRequest {
  banners: HomeBanner[]
  categoryEntries: HomeCategoryEntry[]
  notice: string | null
  productGroups: HomeProductGroup[]
}

export interface DecorationImageUploadResponse {
  key: string
  url: string
  contentType: string
  contentLength: number
  expiresInSeconds: number
}
