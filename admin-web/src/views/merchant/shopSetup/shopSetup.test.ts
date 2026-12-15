import { describe, expect, it } from 'vitest'
import type { ShopSetupProgress } from '@/types/shopSetup'
import { buildMallShopUrl, buildQuickFreightRequest, pendingStepTitles, progressPercent, resolveInitialStep, visibleSteps } from './shopSetup'

function sampleProgress(overrides: Partial<ShopSetupProgress> = {}): ShopSetupProgress {
  return {
    merchantId: '1001',
    shopCode: 'JZDG01',
    shopName: '橘子蛋糕',
    logoKey: null,
    logoUrl: null,
    storageEnabled: false,
    businessMode: 'CHAIN',
    inventoryMode: 'PER_STORE',
    inventoryModeLocked: false,
    expressEnabled: true,
    pickupEnabled: true,
    activeStoreCount: 0,
    hasHqWarehouse: false,
    primaryStore: null,
    freightTemplateCount: 0,
    completed: false,
    completedStepCount: 1,
    totalStepCount: 5,
    currentStep: 'INVENTORY_MODE',
    steps: [
      { code: 'BUSINESS_INFO', title: '经营信息', description: '', applicable: true, required: true, completed: true, summary: '橘子蛋糕' },
      { code: 'INVENTORY_MODE', title: '库存模式', description: '', applicable: true, required: true, completed: false, summary: '待选择' },
      { code: 'FULFILLMENT', title: '履约方式', description: '', applicable: true, required: true, completed: true, summary: '快递+自提' },
      { code: 'STORE', title: '门店设置', description: '', applicable: true, required: true, completed: false, summary: '待创建' },
      { code: 'FREIGHT_TEMPLATE', title: '运费模板', description: '', applicable: true, required: true, completed: false, summary: '待创建' },
    ],
    ...overrides,
  }
}

describe('shopSetup helpers', () => {
  it('hides inventory mode step for single store merchants', () => {
    const single = sampleProgress({ businessMode: 'SINGLE', currentStep: 'FULFILLMENT' })
    expect(visibleSteps(single).map((s) => s.code)).toEqual(['BUSINESS_INFO', 'FULFILLMENT', 'STORE', 'FREIGHT_TEMPLATE'])
  })

  it('resolves initial step and pending titles', () => {
    const progress = sampleProgress()
    expect(resolveInitialStep(progress)).toBe('INVENTORY_MODE')
    expect(pendingStepTitles(progress)).toBe('库存模式、门店设置、运费模板')
    expect(progressPercent(progress)).toBe(20)
  })

  it('builds mall shop url for dev and configured origin', () => {
    expect(buildMallShopUrl('JZDG01', 'https://mall.chainstore.cn/')).toBe('https://mall.chainstore.cn/s/JZDG01')
    expect(buildMallShopUrl('JZDG01', '', 'http://localhost:5173')).toBe('http://localhost:5174/s/JZDG01')
  })

  it('builds quick uniform freight template in cents', () => {
    const req = buildQuickFreightRequest(8, 99)
    expect(req.name).toBe('全国统一运费')
    expect(req.chargeType).toBe('BY_PIECE')
    expect(req.freeThresholdAmount).toBe(9900)
    expect(req.rules).toHaveLength(1)
    expect(req.rules[0].isDefault).toBe(true)
    expect(req.rules[0].firstFeeAmount).toBe(800)
  })
})
