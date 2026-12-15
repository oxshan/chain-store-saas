import type {
  CouponTemplatePageReq,
  CouponTemplateRsp,
  CouponTemplateSaveReq,
  FullReductionPageReq,
  FullReductionRsp,
  FullReductionSaveReq,
} from '@/types/marketing'
import { merchantHttp, type PageResult } from './index'

// 营销管理（F9）：/api/merchant/v1/coupons、/api/merchant/v1/full-reductions。店长只读（marketing:view），老板 / 管理员可编辑（marketing:edit）。
const COUPONS_BASE = '/coupons'
const FULL_REDUCTIONS_BASE = '/full-reductions'

export const marketingApi = {
  listCoupons: (query: CouponTemplatePageReq) =>
    merchantHttp.get<PageResult<CouponTemplateRsp>>(COUPONS_BASE, { params: query }),
  getCoupon: (id: string) => merchantHttp.get<CouponTemplateRsp>(`${COUPONS_BASE}/${id}`),
  createCoupon: (body: CouponTemplateSaveReq) =>
    merchantHttp.post<CouponTemplateRsp>(COUPONS_BASE, body, { silent: true }),
  updateCoupon: (id: string, body: CouponTemplateSaveReq) =>
    merchantHttp.put<CouponTemplateRsp>(`${COUPONS_BASE}/${id}`, body, { silent: true }),
  stopCoupon: (id: string) => merchantHttp.post<CouponTemplateRsp>(`${COUPONS_BASE}/${id}/stop`),

  listFullReductions: (query: FullReductionPageReq) =>
    merchantHttp.get<PageResult<FullReductionRsp>>(FULL_REDUCTIONS_BASE, { params: query }),
  getFullReduction: (id: string) => merchantHttp.get<FullReductionRsp>(`${FULL_REDUCTIONS_BASE}/${id}`),
  createFullReduction: (body: FullReductionSaveReq) =>
    merchantHttp.post<FullReductionRsp>(FULL_REDUCTIONS_BASE, body, { silent: true }),
  updateFullReduction: (id: string, body: FullReductionSaveReq) =>
    merchantHttp.put<FullReductionRsp>(`${FULL_REDUCTIONS_BASE}/${id}`, body, { silent: true }),
  stopFullReduction: (id: string) => merchantHttp.post<FullReductionRsp>(`${FULL_REDUCTIONS_BASE}/${id}/stop`),
}
