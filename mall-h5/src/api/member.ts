import type { MallMemberRsp, MallPointsLedgerRsp } from '@/types/member'
import type { CursorPageResult } from './index'
import { mallHttp } from './index'

// 我在当前店铺的会员信息与积分明细（F8）：/api/mall/v1/{shopCode}/me/...

export function memberApi(shopCode: string) {
  const http = mallHttp(shopCode)
  return {
    /** 还不是本店会员时返回 null。 */
    member: () => http.get<MallMemberRsp | null>('/me/member'),
    ledger: (cursor: string | null, pageSize = 20) =>
      http.get<CursorPageResult<MallPointsLedgerRsp>>('/me/points-ledger', { params: { cursor: cursor ?? undefined, pageSize } }),
  }
}
