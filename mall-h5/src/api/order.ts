import type { OrderPreview, PreviewRequest } from '@/types/order-preview'
import { mallHttp } from './index'

export function previewOrder(shopCode: string, request: PreviewRequest, signal: AbortSignal) {
  return mallHttp(shopCode).post<OrderPreview>('/orders/preview', request, { signal, silent: true })
}
