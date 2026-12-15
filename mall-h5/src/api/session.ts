import { ref } from 'vue'

/** 顾客账号是平台级的（PRD R8）：一个 token 在所有店铺通用。 */
const KEY = 'chainstore.customer.token'

function read(): string | null {
  // 单元测试（node 环境）里没有 localStorage
  return typeof localStorage === 'undefined' ? null : localStorage.getItem(KEY)
}

const token = ref<string | null>(read())

export function getToken(): string | null {
  return token.value
}

export function setToken(value: string): void {
  token.value = value
  localStorage.setItem(KEY, value)
}

export function clearToken(): void {
  token.value = null
  if (typeof localStorage !== 'undefined') {
    localStorage.removeItem(KEY)
  }
}

/** 是否已登录（响应式）。 */
export function isLoggedIn(): boolean {
  return token.value !== null
}
