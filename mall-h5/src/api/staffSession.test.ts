import type { RouteLocationNormalized } from 'vue-router'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { clearToken, getToken, isLoggedIn, setToken } from './session'
import {
  clearStaffToken,
  getStaffToken,
  isStaffLoggedIn,
  setStaffToken,
  STAFF_TOKEN_STORAGE_KEY,
} from './staffSession'
import { createShopGate } from '@/router/shopGate'

vi.mock('vue-router', async (importOriginal) => {
  const original = await importOriginal<typeof import('vue-router')>()
  return { ...original, createWebHistory: () => original.createMemoryHistory() }
})

const { authGuard, staffAuthGuard, safeStaffRedirect } = await import('@/router')

function makeStorage() {
  const store = new Map<string, string>()
  return {
    getItem: vi.fn((k: string) => store.get(k) ?? null),
    setItem: vi.fn((k: string, v: string) => {
      store.set(k, v)
    }),
    removeItem: vi.fn((k: string) => {
      store.delete(k)
    }),
    store,
  }
}

describe('店员端与顾客端鉴权隔离', () => {
  let storage: ReturnType<typeof makeStorage>

  beforeEach(() => {
    storage = makeStorage()
    vi.stubGlobal('localStorage', storage)
    clearToken()
    clearStaffToken()
  })

  afterEach(() => {
    clearToken()
    clearStaffToken()
    vi.unstubAllGlobals()
  })

  it('店员 token 与顾客 token 使用独立 storage key，写入与清理互不覆盖', () => {
    setToken('customer-jwt-123')
    setStaffToken('staff-jwt-456')

    expect(getToken()).toBe('customer-jwt-123')
    expect(getStaffToken()).toBe('staff-jwt-456')
    expect(storage.store.get('chainstore.customer.token')).toBe('customer-jwt-123')
    expect(storage.store.get(STAFF_TOKEN_STORAGE_KEY)).toBe('staff-jwt-456')

    // 清理店员 token 不影响顾客登录态
    clearStaffToken()
    expect(isStaffLoggedIn()).toBe(false)
    expect(isLoggedIn()).toBe(true)
    expect(getToken()).toBe('customer-jwt-123')

    // 清理顾客 token 不影响重新设置的店员登录态
    setStaffToken('staff-jwt-789')
    clearToken()
    expect(isLoggedIn()).toBe(false)
    expect(isStaffLoggedIn()).toBe(true)
    expect(getStaffToken()).toBe('staff-jwt-789')
  })

  it('店员路由守卫与顾客路由守卫互相隔离', () => {
    const staffRoute = {
      meta: { isStaff: true, requiresStaffAuth: true },
      params: { shopCode: 'orange-cake' },
      fullPath: '/staff/orange-cake/records',
    } as unknown as RouteLocationNormalized

    // 顾客已登录但店员未登录 -> 拦截跳店员登录页
    expect(authGuard(staffRoute, true)).toBe(true)
    expect(staffAuthGuard(staffRoute, false)).toEqual({
      name: 'staff-login',
      params: { shopCode: 'orange-cake' },
      query: { redirect: '/staff/orange-cake/records' },
    })

    // 店员已登录 -> 放行
    expect(staffAuthGuard(staffRoute, true)).toBe(true)
  })

  it('safeStaffRedirect 仅允许当前店铺的 /staff/{shopCode} 路径', () => {
    expect(safeStaffRedirect('/staff/demo/records', 'demo')).toBe('/staff/demo/records')
    expect(safeStaffRedirect('/staff/demo', 'demo')).toBe('/staff/demo')
    expect(safeStaffRedirect('/staff/demo/login', 'demo')).toBe('/staff/demo')
    expect(safeStaffRedirect('/s/demo/me', 'demo')).toBe('/staff/demo')
    expect(safeStaffRedirect('https://evil.example/staff/demo', 'demo')).toBe('/staff/demo')
  })

  it('shopGate 放行店员端路由，不触发 C 端店铺营业校验', async () => {
    const fetchShop = vi.fn()
    const guard = createShopGate(fetchShop)
    const staffRoute = {
      name: 'staff-home',
      meta: { isStaff: true },
      params: { shopCode: 'orange-cake' },
    } as unknown as RouteLocationNormalized

    expect(await guard(staffRoute)).toBe(true)
    expect(fetchShop).not.toHaveBeenCalled()
  })
})
