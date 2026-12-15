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

export { ApiError } from './http'
export type { CursorPageResult, PageResult, ValidationErrors } from './http'
