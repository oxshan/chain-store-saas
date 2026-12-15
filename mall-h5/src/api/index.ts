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

export { ApiError } from './http'
export type { CursorPageResult, PageResult, ValidationErrors } from './http'
