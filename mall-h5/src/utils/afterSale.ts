import type { AfterSale } from '@/api/afterSale'

export const saleStatus: Record<AfterSale['status'], string> = {
  PENDING_REVIEW: '待商家审核',
  PENDING_RETURN: '待买家寄回',
  PENDING_RECEIVE: '待商家收货',
  REFUNDING: '退款中',
  REFUNDED: '已退款',
  REJECTED: '已拒绝',
  CANCELLED: '已取消',
}

export const saleType: Record<AfterSale['type'], string> = {
  RETURN_REFUND: '退货退款',
  REFUND_ONLY: '仅退款',
}
