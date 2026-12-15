import type { MerchantOption } from '@/types/merchantAuth'

// 登录第一步拿到的选择凭证和商户列表，只在当前标签页里暂存（sessionStorage），选完商户即清除。
const KEY = 'chainstore.merchant.login-ticket'

export interface PendingLogin {
  ticket: string
  passwordSet: boolean
  merchants: MerchantOption[]
}

export function savePendingLogin(pending: PendingLogin): void {
  sessionStorage.setItem(KEY, JSON.stringify(pending))
}

export function getPendingLogin(): PendingLogin | null {
  const raw = sessionStorage.getItem(KEY)
  if (!raw) {
    return null
  }
  try {
    return JSON.parse(raw) as PendingLogin
  } catch {
    return null
  }
}

export function clearPendingLogin(): void {
  sessionStorage.removeItem(KEY)
}

/** 登录后跳转：只接受站内的商户后台路径，避免被带参数的链接跳到别的站点。 */
export function safeMerchantRedirect(redirect: unknown): string {
  return typeof redirect === 'string' && redirect.startsWith('/merchant') && !redirect.startsWith('/merchant/login') ? redirect : '/merchant'
}
