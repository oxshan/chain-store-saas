import type { PageResult } from '@/api/http'
import type { PickupPreview, PickupRecord, PickupVerifyRsp } from '@/types/staff'
import { staffHttp } from './staffHttp'

export interface PickupRecordsParams {
  pageNo?: number
  pageSize?: number
  locationId?: string
  from?: string
  to?: string
}

/** 按 12 位核销码查询自提订单预览（GET /api/merchant/v1/pickups/{code}）。 */
export function previewPickupCode(code: string, signal?: AbortSignal): Promise<PickupPreview> {
  return staffHttp().get<PickupPreview>(`/pickups/${encodeURIComponent(code)}`, {
    signal,
    silent: true,
  })
}

/** 确认核销自提码（POST /api/merchant/v1/pickups/verify，带 Idempotency-Key）。 */
export function verifyPickupCode(code: string, idempotencyKey?: string): Promise<PickupVerifyRsp> {
  return staffHttp().post<PickupVerifyRsp>(
    '/pickups/verify',
    { code },
    {
      idempotent: true,
      idempotencyKey,
      silent: true,
    },
  )
}

/** 分页查询已核销记录（GET /api/merchant/v1/pickups/records）。 */
export function listPickupRecords(
  params: PickupRecordsParams = {},
  signal?: AbortSignal,
): Promise<PageResult<PickupRecord>> {
  return staffHttp().get<PageResult<PickupRecord>>('/pickups/records', {
    params: {
      pageNo: params.pageNo ?? 1,
      pageSize: params.pageSize ?? 20,
      ...(params.locationId ? { locationId: params.locationId } : {}),
      ...(params.from ? { from: params.from } : {}),
      ...(params.to ? { to: params.to } : {}),
    },
    signal,
    silent: true,
  })
}
