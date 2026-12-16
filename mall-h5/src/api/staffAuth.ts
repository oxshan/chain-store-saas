import type {
  MeContext,
  MerchantSession,
  StaffLoginRsp,
  StaffSmsCodeRsp,
} from '@/types/staff'
import { staffHttp } from './staffHttp'

/** 店员手机号 + 密码登录（POST /api/merchant/v1/auth/login）。 */
export function staffPasswordLogin(phone: string, password: string): Promise<StaffLoginRsp> {
  return staffHttp().post<StaffLoginRsp>('/auth/login', { phone, password }, { silent: true })
}

/** 获取店员登录短信验证码（POST /api/merchant/v1/auth/sms-code）。 */
export function staffSendSmsCode(phone: string): Promise<StaffSmsCodeRsp> {
  return staffHttp().post<StaffSmsCodeRsp>('/auth/sms-code', { phone }, { silent: true })
}

/** 店员手机号 + 短信验证码登录（POST /api/merchant/v1/auth/login-by-sms）。 */
export function staffSmsLogin(phone: string, code: string): Promise<StaffLoginRsp> {
  return staffHttp().post<StaffLoginRsp>('/auth/login-by-sms', { phone, code }, { silent: true })
}

/** 多商户账号凭 ticket 选择目标商户（POST /api/merchant/v1/auth/select-merchant）。 */
export function staffSelectMerchant(ticket: string, merchantId: string): Promise<MerchantSession> {
  return staffHttp().post<MerchantSession>('/auth/select-merchant', { ticket, merchantId }, { silent: true })
}

/** 获取当前员工上下文（商户、角色、可访问门店、权限点）。 */
export function staffGetMeContext(signal?: AbortSignal): Promise<MeContext> {
  return staffHttp().get<MeContext>('/me/context', { signal, silent: true })
}

/** 退出登录（POST /api/merchant/v1/auth/logout）。 */
export function staffLogout(): Promise<void> {
  return staffHttp().post<void>('/auth/logout', undefined, { silent: true })
}
