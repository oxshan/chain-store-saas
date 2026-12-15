import { merchantHttp } from './index'
import type { PageResult } from './http'
import type {
  EnableStatus,
  LoginResult,
  MeContext,
  MerchantOption,
  MerchantSession,
  StaffForm,
  StaffItem,
  StaffQuery,
  StaffRole,
} from '@/types/merchantAuth'

// 商户后台登录、当前上下文、员工管理（F2，/api/merchant/v1）。类型见 types/merchantAuth.ts。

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
