import { ref } from 'vue'
import type { MeContext } from '@/types/staff'

/**
 * 店员移动核销端独立 token 存储 key。
 * 严格与 C 端顾客 token（chainstore.customer.token）隔离，绝不混用或互相覆盖。
 */
export const STAFF_TOKEN_STORAGE_KEY = 'chainstore.staff.token'

function readStorage(): string | null {
  return typeof localStorage === 'undefined' ? null : localStorage.getItem(STAFF_TOKEN_STORAGE_KEY)
}

const staffToken = ref<string | null>(readStorage())
const staffContext = ref<MeContext | null>(null)

export function getStaffToken(): string | null {
  return staffToken.value
}

export function setStaffToken(value: string): void {
  staffToken.value = value
  if (typeof localStorage !== 'undefined') {
    localStorage.setItem(STAFF_TOKEN_STORAGE_KEY, value)
  }
}

export function clearStaffToken(): void {
  staffToken.value = null
  staffContext.value = null
  if (typeof localStorage !== 'undefined') {
    localStorage.removeItem(STAFF_TOKEN_STORAGE_KEY)
  }
}

/** 店员端是否已登录（响应式）。 */
export function isStaffLoggedIn(): boolean {
  return staffToken.value !== null
}

export function getCachedStaffContext(): MeContext | null {
  return staffContext.value
}

export function setCachedStaffContext(ctx: MeContext | null): void {
  staffContext.value = ctx
}
