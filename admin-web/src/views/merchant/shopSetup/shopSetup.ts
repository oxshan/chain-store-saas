import type { FreightTemplateRequest } from '@/api/freight'
import type { ShopSetupProgress, ShopSetupStep, ShopSetupStepCode } from '@/types/shopSetup'

/** 本次会话中商户主动点击「暂存并退出」后不再自动跳转向导，改为在概况首页展示进度横幅。 */
export const SHOP_SETUP_DEFERRED_KEY = 'chainstore.shopSetup.deferred'

/** 过滤出当前商户需要展示的步骤（单店跳过库存模式）。 */
export function visibleSteps(progress: ShopSetupProgress): ShopSetupStep[] {
  return progress.steps.filter((s) => s.code !== 'INVENTORY_MODE' || progress.businessMode === 'CHAIN')
}

/** 确定向导初始定位到的步骤：优先第一个未完成必需步骤，全部完成则停留在最后一步或经营信息。 */
export function resolveInitialStep(progress: ShopSetupProgress): ShopSetupStepCode {
  if (progress.currentStep) {
    return progress.currentStep
  }
  const steps = visibleSteps(progress)
  return steps[steps.length - 1]?.code ?? 'BUSINESS_INFO'
}

/** 返回待完成的步骤简称，供概况首页横幅展示，如「门店设置、运费模板」。 */
export function pendingStepTitles(progress: ShopSetupProgress): string {
  return progress.steps
    .filter((s) => s.required && !s.completed)
    .map((s) => s.title)
    .join('、')
}

/** 计算开店进度百分比（0 - 100）。 */
export function progressPercent(progress: ShopSetupProgress): number {
  if (progress.totalStepCount <= 0) {
    return 100
  }
  return Math.min(100, Math.round((progress.completedStepCount / progress.totalStepCount) * 100))
}

/** 生成 C 端店铺入口完整链接（优先取环境变量 VITE_MALL_ORIGIN，否则使用本地开发或当前域名）。 */
export function buildMallShopUrl(shopCode: string, configuredOrigin?: string, currentOrigin?: string): string {
  const raw = (configuredOrigin ?? '').trim() || defaultMallOrigin(currentOrigin)
  const origin = raw.replace(/\/+$/, '')
  return `${origin}/s/${encodeURIComponent(shopCode)}`
}

function defaultMallOrigin(currentOrigin?: string): string {
  if (!currentOrigin) {
    return 'http://localhost:5174'
  }
  if (currentOrigin.includes(':5173')) {
    return currentOrigin.replace(':5173', ':5174')
  }
  return currentOrigin
}

/** 构造「全国统一运费」快捷运费模板请求体（金额单位为分）。 */
export function buildQuickFreightRequest(flatFeeYuan: number, freeThresholdYuan: number): FreightTemplateRequest {
  const firstFeeAmount = Math.max(0, Math.round(flatFeeYuan * 100))
  const freeThresholdAmount = Math.max(0, Math.round(freeThresholdYuan * 100))
  return {
    name: '全国统一运费',
    chargeType: 'BY_PIECE',
    freeThresholdAmount,
    rules: [
      {
        regionCodes: [],
        isDefault: true,
        firstUnit: 1,
        firstFeeAmount,
        additionalUnit: 1,
        additionalFeeAmount: 0,
        deliverable: true,
      },
    ],
  }
}
