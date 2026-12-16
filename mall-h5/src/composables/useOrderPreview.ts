import { computed, ref } from 'vue'
import { previewOrder } from '@/api/order'
import type { OrderPreview, PreviewAmounts } from '@/types/order-preview'
import { couponAvailable, groupSources, previewRequest, supports, type Delivery, type OrderSource } from '@/utils/order'
import { OrderDataError, useOrderLoad } from './useOrderLoad'

interface Context {
  shopCode: string
  source: OrderSource
  storeId: string
  mode: Delivery
  address?: { id: string; provinceCode: string }
}

function validAmounts(amounts: PreviewAmounts | null) {
  return amounts && [
    amounts.goodsAmount, amounts.fullReductionAmount, amounts.couponAmount, amounts.pointsAmount,
    amounts.pointsUsed, amounts.freightAmount, amounts.payAmount,
  ].every(value => Number.isSafeInteger(value) && value >= 0)
}

function checkPreview(data: OrderPreview, source: OrderSource, couponId?: string) {
  const items = [...data.items].sort((left, right) => left.itemIndex - right.itemIndex)
  if (items.length !== source.lines.length || items.some((item, index) => item.itemIndex !== index)) {
    throw new OrderDataError('商品清单已变更，请重新结算')
  }
  const groups = data.totals === null ? groupSources(source, data.groups) : []
  if (data.totals === null) {
    if (!groups.length || items.some(item => item.amounts !== null)) throw new OrderDataError('分组信息异常，请重试')
  } else {
    if (!validAmounts(data.totals) || items.some(item => !validAmounts(item.amounts)) ||
        !Array.isArray(data.usableCoupons) || !Array.isArray(data.unusableCoupons) ||
        !Number.isSafeInteger(data.usablePoints) || !Number.isSafeInteger(data.maxPointsAmount)) {
      throw new OrderDataError('报价信息不完整，请重试')
    }
    const rejected = data.unusableCoupons.find(coupon => coupon.memberCouponId === couponId)
    const selected = data.usableCoupons.find(coupon => coupon.memberCouponId === couponId)
    if ((couponId ?? null) !== data.memberCouponId || rejected || (selected && !couponAvailable(selected))) {
      throw new OrderDataError(rejected?.unusableReason || '优惠券已失效或发生变化，请重新选券')
    }
  }
  const lines = items.map((item, index) => ({ ...source.lines[index], ...item }))
  return { ...data, lines, choices: groups }
}

export function useOrderPreview(context: () => Context | null) {
  const couponId = ref<string>()
  const points = ref(false)
  const query = computed(() => {
    const value = context()
    if (!value || !supports(value.source.restriction, value.mode)) return null
    const { source, storeId, mode, address, shopCode } = value
    if (!storeId || !source.lines.length || (mode === 'EXPRESS' && !address?.provinceCode)) return null
    const request = previewRequest(source, storeId, mode, address?.provinceCode, couponId.value)
    return { request, source, shopCode }
  })
  let limit: { input: typeof query.value; value: number } | undefined
  const { data: preview, ...status } = useOrderLoad(
    () => query.value && { input: query.value, deduct: points.value },
    async ({ input, deduct }, signal) => {
      const { request, source, shopCode } = input
      const quote = async (requestedPoints?: number) => {
        const body = requestedPoints ? { ...request, requestedPoints } : request
        const result = await previewOrder(shopCode, body, signal)
        const checked = checkPreview(result, source, request.memberCouponId)
        if (!signal.aborted) limit = { input, value: checked.usablePoints }
        return checked
      }
      const currentLimit = limit?.input === input ? limit.value : 0
      limit = undefined
      if (deduct && currentLimit) return quote(currentLimit)
      const baseline = await quote()
      if (!deduct || !baseline.totals || !baseline.usablePoints || signal.aborted) return baseline
      return quote(baseline.usablePoints)
    },
  )
  return { preview, couponId, points, ...status }
}
