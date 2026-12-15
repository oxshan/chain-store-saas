import type { RouteLocationNormalized } from 'vue-router'
import { describe, expect, it, vi } from 'vitest'
import { ApiError } from '@/api/http'
import { createShopGate } from './shopGate'

const route = (name: string, shopCode?: string) =>
  ({ name, params: shopCode ? { shopCode } : {} }) as unknown as RouteLocationNormalized
const apiError = (code: number) => new ApiError(code, 'x', 200, null, null)

describe('店铺可用性守卫', () => {
  it('正常营业的店铺放行，并在一分钟内不重复请求', async () => {
    let now = 1_000
    const fetchShop = vi.fn().mockResolvedValue({})
    const guard = createShopGate(fetchShop, () => now)

    expect(await guard(route('shop-home', 'abcd2345'))).toBe(true)
    expect(await guard(route('login', 'abcd2345'))).toBe(true)
    expect(fetchShop).toHaveBeenCalledTimes(1)

    now += 60_001
    expect(await guard(route('shop-home', 'abcd2345'))).toBe(true)
    expect(fetchShop).toHaveBeenCalledTimes(2)
  })

  it('已停用或套餐到期的店铺跳到「暂停营业」', async () => {
    const guard = createShopGate(vi.fn().mockRejectedValue(apiError(111001)))

    expect(await guard(route('shop-home', 'abcd2345'))).toEqual({
      name: 'shop-unavailable',
      params: { shopCode: 'abcd2345' },
      query: { reason: 'closed' },
      replace: true,
    })
  })

  it('刚被停用的店铺不会因为缓存继续放行超过一分钟，恢复后立即可进', async () => {
    let now = 0
    const fetchShop = vi.fn().mockResolvedValueOnce({}).mockRejectedValueOnce(apiError(111001)).mockResolvedValueOnce({})
    const guard = createShopGate(fetchShop, () => now)

    expect(await guard(route('shop-home', 's1'))).toBe(true)
    now += 60_001
    expect(await guard(route('shop-home', 's1'))).toMatchObject({ query: { reason: 'closed' } })
    // 停用状态不缓存：恢复后下一次进入就放行
    expect(await guard(route('shop-home', 's1'))).toBe(true)
  })

  it('不存在的店铺跳到「店铺不存在」', async () => {
    const guard = createShopGate(vi.fn().mockRejectedValue(apiError(113001)))

    expect(await guard(route('shop-home', 'nope'))).toMatchObject({ name: 'shop-unavailable', query: { reason: 'not-found' } })
  })

  it('各店铺互不影响', async () => {
    const fetchShop = vi.fn((shopCode: string) => (shopCode === 'bad' ? Promise.reject(apiError(111001)) : Promise.resolve({})))
    const guard = createShopGate(fetchShop)

    expect(await guard(route('shop-home', 'good'))).toBe(true)
    expect(await guard(route('shop-home', 'bad'))).toMatchObject({ query: { reason: 'closed' } })
    expect(await guard(route('shop-home', 'good'))).toBe(true)
  })

  it('网络错误等其他情况放行，交给页面自己的请求去提示', async () => {
    const guard = createShopGate(vi.fn().mockRejectedValue(new ApiError(-1, '网络异常', 502, null, null)))

    expect(await guard(route('shop-home', 'abcd2345'))).toBe(true)
  })

  it('未完成开店初始化的店铺跳到「店铺筹备中」，且不缓存，完成后立即放行', async () => {
    const fetchShop = vi
      .fn()
      .mockResolvedValueOnce({ setupCompleted: false })
      .mockResolvedValueOnce({ setupCompleted: true })
    const guard = createShopGate(fetchShop)

    expect(await guard(route('shop-home', 'prep01'))).toEqual({
      name: 'shop-preparing',
      params: { shopCode: 'prep01' },
      replace: true,
    })
    expect(await guard(route('shop-home', 'prep01'))).toBe(true)
    expect(fetchShop).toHaveBeenCalledTimes(2)
  })

  it('不带 shopCode 的页面和提示页本身不检查', async () => {
    const fetchShop = vi.fn().mockRejectedValue(apiError(111001))
    const guard = createShopGate(fetchShop)

    expect(await guard(route('apply'))).toBe(true)
    expect(await guard(route('shop-unavailable', 'abcd2345'))).toBe(true)
    expect(await guard(route('shop-preparing', 'abcd2345'))).toBe(true)
    expect(fetchShop).not.toHaveBeenCalled()
  })
})
