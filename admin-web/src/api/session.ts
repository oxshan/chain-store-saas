/** 后台有两个入口：平台后台、商户后台。各自一套 token，互不通用。 */
export type Portal = 'platform' | 'merchant'

const key = (portal: Portal) => `chainstore.${portal}.token`

export function getToken(portal: Portal): string | null {
  return localStorage.getItem(key(portal))
}

export function setToken(portal: Portal, token: string): void {
  localStorage.setItem(key(portal), token)
}

export function clearToken(portal: Portal): void {
  localStorage.removeItem(key(portal))
}

// 平台管理员的展示信息（登录时保存，只用于页面右上角显示）
const ADMIN_NAME_KEY = 'chainstore.platform.admin-name'

export function getAdminName(): string {
  return localStorage.getItem(ADMIN_NAME_KEY) ?? ''
}

export function setAdminName(name: string): void {
  localStorage.setItem(ADMIN_NAME_KEY, name)
}

export function clearAdminName(): void {
  localStorage.removeItem(ADMIN_NAME_KEY)
}
