import { merchantHttp } from './index'
import type { components } from '@/types/dashboard'

type Schemas = components['schemas']

export type DashboardPending = Schemas['Pending']
export type DashboardToday = Schemas['Today']
export type DashboardStoreOrder = Schemas['StoreOrder']
export type DashboardOverview = Schemas['Overview']

export const dashboardApi = {
  overview(locationId?: string) {
    const normalized = locationId?.trim()
    return merchantHttp.get<DashboardOverview>('/dashboard/overview', {
      params: normalized ? { locationId: normalized } : undefined,
      silent: true,
    })
  },
}
