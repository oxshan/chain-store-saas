import { merchantHttp } from './index'
import type { PageResult } from './http'

// 商户后台登录、当前上下文、员工管理（F2，/api/merchant/v1）。类型按后端 OpenAPI 手写，生成脚本加入后替换。

export type StaffRole = 'OWNER' | 'ADMIN' | 'STORE_MANAGER' | 'CLERK'
export type EnableStatus = 'ACTIVE' | 'DISABLED'

export const ROLE_LABELS: Record<StaffRole, string> = {
  OWNER: '老板',
  ADMIN: '管理员',
  STORE_MANAGER: '店长',
  CLERK: '店员',
}

export interface MerchantOption {
  merchantId: string
  shopCode: string
  name: string
  role: StaffRole
  selectable: boolean
  reason: string | null
  planExpired: boolean
}

export interface MerchantSession {
  token: string
  expiresAt: string
  merchantId: string
  role: StaffRole
  passwordSet: boolean
}

export interface LoginResult {
  ticket: string | null
  passwordSet: boolean
  merchants: MerchantOption[]
  session: MerchantSession | null
}

export interface StoreView {
  id: string
  name: string
  code: string
  type: 'STORE' | 'WAREHOUSE'
  status: EnableStatus
}

export interface MeContext {
  merchant: {
    id: string
    shopCode: string
    name: string
    businessMode: 'SINGLE' | 'CHAIN'
    inventoryMode: 'SHARED' | 'PER_STORE' | null
    status: 'ACTIVE' | 'SUSPENDED'
    planExpireAt: string | null
    planExpired: boolean
  }
  staff: { id: string; name: string; phone: string; role: StaffRole }
  passwordSet: boolean
  allLocations: boolean
  stores: StoreView[]
  permissions: string[]
}

export interface StaffItem {
  id: string
  name: string
  phone: string
  role: StaffRole
  allLocations: boolean
  stores: StoreView[]
  status: EnableStatus
  passwordSet: boolean
  editable: boolean
  createdAt: string
}

export interface StaffQuery {
  pageNo: number
  pageSize: number
  keyword?: string
  role?: StaffRole
  status?: EnableStatus
  storeId?: string
}

export interface StaffForm {
  phone: string
  name: string | null
  role: StaffRole
  storeIds: string[]
}

const silent = { silent: true }

export const merchantAuthApi = {
  login: (phone: string, password: string) => merchantHttp.post<LoginResult>('/auth/login', { phone, password }, silent),
  sendCode: (phone: string) => merchantHttp.post<{ retryAfterSeconds: number }>('/auth/sms-code', { phone }, silent),
  loginBySms: (phone: string, code: string) => merchantHttp.post<LoginResult>('/auth/login-by-sms', { phone, code }, silent),
  selectMerchant: (ticket: string, merchantId: string) =>
    merchantHttp.post<MerchantSession>('/auth/select-merchant', { ticket, merchantId }, silent),
  merchants: () => merchantHttp.get<MerchantOption[]>('/auth/merchants'),
  switchMerchant: (merchantId: string) => merchantHttp.post<MerchantSession>('/auth/switch-merchant', { merchantId }),
  refresh: () => merchantHttp.post<MerchantSession>('/auth/refresh'),
  logout: () => merchantHttp.post<null>('/auth/logout', undefined, silent),
  context: () => merchantHttp.get<MeContext>('/me/context'),
  changePassword: (newPassword: string, oldPassword: string | null) =>
    merchantHttp.put<MerchantSession>('/me/password', { oldPassword, newPassword }, silent),
}

export const staffApi = {
  list: (query: StaffQuery) => merchantHttp.get<PageResult<StaffItem>>('/staff', { params: query }),
  create: (form: StaffForm) => merchantHttp.post<StaffItem>('/staff', form, silent),
  update: (id: string, role: StaffRole, storeIds: string[]) => merchantHttp.put<StaffItem>(`/staff/${id}`, { role, storeIds }, silent),
  setStatus: (id: string, status: EnableStatus) => merchantHttp.patch<StaffItem>(`/staff/${id}/status`, { status }),
}
