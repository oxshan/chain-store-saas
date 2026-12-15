/** 顾客账号是平台级的（PRD R8）：一个 token 在所有店铺通用。 */
const KEY = 'chainstore.customer.token'

export function getToken(): string | null {
  return localStorage.getItem(KEY)
}

export function setToken(token: string): void {
  localStorage.setItem(KEY, token)
}

export function clearToken(): void {
  localStorage.removeItem(KEY)
}
