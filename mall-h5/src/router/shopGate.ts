import type { RouteLocationNormalized, RouteLocationRaw } from 'vue-router'
import { ApiError } from '@/api/http'

/** 后端错误码：商户已停用或套餐到期。 */
export const MERCHANT_SUSPENDED = 111001
/** 后端错误码：店铺不存在。 */
export const SHOP_NOT_FOUND = 113001

export type ShopState = 'open' | 'preparing' | 'closed' | 'not-found'

export interface ShopGatePayload {
  setupCompleted?: boolean
}

const OPEN_CACHE_MS = 60_000

/**
 * 进入店铺页面（/s/{shopCode}/...）前确认店铺正常营业：
 * - 未完成开店初始化（setupCompleted === false）的跳到「店铺筹备中」；
 * - 已停用或套餐到期的跳到「店铺暂停营业」；
 * - 不存在的跳到「店铺不存在」。
 * 正常营业的结果缓存一分钟，避免每次切页都请求；筹备中/停用不缓存；网络错误等其他情况放行，由页面自己的请求去提示。
 *
 * @param fetchShop 请求店铺信息接口；出错时抛 ApiError
 */
export function createShopGate(fetchShop: (shopCode: string) => Promise<ShopGatePayload | unknown>, now: () => number = Date.now) {
  const openUntil = new Map<string, number>()

  async function stateOf(shopCode: string): Promise<ShopState> {
    if ((openUntil.get(shopCode) ?? 0) > now()) {
      return 'open'
    }
    try {
      const data = (await fetchShop(shopCode)) as ShopGatePayload | null | undefined
      if (data && data.setupCompleted === false) {
        openUntil.delete(shopCode)
        return 'preparing'
      }
      openUntil.set(shopCode, now() + OPEN_CACHE_MS)
      return 'open'
    } catch (e) {
      if (e instanceof ApiError && e.code === MERCHANT_SUSPENDED) {
        openUntil.delete(shopCode)
        return 'closed'
      }
      if (e instanceof ApiError && e.code === SHOP_NOT_FOUND) {
        return 'not-found'
      }
      return 'open'
    }
  }

  return async function guard(to: RouteLocationNormalized): Promise<true | RouteLocationRaw> {
    if (to.meta?.isStaff) {
      return true
    }
    const shopCode = to.params.shopCode
    if (typeof shopCode !== 'string' || to.name === 'shop-unavailable' || to.name === 'shop-preparing') {
      return true
    }
    const state = await stateOf(shopCode)
    if (state === 'open') {
      return true
    }
    if (state === 'preparing') {
      return { name: 'shop-preparing', params: { shopCode }, replace: true }
    }
    return { name: 'shop-unavailable', params: { shopCode }, query: { reason: state }, replace: true }
  }
}
