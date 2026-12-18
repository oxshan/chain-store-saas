/**
 * OpenAPI schema types for GET /api/merchant/v1/dashboard/overview.
 * Kept aligned with admin-web/openapi/dashboard.yaml and MerchantDashboardOverviewRspDTO.
 */

export interface paths {
  '/api/merchant/v1/dashboard/overview': {
    get: {
      parameters: {
        query?: {
          locationId?: string
        }
      }
      responses: {
        200: {
          content: {
            'application/json': components['schemas']['Overview']
          }
        }
      }
    }
  }
}

export type webhooks = Record<string, never>

export interface components {
  schemas: {
    Pending: {
      pendingShipmentCount: number
      pendingPickupCount: number
      overduePickupCount: number
      pendingAfterSaleCount: number
      stockWarningCount: number
    }
    Today: {
      paidAmount: number
      orderCount: number
      avgOrderAmount: number
      newMemberCount: number
    }
    StoreOrder: {
      locationId: string
      locationName: string
      orderCount: number
      paidAmount: number
    }
    Overview: {
      pending: components['schemas']['Pending']
      today: components['schemas']['Today']
      storeOrders: components['schemas']['StoreOrder'][]
    }
  }
  responses: never
  parameters: never
  requestBodies: never
  headers: never
  pathItems: never
}

export type $defs = Record<string, never>
export type operations = Record<string, never>
