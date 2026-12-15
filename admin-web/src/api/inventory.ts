import type {
  StockAdjustReq,
  StockBatchInitReq,
  StockBatchInitRsp,
  StockLedgerPageReq,
  StockLedgerRsp,
  StockPageReq,
  StockRsp,
  WarnThresholdUpdateReq,
} from '@/types/inventory'
import { merchantHttp, type PageResult } from './index'

// 库存管理与流水（F6）：/api/merchant/v1/inventory

const BASE = '/inventory'

export const inventoryApi = {
  listStocks: (query: StockPageReq) =>
    merchantHttp.get<PageResult<StockRsp>>(`${BASE}/stocks`, { params: query }),

  adjust: (body: StockAdjustReq, idempotencyKey: string) =>
    merchantHttp.post<StockLedgerRsp>(`${BASE}/stocks/adjust`, body, {
      silent: true,
      idempotent: true,
      idempotencyKey,
    }),

  batchInit: (body: StockBatchInitReq, idempotencyKey: string) =>
    merchantHttp.post<StockBatchInitRsp>(`${BASE}/stocks/batch-init`, body, {
      silent: true,
      idempotent: true,
      idempotencyKey,
    }),

  updateWarnThreshold: (body: WarnThresholdUpdateReq) =>
    merchantHttp.put<StockRsp[]>(`${BASE}/stocks/warn-threshold`, body, { silent: true }),

  listLedgers: (query: StockLedgerPageReq) =>
    merchantHttp.get<PageResult<StockLedgerRsp>>(`${BASE}/ledgers`, { params: query }),
}
