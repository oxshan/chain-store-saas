import type {
  ActivityStatus,
  FullReductionRsp,
  FullReductionSaveReq,
  FullReductionTier,
  ScopeType,
} from '@/types/marketing'
import { formatFenShort, parseProductIds, yuanToFen } from './coupon'

export const FULL_REDUCTION_STATUS_LABEL: Record<ActivityStatus, string> = {
  ACTIVE: '进行中',
  STOPPED: '已停用',
}

export const MAX_TIERS = 5

export interface TierFormRow {
  thresholdYuan: number | null
  reduceYuan: number | null
}

export interface FullReductionFormState {
  name: string
  tiers: TierFormRow[]
  storeScope: ScopeType
  storeIds: string[]
  productScope: ScopeType
  productIdsText: string
  timeRange: [string, string] | null
}

export function createEmptyFullReductionForm(): FullReductionFormState {
  return {
    name: '',
    tiers: [
      { thresholdYuan: 100, reduceYuan: 15 },
      { thresholdYuan: 200, reduceYuan: 35 },
    ],
    storeScope: 'ALL',
    storeIds: [],
    productScope: 'ALL',
    productIdsText: '',
    timeRange: null,
  }
}

export function toFullReductionFormState(item: FullReductionRsp): FullReductionFormState {
  return {
    name: item.name,
    tiers: item.tiers.map((t) => ({
      thresholdYuan: t.thresholdAmount / 100,
      reduceYuan: t.reduceAmount / 100,
    })),
    storeScope: item.storeScope,
    storeIds: [...item.storeIds],
    productScope: item.productScope,
    productIdsText: item.productIds.join(', '),
    timeRange: [item.startAt, item.endAt],
  }
}

export function formatTierTag(tier: FullReductionTier): string {
  return `满 ${formatFenShort(tier.thresholdAmount)} 减 ${formatFenShort(tier.reduceAmount)}`
}

export function formatShortDateTime(iso: string): string {
  if (!iso || iso.length < 16) {
    return iso || '-'
  }
  return `${iso.slice(5, 10)} ${iso.slice(11, 16)}`
}

export function formatProductScope(item: Pick<FullReductionRsp, 'productScope' | 'productIds'>): string {
  if (item.productScope === 'ALL') {
    return '全部商品'
  }
  return `指定 ${item.productIds.length} 款商品`
}

export function validateAndBuildFullReductionPayload(
  form: FullReductionFormState,
): { payload?: FullReductionSaveReq; error?: string } {
  const name = form.name.trim()
  if (!name) {
    return { error: '请输入活动名称' }
  }
  if (name.length > 64) {
    return { error: '活动名称不能超过 64 个字符' }
  }
  if (form.tiers.length === 0) {
    return { error: '请至少配置 1 个满减档位' }
  }
  if (form.tiers.length > MAX_TIERS) {
    return { error: `最多配置 ${MAX_TIERS} 个满减档位` }
  }

  const seenThresholds = new Set<number>()
  const tiers: FullReductionTier[] = []
  for (let i = 0; i < form.tiers.length; i++) {
    const row = form.tiers[i]!
    if (row.thresholdYuan == null || row.thresholdYuan <= 0) {
      return { error: `档位 ${i + 1} 的门槛金额必须大于 0` }
    }
    if (row.reduceYuan == null || row.reduceYuan <= 0) {
      return { error: `档位 ${i + 1} 的减免金额必须大于 0` }
    }
    const thresholdAmount = yuanToFen(row.thresholdYuan)
    const reduceAmount = yuanToFen(row.reduceYuan)
    if (reduceAmount >= thresholdAmount) {
      return { error: `档位 ${i + 1} 的减免金额必须小于门槛金额` }
    }
    if (seenThresholds.has(thresholdAmount)) {
      return { error: '满减门槛不能重复' }
    }
    seenThresholds.add(thresholdAmount)
    tiers.push({ thresholdAmount, reduceAmount })
  }
  tiers.sort((a, b) => a.thresholdAmount - b.thresholdAmount)

  if (form.storeScope === 'SPECIFIED' && form.storeIds.length === 0) {
    return { error: '请选择至少一家适用门店' }
  }
  const productIds = form.productScope === 'SPECIFIED' ? parseProductIds(form.productIdsText) : []
  if (form.productScope === 'SPECIFIED') {
    if (productIds.length === 0) {
      return { error: '请输入至少一个适用总部商品 ID' }
    }
    if (productIds.some((id) => !/^\d+$/.test(id))) {
      return { error: '适用商品 ID 必须为正整数' }
    }
  }

  if (!form.timeRange || !form.timeRange[0] || !form.timeRange[1]) {
    return { error: '请选择活动起止时间' }
  }
  if (form.timeRange[1] <= form.timeRange[0]) {
    return { error: '活动结束时间必须晚于开始时间' }
  }

  return {
    payload: {
      name,
      tiers,
      storeScope: form.storeScope,
      storeIds: form.storeScope === 'SPECIFIED' ? form.storeIds : [],
      productScope: form.productScope,
      productIds,
      startAt: form.timeRange[0],
      endAt: form.timeRange[1],
    },
  }
}
