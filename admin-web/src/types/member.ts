// 会员与积分（F8）接口类型：/api/merchant/v1/members

export type PointsBizType = 'EARN' | 'USE' | 'USE_RETURN' | 'EARN_REVOKE' | 'ADJUST'

export interface MemberRsp {
  id: string
  customerId: string
  nickname: string | null
  /** 脱敏手机号 */
  phone: string | null
  pointsBalance: number
  /** 累计实付（分） */
  totalPaidAmount: number
  orderCount: number
  joinedAt: string
  lastOrderAt: string | null
}

export interface PointsLedgerRsp {
  id: string
  memberId: string
  changePoints: number
  balanceAfter: number
  bizType: PointsBizType
  bizNo: string
  remark: string | null
  operatorId: string | null
  createdAt: string
}

export interface MemberPageReq {
  pageNo: number
  pageSize: number
  /** 完整手机号或后四位 */
  phone?: string
  /** 入会日期（含），YYYY-MM-DD */
  joinedFrom?: string
  joinedTo?: string
}

export interface PointsAdjustReq {
  /** 正数增加、负数扣减 */
  points: number
  remark: string
}
