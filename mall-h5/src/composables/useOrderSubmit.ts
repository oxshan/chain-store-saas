import { computed, onScopeDispose, ref, shallowRef, watch } from 'vue'
import { ApiError } from '@/api/http'
import { createOrder } from '@/api/order'
import { getToken } from '@/api/session'
import type { OrderCreateRequest, OrderCreateResult, PreviewAmounts } from '@/types/order-preview'
import type { BusinessHours, PickupSlotItem } from '@/types/store'
import { couponAvailable, previewRequest, validOrderId } from '@/utils/order'
import { slotProblem } from '@/utils/pickup'
import { quoteIdentity, useOrderPreview, type OrderContext } from './useOrderPreview'

type Quote = NonNullable<ReturnType<typeof useOrderPreview>['preview']['value']>
interface Details {
  buyerRemark?: string
  slot?: PickupSlotItem | null
  businessHours?: BusinessHours[]
}

function balanced(amounts: PreviewAmounts) {
  const net = amounts.goodsAmount - amounts.promotionAmount - amounts.pointsAmount
  return net >= 0 && net + amounts.freightAmount === amounts.payAmount
}

function matchesLines({ source }: OrderContext, quote: Quote, totals: PreviewAmounts) {
  const rows = source.kind === 'cart' ? source.ids : source.items
  if (!rows.length || rows.length !== quote.items.length || rows.length !== source.lines.length) return false
  if (source.kind === 'cart' && (new Set(source.ids).size !== rows.length || !source.ids.every(validOrderId))) return false
  for (const { itemIndex, qty, cartItemId, hqSkuId, amounts } of quote.items) {
    if (!amounts || !balanced(amounts) || amounts.freightAmount || !validOrderId(hqSkuId) ||
        qty !== source.lines[itemIndex]?.qty || !Number.isInteger(qty) || !qty || qty < 1 || qty > 999) return false
    if (source.kind === 'cart') {
      if (cartItemId !== source.ids[itemIndex]) return false
    } else {
      const item = source.items[itemIndex]
      if (cartItemId !== null || hqSkuId !== item.hqSkuId || qty !== item.qty || item.options.length > 10 ||
          item.options.some(option => !validOrderId(option.optionId) || !option.value.trim() || option.value.length > 200)) return false
    }
  }
  return (['goodsAmount', 'fullReductionAmount', 'couponAmount', 'pointsAmount', 'pointsUsed'] as const)
    .every(key => totals[key] === quote.items.reduce((sum, item) => sum + item.amounts![key], 0))
}

function buildRequest(context: OrderContext, quote: Quote, details: Details): OrderCreateRequest | null {
  const { source, storeId, mode, address } = context
  const { buyerRemark, slot, businessHours } = details
  const { totals, memberCouponId, requestedPoints, earliestPickupTime } = quote
  if (!context.shopCode || !validOrderId(storeId) || quote.identity !== quoteIdentity(context) ||
      quote.fulfillmentConflict || !totals || !balanced(totals) || !matchesLines(context, quote, totals) ||
      (buyerRemark !== undefined && (typeof buyerRemark !== 'string' || buyerRemark.length > 255)) ||
      (requestedPoints ?? 0) > 2147483647 || totals.pointsUsed > (requestedPoints ?? 0) ||
      totals.pointsUsed > quote.usablePoints || totals.pointsAmount > quote.maxPointsAmount ||
      (!memberCouponId && totals.couponAmount > 0)) return null
  if (memberCouponId !== null && (!validOrderId(memberCouponId) ||
      !quote.availableCoupons.some(coupon => coupon.memberCouponId === memberCouponId && couponAvailable(coupon)))) return null
  const input = previewRequest(source, storeId, mode, undefined, memberCouponId ?? undefined, requestedPoints)
  const common = { ...input, clientExpectedPayAmount: totals.payAmount, ...(buyerRemark ? { buyerRemark } : {}) }
  if (mode === 'EXPRESS') {
    if (slot || !validOrderId(address?.id)) return null
    return { ...common, fulfillmentType: mode, addressId: address.id }
  }
  const clock = /^(?:[01]\d|2[0-3]):[0-5]\d(?::[0-5]\d)?$/
  if (mode !== 'PICKUP' || address || totals.freightAmount || !slot || !earliestPickupTime ||
      !/^\d{4}-\d\d-\d\d$/.test(slot.date) || !Number.isFinite(Date.parse(slot.date)) ||
      new Date(slot.date).toISOString().slice(0, 10) !== slot.date || !clock.test(slot.start) || !clock.test(slot.end) ||
      !Number.isInteger(slot.capacity) || slotProblem(slot, earliestPickupTime, businessHours ?? [])) return null
  return { ...common, fulfillmentType: mode, pickupDate: slot.date, pickupSlotStart: slot.start, pickupSlotEnd: slot.end }
}

export function useOrderSubmit(context: () => OrderContext | null, details: () => Details) {
  const pricing = useOrderPreview(context)
  const owner = getToken()
  const phase = ref<'idle' | 'submitting' | 'unknown' | 'rejected' | 'created'>('idle')
  const error = ref('')
  const completed = shallowRef<OrderCreateResult | null>(null)
  let attempt: { shopCode: string; storeId: string; key: string; body: string; expires: number } | undefined
  function sameStore(current: OrderContext | null) {
    return attempt && current?.shopCode === attempt.shopCode && current.storeId === attempt.storeId
  }
  const result = computed(() => completed.value && sameStore(context()) ? completed.value : null)
  const session = new AbortController()
  function invalidate() {
    session.abort()
    completed.value = null
    error.value = ''
  }
  onScopeDispose(invalidate)
  watch(getToken, invalidate, { flush: 'sync' })

  async function send(retry: boolean) {
    const current = context()
    const quote = pricing.preview.value
    if (!owner || getToken() !== owner || session.signal.aborted || !current || !quote ||
        pricing.loading.value || pricing.error.value || phase.value === 'created' || phase.value === 'submitting' ||
        retry !== (phase.value === 'unknown')) return
    const request = buildRequest(current, quote, details())
    if (!request) {
      error.value = '请检查结算信息并重新预览'
      return
    }
    const body = JSON.stringify(request)
    if (!attempt) {
      attempt = {
        shopCode: current.shopCode, storeId: request.storeId,
        key: crypto.randomUUID(), body, expires: Date.now() + 86400000,
      }
    }
    if (!sameStore(current) || attempt.body !== body || Date.now() >= attempt.expires) {
      error.value = '上次下单结果未确认，请先核对订单'
      return
    }
    phase.value = 'submitting'
    error.value = ''
    try {
      const created = await createOrder(attempt.shopCode, request, attempt.key, session.signal)
      if (session.signal.aborted || getToken() !== owner) return
      phase.value = 'created'
      completed.value = created
    } catch (reason) {
      if (session.signal.aborted || getToken() !== owner) return
      if (reason instanceof ApiError && reason.httpStatus === 200 &&
          (reason.code === 100001 || reason.code === 100002 || /^1[1-9][023]\d{3}$/.test(String(reason.code)))) {
        phase.value = 'rejected'
        error.value = reason.message
        attempt = undefined
        pricing.preview.value = null
      } else {
        phase.value = 'unknown'
        error.value = '下单结果未确认，请核对订单或按原信息重试'
      }
    }
  }

  return {
    ...pricing, phase: computed(() => phase.value), submitError: error, result,
    submit: () => send(false), retrySubmit: () => send(true),
  }
}
