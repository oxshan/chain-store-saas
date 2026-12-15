import { platformHttp } from './index'
import type { PageResult } from './http'

// 平台后台接口（/api/platform/v1）。类型按后端 OpenAPI 的 platform 分组手写，生成脚本加入后替换。
// 约定：ID 是字符串；时间是 ISO 8601 带时区的字符串。

export type EnableStatus = 'ACTIVE' | 'DISABLED'
export type BusinessMode = 'SINGLE' | 'CHAIN'
export type InventoryMode = 'SHARED' | 'PER_STORE'
export type ApplicationStatus = 'PENDING' | 'APPROVED' | 'REJECTED'
export type MerchantStatus = 'ACTIVE' | 'SUSPENDED'

export interface PageParams {
  pageNo?: number
  pageSize?: number
  sort?: string
}

export interface AdminView {
  id: string
  username: string
  name: string
}

export interface LoginResult {
  token: string
  expiresAt: string
  admin: AdminView
}

export interface Plan {
  id: string
  name: string
  maxStores: number
  maxProducts: number
  status: EnableStatus
  merchantCount: number
  createdAt: string
}

export interface PlanInput {
  name: string
  maxStores: number
  maxProducts: number
  status?: EnableStatus
}

export interface ApplicationListItem {
  id: string
  companyName: string
  licenseNo: string
  shopName: string
  businessMode: BusinessMode
  contactName: string
  contactPhone: string
  status: ApplicationStatus
  submittedAt: string
  reviewedAt: string | null
}

export interface ApplicationDetail extends ApplicationListItem {
  licenseFileUrl: string | null
  rejectReason: string | null
  reviewedBy: string | null
  reviewedByName: string | null
  merchantId: string | null
  shopCode: string | null
}

export interface ApproveResult {
  merchantId: string
  shopCode: string
}

export interface MerchantListItem {
  id: string
  name: string
  shopCode: string
  businessMode: BusinessMode
  inventoryMode: InventoryMode
  planId: string | null
  planName: string | null
  planExpireAt: string | null
  planExpired: boolean
  status: MerchantStatus
  createdAt: string
}

export interface AuditLog {
  id: string
  actorType: 'PLATFORM' | 'STAFF' | 'CUSTOMER' | 'SYSTEM'
  actorId: string | null
  actorName: string | null
  action: string
  detail: string | null
  createdAt: string
}

export interface MerchantDetail extends MerchantListItem {
  inventoryModeLocked: boolean
  expressEnabled: boolean
  pickupEnabled: boolean
  maxStores: number | null
  maxProducts: number | null
  wxSubMchid: string | null
  applicationId: string | null
  usage: { locationCount: number | null; productCount: number | null }
  auditLogs: AuditLog[]
}

export interface PlanAssignment {
  planId: string
  planExpireAt: string
}

export const platformApi = {
  login: (username: string, password: string) =>
    platformHttp.post<LoginResult>('/auth/login', { username, password }, { silent: true }),

  plans: (params: PageParams & { status?: EnableStatus } = {}) => platformHttp.get<PageResult<Plan>>('/plans', { params }),
  createPlan: (input: PlanInput) => platformHttp.post<Plan>('/plans', input),
  updatePlan: (id: string, input: PlanInput) => platformHttp.put<Plan>(`/plans/${id}`, input),
  changePlanStatus: (id: string, status: EnableStatus) => platformHttp.patch<Plan>(`/plans/${id}/status`, { status }),

  applications: (params: PageParams & { status?: ApplicationStatus; businessMode?: BusinessMode; keyword?: string }) =>
    platformHttp.get<PageResult<ApplicationListItem>>('/merchant-applications', { params }),
  application: (id: string) => platformHttp.get<ApplicationDetail>(`/merchant-applications/${id}`),
  approve: (id: string, assignment: PlanAssignment) =>
    platformHttp.post<ApproveResult>(`/merchant-applications/${id}/approve`, assignment),
  reject: (id: string, reason: string) => platformHttp.post<null>(`/merchant-applications/${id}/reject`, { reason }),

  merchants: (params: PageParams & { status?: MerchantStatus; planId?: string; keyword?: string }) =>
    platformHttp.get<PageResult<MerchantListItem>>('/merchants', { params }),
  merchant: (id: string) => platformHttp.get<MerchantDetail>(`/merchants/${id}`),
  suspend: (id: string, reason: string) => platformHttp.post<MerchantDetail>(`/merchants/${id}/suspend`, { reason }),
  resume: (id: string) => platformHttp.post<MerchantDetail>(`/merchants/${id}/resume`),
  changeMerchantPlan: (id: string, assignment: PlanAssignment) =>
    platformHttp.put<MerchantDetail>(`/merchants/${id}/plan`, assignment),
}
