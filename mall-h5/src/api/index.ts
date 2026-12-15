import { showFailToast } from 'vant'
import router from '@/router'
import { createHttp, type Http } from './http'
import { clearToken, getToken } from './session'

const cache = new Map<string, Http>()

/**
 * 某个店铺的 C 端接口：/api/mall/v1/{shopCode}。商户由路径里的 shopCode 决定。
 * 浏览类接口免登录；需要登录的接口返回 401 时跳到该店铺的登录页。
 */
export function mallHttp(shopCode: string): Http {
  let http = cache.get(shopCode)
  if (!http) {
    http = createHttp({
      baseURL: `/api/mall/v1/${encodeURIComponent(shopCode)}`,
      getToken,
      onUnauthorized: () => {
        clearToken()
        const current = router.currentRoute.value
        if (current.name !== 'login') {
          void router.replace({ name: 'login', params: { shopCode }, query: { redirect: current.fullPath } })
        }
      },
      toast: (message) => showFailToast(message),
    })
    cache.set(shopCode, http)
  }
  return http
}

let shared: Http | undefined

/** 与店铺无关的 C 端通用接口：/api/mall/v1（目前只有行政区划）。都是免登录接口。 */
export function platformMallHttp(): Http {
  if (!shared) {
    shared = createHttp({
      baseURL: '/api/mall/v1',
      getToken,
      onUnauthorized: () => clearToken(),
      toast: (message) => showFailToast(message),
    })
  }
  return shared
}

export { ApiError } from './http'
export type { CursorPageResult, PageResult, ValidationErrors } from './http'
