// 我在当前店铺的会员信息与积分明细（F8）接口类型。会员按商户隔离，不同店铺的积分互不相通。

export type PointsBizType = 'EARN' | 'USE' | 'USE_RETURN' | 'EARN_REVOKE' | 'ADJUST'

export interface MallMemberRsp {
  id: string
  pointsBalance: number
  /** 累计实付（分） */
  totalPaidAmount: number
  orderCount: number
  joinedAt: string
}

export interface MallPointsLedgerRsp {
  id: string
  changePoints: number
  balanceAfter: number
  bizType: PointsBizType
  /** 只有商户手动调整时有 */
  remark: string | null
  createdAt: string
}
