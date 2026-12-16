import { mallHttp, platformMallHttp } from './index'

/*
 * 顾客登录、资料、收货地址、行政区划接口（issue #2）。
 * 类型暂时手写：按 OpenAPI 生成类型的脚本加入后，换成生成的类型。
 */

export type SmsScene = 'LOGIN'

export interface Customer {
  id: string
  /** 脱敏手机号：138****8000 */
  phone: string
  nickname: string
  avatarKey: string | null
}

export interface LoginResult {
  token: string
  customer: Customer
}

export interface Address {
  id: string
  receiverName: string
  receiverPhone: string
  provinceCode: string
  provinceName: string | null
  cityCode: string
  cityName: string | null
  districtCode: string | null
  districtName: string | null
  detail: string
  isDefault: boolean
}

export interface AddressInput {
  receiverName: string
  receiverPhone: string
  provinceCode: string
  cityCode: string
  /** 不设区的市为 null */
  districtCode: string | null
  detail: string
  isDefault: boolean
}

export interface Region {
  code: string
  name: string
  level: number
  /** 没有下级 */
  leaf: boolean
}

/** 业务错误码（docs/api 的 12xxxx：账号权限模块）。 */
export const AuthErrorCode = {
  SMS_CODE_TOO_FREQUENT: 122001,
  SMS_CODE_DAILY_LIMIT: 122002,
  SMS_CODE_IP_LIMIT: 122003,
  SMS_CODE_INVALID: 122004,
} as const

export function customerApi(shopCode: string) {
  const http = mallHttp(shopCode)
  return {
    /** 表单里就地展示错误，所以不自动 toast。 */
    sendSmsCode: (phone: string, scene: SmsScene = 'LOGIN') =>
      http.post<{ retryAfterSeconds: number }>('/auth/sms-code', { phone, scene }, { silent: true }),
    loginBySms: (phone: string, code: string) =>
      http.post<LoginResult>('/auth/login-by-sms', { phone, code }, { silent: true }),
    me: () => http.get<Customer>('/me'),
    updateMe: (nickname: string, avatarKey: string | null) => http.put<Customer>('/me', { nickname, avatarKey }),
    addresses: (signal?: AbortSignal) => http.get<Address[]>('/addresses', { signal, silent: !!signal }),
    createAddress: (input: AddressInput) => http.post<Address>('/addresses', input),
    updateAddress: (id: string, input: AddressInput) => http.put<Address>(`/addresses/${id}`, input),
    deleteAddress: (id: string) => http.delete<null>(`/addresses/${id}`),
    setDefaultAddress: (id: string) => http.patch<Address>(`/addresses/${id}/default`),
  }
}

/** 行政区划是平台通用数据，路径里没有 shopCode。不传 parentCode 返回省。 */
export function fetchRegions(parentCode?: string): Promise<Region[]> {
  return platformMallHttp().get<Region[]>('/regions', { params: parentCode ? { parentCode } : undefined })
}
