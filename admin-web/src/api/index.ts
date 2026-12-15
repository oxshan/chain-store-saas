import { ElMessage } from 'element-plus'
import router from '@/router'
import { createHttp, type Http } from './http'
import { clearToken, getToken, type Portal } from './session'

function portalHttp(portal: Portal): Http {
  return createHttp({
    baseURL: `/api/${portal}/v1`,
    getToken: () => getToken(portal),
    onUnauthorized: () => {
      clearToken(portal)
      const current = router.currentRoute.value
      if (current.name !== `${portal}-login`) {
        void router.replace({ name: `${portal}-login`, query: { redirect: current.fullPath } })
      }
    },
    toast: (message) => ElMessage.error(message),
  })
}

/** 平台后台接口：/api/platform/v1 */
export const platformHttp = portalHttp('platform')
/** 商户后台接口：/api/merchant/v1。merchantId 由后端从 token 解析，前端不传。 */
export const merchantHttp = portalHttp('merchant')

/**
 * 与店铺无关的平台通用数据：/api/mall/v1（行政区划、物流公司），免登录，不带 token。
 * 不要用它调需要 shopCode 的 C 端接口。
 */
export const commonHttp = createHttp({
  baseURL: '/api/mall/v1',
  getToken: () => null,
  onUnauthorized: () => {},
  toast: (message) => ElMessage.error(message),
})

export { ApiError } from './http'
export type { CursorPageResult, PageResult, ValidationErrors } from './http'
