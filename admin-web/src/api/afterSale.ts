import { merchantHttp, type PageResult } from './index'
import type { components } from '@/types/afterSale'

type Schemas = components['schemas']

export const afterSaleApi = {
  list(params: Schemas['Query']) {
    return merchantHttp.get<PageResult<Schemas['Summary']>>('/after-sales', { params, silent: true })
  },
  detail(id: string) {
    return merchantHttp.get<Schemas['Detail']>(`/after-sales/${encodeURIComponent(id)}`, { silent: true })
  },
}
