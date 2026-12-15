// 库存管理与流水（F6）接口类型

export type StockBizType =
  | 'ORDER_DEDUCT'
  | 'ORDER_CANCEL_RETURN'
  | 'REFUND_RETURN'
  | 'MANUAL_IN'
  | 'MANUAL_OUT'

export interface StockPageReq {
  pageNo: number
  pageSize: number
  locationId?: string
  skuId?: string
  lowStockOnly?: boolean
}

export interface StockRsp {
  id: string
  locationId: string
  locationName: string | null
  skuId: string
  available: number
  warnThreshold: number
  lowStock: boolean
  updatedAt: string
}

export interface StockAdjustReq {
  locationId: string
  skuId: string
  bizType: 'MANUAL_IN' | 'MANUAL_OUT'
  quantity: number
  reason: string
  bizNo?: string
}

export interface StockBatchInitItemReq {
  locationId: string
  skuId: string
  quantity: number
  warnThreshold?: number | null
}

export interface StockBatchInitReq {
  items: StockBatchInitItemReq[]
  reason?: string
}

export interface StockBatchInitRsp {
  bizNo: string
  count: number
  ledgers: StockLedgerRsp[]
}

export interface WarnThresholdUpdateReq {
  locationId: string
  skuId: string
  warnThreshold: number
}

export interface StockLedgerPageReq {
  pageNo: number
  pageSize: number
  locationId?: string
  skuId?: string
  bizType?: StockBizType
  bizNo?: string
  startAt?: string
  endAt?: string
}

export interface StockLedgerRsp {
  id: string
  locationId: string
  locationName: string | null
  skuId: string
  changeQty: number
  balanceAfter: number
  bizType: StockBizType
  bizNo: string
  reason: string | null
  operatorId: string | null
  createdAt: string
}
