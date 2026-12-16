import { showFailToast } from 'vant'
import router from '@/router'
import { createHttp, type Http } from './http'
import { clearStaffToken, getStaffToken } from './staffSession'

let instance: Http | undefined

/**
 * 店员移动核销专用 HTTP 客户端（/api/merchant/v1）。
 * 仅携带店员独立 token，401 时仅清理店员登录态并跳回店员登录页，绝不影响顾客登录态。
 */
export function staffHttp(): Http {
  if (!instance) {
    instance = createHttp({
      baseURL: '/api/merchant/v1',
      getToken: getStaffToken,
      onUnauthorized: () => {
        clearStaffToken()
        const current = router.currentRoute?.value
        if (current && current.name !== 'staff-login') {
          const shopCode = typeof current.params?.shopCode === 'string' && current.params.shopCode ? current.params.shopCode : 'demo'
          void router.replace({
            name: 'staff-login',
            params: { shopCode },
            query: { redirect: current.fullPath },
          })
        }
      },
      toast: (message) => showFailToast(message),
    })
  }
  return instance
}
