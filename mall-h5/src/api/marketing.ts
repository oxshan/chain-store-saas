import type { MallCouponTemplateRsp, MallMemberCouponRsp, MemberCouponTab } from '@/types/marketing'
import type { CursorPageResult } from './index'
import { mallHttp } from './index'

// C 端领券中心与我的优惠券（F9）：/api/mall/v1/{shopCode}/...
export function marketingApi(shopCode: string) {
  const http = mallHttp(shopCode)
  return {
    listCoupons: () => http.get<MallCouponTemplateRsp[]>('/coupons'),
    claimCoupon: (templateId: string) =>
      http.post<MallMemberCouponRsp>(`/coupons/${templateId}/claim`, undefined, { idempotent: true }),
    myCoupons: (status: MemberCouponTab, cursor: string | null, pageSize = 20) =>
      http.get<CursorPageResult<MallMemberCouponRsp>>('/me/coupons', {
        params: { status, cursor: cursor ?? undefined, pageSize },
      }),
  }
}
