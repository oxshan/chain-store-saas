import type { MemberPageReq, MemberRsp, PointsAdjustReq, PointsLedgerRsp } from '@/types/member'
import { merchantHttp, type PageResult } from './index'

// 会员与积分（F8）：/api/merchant/v1/members。会员属于商户、跨门店通用；店长只读，调整积分仅老板 / 管理员。

const BASE = '/members'

export const memberApi = {
  list: (query: MemberPageReq) => merchantHttp.get<PageResult<MemberRsp>>(BASE, { params: query }),
  get: (id: string) => merchantHttp.get<MemberRsp>(`${BASE}/${id}`),
  ledger: (id: string, pageNo: number, pageSize = 10) =>
    merchantHttp.get<PageResult<PointsLedgerRsp>>(`${BASE}/${id}/points-ledger`, { params: { pageNo, pageSize } }),
  adjust: (id: string, body: PointsAdjustReq, idempotencyKey: string) =>
    merchantHttp.post<PointsLedgerRsp>(`${BASE}/${id}/points-adjust`, body, { silent: true, idempotent: true, idempotencyKey }),
}
