export type PaymentScene = 'H5'

export type PaymentPollState = 'PENDING' | 'SUCCESS' | 'CLOSED'

export type PaymentOrderStatus = 'CREATED' | 'PAID' | 'SHIPPED' | 'RECEIVED' | 'COMPLETED' | 'CANCELED' | 'CLOSED'

export type PaymentFulfillmentType = 'EXPRESS' | 'PICKUP'

export type LatestPaymentStatus = 'CREATED' | 'SUCCESS' | 'FAILED' | 'CLOSED'

export interface CreatePaymentRequest {
  payOrderId: string
  scene?: PaymentScene
  returnUrl?: string
}

export interface CreatePaymentResult {
  paymentId: string
  payNo: string
  payOrderId: string
  payOrderNo: string
  amount: number
  status: LatestPaymentStatus
  payUrl: string
  expireAt: string | null
}

export interface OrderPaymentStatus {
  pollState: PaymentPollState
  payOrderId: string
  payOrderNo: string
  shopOrderId: string
  shopOrderNo: string
  orderStatus: PaymentOrderStatus
  payAmount: number
  expiredAt: string | null
  paidAt: string | null
  fulfillmentType: PaymentFulfillmentType
  pickupLocationName: string | null
  pickupDate: string | null
  pickupSlotStart: string | null
  pickupSlotEnd: string | null
  expectedShipDate: string | null
  latestPaymentStatus: LatestPaymentStatus | null
  latestPayNo: string | null
}
