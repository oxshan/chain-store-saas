import type { AfterSale, AfterSaleCreateRsp, AfterSaleType } from '@/api/afterSale'
import type { MallOrderDetail, OrderStatus } from '@/types/order'

export const AFTER_SALE_REASON_MAX_LENGTH = 64
export const AFTER_SALE_DESCRIPTION_MAX_LENGTH = 500
export const ORDER_STATUS_CONFLICT_CODE = 163003

export const saleStatus: Record<AfterSale['status'], string> = {
  PENDING_REVIEW: '待商家审核',
  PENDING_RETURN: '待买家寄回',
  PENDING_RECEIVE: '待商家收货',
  REFUNDING: '退款中',
  REFUNDED: '已退款',
  REJECTED: '已拒绝',
  CANCELLED: '已取消',
}

export const saleType: Record<AfterSaleType, string> = {
  RETURN_REFUND: '退货退款',
  REFUND_ONLY: '仅退款',
}

export const AFTER_SALE_PRESET_REASONS: Record<AfterSaleType, readonly string[]> = {
  REFUND_ONLY: [
    '拍错/多拍/不想要',
    '发货时间不合适',
    '收货信息填错',
    '其他原因',
  ],
  RETURN_REFUND: [
    '商品包装破损',
    '商品与描述不符',
    '商品质量问题',
    '不想要/不喜欢',
  ],
}

/** 已支付且未取消、未关闭的订单显示申请售后入口。 */
export function canApplyAfterSaleStatus(status: OrderStatus): boolean {
  return status !== 'CREATED' && status !== 'CANCELED' && status !== 'CLOSED'
}

/** 按订单发货/收货状态给出合理的默认售后类型。 */
export function defaultAfterSaleType(order: MallOrderDetail): AfterSaleType {
  if (order.status === 'SHIPPED' || order.status === 'RECEIVED' || order.status === 'COMPLETED') {
    return 'RETURN_REFUND'
  }
  if (
    order.fulfillmentType === 'EXPRESS' &&
    order.shipments.length > 0 &&
    order.items.every((item) => item.remainingShipQty === 0)
  ) {
    return 'RETURN_REFUND'
  }
  return 'REFUND_ONLY'
}

export type AfterSaleFormValidation =
  | { ok: true; reason: string; description?: string }
  | { ok: false; error: string }

/** 校验申请原因（必填、trim 后 <= 64 字）与补充说明（选填、trim 后 <= 500 字）。 */
export function validateAfterSaleForm(reason: string, description: string): AfterSaleFormValidation {
  const trimmedReason = reason.trim()
  if (!trimmedReason) {
    return { ok: false, error: '请填写申请原因' }
  }
  if (trimmedReason.length > AFTER_SALE_REASON_MAX_LENGTH) {
    return { ok: false, error: `申请原因不能超过 ${AFTER_SALE_REASON_MAX_LENGTH} 个字符` }
  }
  const trimmedDescription = description.trim()
  if (trimmedDescription.length > AFTER_SALE_DESCRIPTION_MAX_LENGTH) {
    return { ok: false, error: `补充说明不能超过 ${AFTER_SALE_DESCRIPTION_MAX_LENGTH} 个字符` }
  }
  return {
    ok: true,
    reason: trimmedReason,
    ...(trimmedDescription ? { description: trimmedDescription } : {}),
  }
}

/** 按售后提交响应生成明确的结果提示文案。 */
export function formatAfterSaleSubmitSuccess(result: AfterSaleCreateRsp): string {
  if (result.type === 'REFUND_ONLY') {
    if (result.status === 'REFUNDED') {
      return '仅退款已提交，退款已完成'
    }
    if (result.status === 'REFUNDING') {
      return '仅退款已提交，退款处理中'
    }
    return `仅退款已提交（${saleStatus[result.status]}）`
  }
  if (result.status === 'PENDING_REVIEW') {
    return '退货退款申请已提交，待商家审核'
  }
  return `退货退款申请已提交（${saleStatus[result.status]}）`
}
