import { beforeEach, describe, expect, it, vi } from 'vitest'
import { dashboardApi, type DashboardOverview } from './dashboard'

const { get } = vi.hoisted(() => ({ get: vi.fn() }))
vi.mock('./index', () => ({ merchantHttp: { get } }))

const SAMPLE_OVERVIEW: DashboardOverview = {
  pending: {
    pendingShipmentCount: 14,
    pendingPickupCount: 23,
    overduePickupCount: 2,
    pendingAfterSaleCount: 3,
    stockWarningCount: 4,
  },
  today: {
    paidAmount: 1864200,
    orderCount: 86,
    avgOrderAmount: 21676,
    newMemberCount: 29,
  },
  storeOrders: [
    { locationId: '9007199254740993', locationName: '静安寺烘焙坊', orderCount: 39, paidAmount: 872000 },
  ],
}

describe('dashboardApi', () => {
  beforeEach(() => {
    get.mockReset()
  })

  it('fetches overview without locationId param and with silent: true by default', async () => {
    get.mockResolvedValueOnce(SAMPLE_OVERVIEW)
    const result = await dashboardApi.overview()
    expect(get).toHaveBeenCalledWith('/dashboard/overview', { params: undefined, silent: true })
    expect(result).toEqual(SAMPLE_OVERVIEW)
  })

  it('omits params when locationId is empty or whitespace only', async () => {
    get.mockResolvedValue(SAMPLE_OVERVIEW)
    await dashboardApi.overview('')
    expect(get).toHaveBeenLastCalledWith('/dashboard/overview', { params: undefined, silent: true })
    await dashboardApi.overview('   ')
    expect(get).toHaveBeenLastCalledWith('/dashboard/overview', { params: undefined, silent: true })
  })

  it('passes trimmed string locationId and silent: true when specified', async () => {
    get.mockResolvedValueOnce(SAMPLE_OVERVIEW)
    const result = await dashboardApi.overview(' 9007199254740993 ')
    expect(get).toHaveBeenCalledWith('/dashboard/overview', {
      params: { locationId: '9007199254740993' },
      silent: true,
    })
    expect(result.storeOrders[0].locationId).toBe('9007199254740993')
  })
})
