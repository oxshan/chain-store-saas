import type { CursorPageResult } from './index'
import { mallHttp } from './index'

// 我在当前店铺的会员信息与积分明细（F8）。会员按商户隔离，不同店铺的积分互不相通。

export type PointsBizType = 'EARN' | 'USE' | 'USE_RETURN' | 'EARN_REVOKE' | 'ADJUST'

export interface MyMember {
  id: string
  pointsBalance: number
  /** 累计实付（分） */
  totalPaidAmount: number
  orderCount: number
  joinedAt: string
}

export interface MyLedgerEntry {
  id: string
  changePoints: number
  balanceAfter: number
  bizType: PointsBizType
  /** 只有商户手动调整时有 */
  remark: string | null
  createdAt: string
}

export function memberApi(shopCode: string) {
  const http = mallHttp(shopCode)
  return {
    /** 还不是本店会员时返回 null。 */
    member: () => http.get<MyMember | null>('/me/member'),
    ledger: (cursor: string | null, pageSize = 20) =>
      http.get<CursorPageResult<MyLedgerEntry>>('/me/points-ledger', { params: { cursor: cursor ?? undefined, pageSize } }),
  }
}
