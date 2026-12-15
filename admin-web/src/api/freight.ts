import { commonHttp, merchantHttp, type PageResult } from './index'

/** 计费方式：按件 / 按重量（克）。 */
export type FreightChargeType = 'BY_PIECE' | 'BY_WEIGHT'

/** 运费规则（金额单位分；单位按件为件、按重量为克）。 */
export interface FreightRuleRequest {
  regionCodes: string[]
  isDefault: boolean
  firstUnit: number | null
  firstFeeAmount: number | null
  additionalUnit: number | null
  additionalFeeAmount: number | null
  deliverable: boolean
}

export interface FreightTemplateRequest {
  name: string
  chargeType: FreightChargeType
  freeThresholdAmount: number
  rules: FreightRuleRequest[]
}

export interface FreightRuleView {
  regionCodes: string[]
  regionNames: string[]
  isDefault: boolean
  firstUnit: number
  firstFeeAmount: number
  additionalUnit: number
  additionalFeeAmount: number
  deliverable: boolean
}

export interface FreightTemplateView {
  id: string
  name: string
  chargeType: FreightChargeType
  freeThresholdAmount: number
  rules: FreightRuleView[]
  createdAt: string
  updatedAt: string
}

export interface FreightTemplateSummary {
  id: string
  name: string
  chargeType: FreightChargeType
  freeThresholdAmount: number
  regionRuleCount: number
  undeliverableProvinceCount: number
  updatedAt: string
}

export interface FreightPreviewRequest {
  templateId?: string
  template?: FreightTemplateRequest
  provinceCode: string
  quantity: number
  weightGrams?: number
  goodsAmount?: number
}

export interface FreightPreviewView {
  deliverable: boolean
  freeShipping: boolean
  freightAmount: number
  matchedRule: 'DEFAULT' | 'REGION' | null
  provinceName: string
}

export interface RegionView {
  code: string
  name: string
  level: number
  leaf: boolean
}

const BASE = '/freight-templates'

export const freightApi = {
  list: (pageSize = 100) => merchantHttp.get<PageResult<FreightTemplateSummary>>(BASE, { params: { pageNo: 1, pageSize } }),
  get: (id: string) => merchantHttp.get<FreightTemplateView>(`${BASE}/${id}`),
  create: (body: FreightTemplateRequest) => merchantHttp.post<FreightTemplateView>(BASE, body, { silent: true }),
  update: (id: string, body: FreightTemplateRequest) => merchantHttp.put<FreightTemplateView>(`${BASE}/${id}`, body, { silent: true }),
  remove: (id: string) => merchantHttp.delete<void>(`${BASE}/${id}`),
  preview: (body: FreightPreviewRequest) => merchantHttp.post<FreightPreviewView>(`${BASE}/preview`, body, { silent: true }),
}

/** 全部省份（平台通用数据）。 */
export const listProvinces = () => commonHttp.get<RegionView[]>('/regions')
