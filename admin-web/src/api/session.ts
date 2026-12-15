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
