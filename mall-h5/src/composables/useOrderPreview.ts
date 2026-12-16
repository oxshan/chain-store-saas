import { computed, ref, watch } from 'vue'
import { previewOrder } from '@/api/order'
import type { OrderPreview, PreviewAmounts, PreviewRequest } from '@/types/order-preview'
import { couponAvailable, groupSources, previewRequest, supports, type Delivery, type OrderSource } from '@/utils/order'
import { shanghaiTime } from '@/utils/pickup'
import { OrderDataError, useOrderLoad } from './useOrderLoad'

export interface OrderContext {
  shopCode: string
  source: OrderSource
  storeId: string
  mode: Delivery
  address?: { id: string; provinceCode: string }
}

function nonnegative(value: number) {
  return Number.isSafeInteger(value) && value >= 0
}

function validAmounts(amounts: PreviewAmounts | null) {
  return amounts && [
    amounts.goodsAmount, amounts.fullReductionAmount, amounts.couponAmount, amounts.pointsAmount,
    amounts.promotionAmount, amounts.pointsUsed, amounts.freightAmount, amounts.payAmount,
  ].every(nonnegative) && amounts.promotionAmount === amounts.fullReductionAmount + amounts.couponAmount
}

function checkPreview(data: OrderPreview, source: OrderSource, request: PreviewRequest) {
  if (data?.storeId !== request.storeId || data.fulfillmentType !== request.fulfillmentType) {
    throw new OrderDataError('门店或履约方式与当前选择不一致，请重试')
  }
  if (typeof data.fulfillmentConflict !== 'boolean' || !Array.isArray(data.items) || !Array.isArray(data.groups) ||
      !Array.isArray(data.availableCoupons) || !Array.isArray(data.unavailableCoupons) ||
      !nonnegative(data.usablePoints) || !nonnegative(data.maxPointsAmount) ||
      data.earliestPickupTime === undefined || data.expectedShipDate === undefined) {
    throw new OrderDataError('预览信息不完整，请重试')
  }
  const items = [...data.items].sort((left, right) => left.itemIndex - right.itemIndex)
  if (items.length !== source.lines.length || items.some((item, index) => item.itemIndex !== index)) {
    throw new OrderDataError('商品清单已变更，请重新结算')
  }
  const groups = data.fulfillmentConflict ? groupSources(source, data.groups) : []
  if (data.fulfillmentConflict) {
    if (!groups.length || data.totals !== null || items.some(item => item.amounts !== null) ||
        data.memberCouponId !== null || data.availableCoupons.length || data.unavailableCoupons.length ||
        data.usablePoints !== 0 || data.maxPointsAmount !== 0 ||
        data.earliestPickupTime !== null || data.expectedShipDate !== null) {
      throw new OrderDataError('分组信息异常，请重试')
    }
  } else {
    if (data.groups.length || !validAmounts(data.totals) || items.some(item => !validAmounts(item.amounts))) {
      throw new OrderDataError('报价信息不完整，请重试')
    }
    const couponId = request.memberCouponId
    const rejected = data.unavailableCoupons.find(coupon => coupon.memberCouponId === couponId)
    const selected = data.availableCoupons.find(coupon => coupon.memberCouponId === couponId)
    if ((couponId ?? null) !== data.memberCouponId || rejected || (couponId && (!selected || !couponAvailable(selected)))) {
      throw new OrderDataError(rejected?.unusableReason || '优惠券已失效或发生变化，请重新选券')
    }
  }
  const lines = items.map((item, index) => ({ ...source.lines[index], ...item }))
  return { ...data, lines, choices: groups }
}

export function quoteIdentity({ shopCode, source, storeId, mode, address }: OrderContext) {
  return JSON.stringify([shopCode, source, storeId, mode, address?.id, address?.provinceCode])
}

export function useOrderPreview(context: () => OrderContext | null) {
  const couponId = ref<string>()
  const points = ref(false)
  const query = computed(() => {
    const value = context()
    if (!value || !supports(value.source.restriction, value.mode)) return null
    const { source, storeId, mode, address, shopCode } = value
    if (!storeId || !source.lines.length || (mode === 'EXPRESS' && !address?.provinceCode)) return null
    const request = previewRequest(source, storeId, mode, address?.provinceCode, couponId.value)
    return { request, source, shopCode, identity: quoteIdentity(value) }
  })
  let limit: { input: typeof query.value; value: number } | undefined
  const { data: preview, ...status } = useOrderLoad(
    () => query.value && { input: query.value, deduct: points.value },
    async ({ input, deduct }, signal) => {
      const { request, source, shopCode } = input
      const quote = async (requestedPoints?: number) => {
        const body = requestedPoints ? { ...request, requestedPoints } : request
        const result = await previewOrder(shopCode, body, signal)
        const checked = checkPreview(result, source, body)
        if (!signal.aborted) limit = { input, value: checked.usablePoints }
        return { ...checked, identity: input.identity, requestedPoints }
      }
      const currentLimit = limit?.input === input ? limit.value : 0
      limit = undefined
      if (deduct && currentLimit) return quote(currentLimit)
      const baseline = await quote()
      if (!deduct || !baseline.totals || !baseline.usablePoints || signal.aborted) return baseline
      return quote(baseline.usablePoints)
    },
  )
  watch(preview, (quote, _, cleanup) => {
    if (!quote?.memberCouponId) return
    const selected = quote.availableCoupons.find(coupon => coupon.memberCouponId === quote.memberCouponId)
    if (!selected) return
    const expires = shanghaiTime(selected.validEnd)
    let timer: ReturnType<typeof setTimeout>
    function checkExpiry() {
      const remaining = expires - Date.now()
      if (remaining > 0) {
        timer = setTimeout(checkExpiry, Math.min(remaining, 2_147_483_647))
        return
      }
      preview.value = null
      status.error.value = '所选优惠券已过期，请不用券重算'
    }
    checkExpiry()
    cleanup(() => clearTimeout(timer))
  }, { flush: 'sync' })
  return { preview, couponId, points, ...status }
}
