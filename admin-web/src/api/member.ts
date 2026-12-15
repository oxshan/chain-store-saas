import { merchantHttp, type PageResult } from './index'

// 会员与积分（F8）：/api/merchant/v1/members。会员属于商户、跨门店通用；店长只读，调整积分仅老板 / 管理员。

export type PointsBizType = 'EARN' | 'USE' | 'USE_RETURN' | 'EARN_REVOKE' | 'ADJUST'

export interface MemberView {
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

export interface LedgerView {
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

export interface MemberQuery {
  pageNo: number
  pageSize: number
  /** 完整手机号或后四位 */
  phone?: string
  /** 入会日期（含），YYYY-MM-DD */
  joinedFrom?: string
  joinedTo?: string
}

export interface AdjustRequest {
  points: number
  remark: string
}

const BASE = '/members'

export const memberApi = {
  list: (query: MemberQuery) => merchantHttp.get<PageResult<MemberView>>(BASE, { params: query }),
  get: (id: string) => merchantHttp.get<MemberView>(`${BASE}/${id}`),
  ledger: (id: string, pageNo: number, pageSize = 10) =>
    merchantHttp.get<PageResult<LedgerView>>(`${BASE}/${id}/points-ledger`, { params: { pageNo, pageSize } }),
  adjust: (id: string, body: AdjustRequest, idempotencyKey: string) =>
    merchantHttp.post<LedgerView>(`${BASE}/${id}/points-adjust`, body, { silent: true, idempotent: true, idempotencyKey }),
}
