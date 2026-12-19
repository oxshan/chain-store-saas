import { merchantHttp, type PageResult } from './index'
import type { components } from '@/types/afterSale'

type Schemas = components['schemas']
export type RejectAction = Extract<Schemas['Detail']['allowedActions'][number], 'REJECT' | 'REJECT_RECEIPT'>

export const afterSaleApi = {
  list(params: Schemas['Query']) {
    return merchantHttp.get<PageResult<Schemas['Summary']>>('/after-sales', { params, silent: true })
  },
  detail(id: string) {
    return merchantHttp.get<Schemas['Detail']>(`/after-sales/${encodeURIComponent(id)}`, { silent: true })
  },
  approve(id: string, body: Schemas['Approve'], idempotencyKey: string) {
    return merchantHttp.post<void>(`/after-sales/${encodeURIComponent(id)}/approve`, body, {
      silent: true, idempotent: true, idempotencyKey,
    })
  },
  confirmReceipt(id: string, idempotencyKey: string) {
    return merchantHttp.post<void>(`/after-sales/${encodeURIComponent(id)}/confirm-receipt`, undefined, {
      silent: true, idempotent: true, idempotencyKey,
    })
  },
  reject(id: string, action: RejectAction, body: Schemas['Reject'], idempotencyKey: string) {
    const path = action === 'REJECT' ? 'reject' : 'reject-receipt'
    return merchantHttp.post<void>(`/after-sales/${encodeURIComponent(id)}/${path}`, body, {
      silent: true, idempotent: true, idempotencyKey,
    })
  },
}
