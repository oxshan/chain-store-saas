import type { RouteLocationNormalized } from 'vue-router'
import { describe, expect, it, vi } from 'vitest'

// 路由表会动态 import 页面组件，这里只测守卫逻辑，不需要真的创建 history
vi.mock('vue-router', async (importOriginal) => {
  const original = await importOriginal<typeof import('vue-router')>()
  return { ...original, createWebHistory: () => original.createMemoryHistory() }
})

const { authGuard, safeRedirect } = await import('./index')

function route(partial: Partial<RouteLocationNormalized>): RouteLocationNormalized {
  return { meta: {}, params: { shopCode: 'demo' }, fullPath: '/s/demo/addresses', ...partial } as RouteLocationNormalized
}

describe('登录守卫', () => {
  it('需要登录的页面未登录时去登录页，并带上回跳地址', () => {
    expect(authGuard(route({ meta: { requiresAuth: true } }), false)).toEqual({
      name: 'login',
      params: { shopCode: 'demo' },
      query: { redirect: '/s/demo/addresses' },
    })
  })

  it('已登录或页面不需要登录时放行', () => {
    expect(authGuard(route({ meta: { requiresAuth: true } }), true)).toBe(true)
    expect(authGuard(route({}), false)).toBe(true)
  })
})

describe('登录后的回跳地址', () => {
  it('只接受本店铺内的站内路径', () => {
    expect(safeRedirect('/s/demo/addresses', 'demo')).toBe('/s/demo/addresses')
    expect(safeRedirect('/s/demo/addresses/new?from=order', 'demo')).toBe('/s/demo/addresses/new?from=order')
    expect(safeRedirect('/s/demo', 'demo')).toBe('/s/demo')
  })

  it('外站、别的店铺、登录页本身或缺失时回到个人中心', () => {
    for (const bad of [
      undefined,
      null,
      '',
      ['/s/demo/me'],
      'https://evil.example/s/demo/me',
      '//evil.example/s/demo',
      '/s/demo2/addresses',
      '/s/other/me',
      '/s/demo/login',
      '/s/demo/login?redirect=/s/demo/login',
      'javascript:alert(1)',
    ]) {
      expect(safeRedirect(bad, 'demo'), String(bad)).toBe('/s/demo/me')
    }
  })
})
