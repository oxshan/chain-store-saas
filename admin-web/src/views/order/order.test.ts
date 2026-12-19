import { describe, expect, it } from 'vitest'
import type { MerchantOrderDetail, OrderItemSummary } from '@/types/order'
import {
  buildOrderListQuery,
  buildOrderProgress,
  canShipOrder,
  createDefaultOrderFilters,
  formatAddress,
  formatPickupCodeDisplay,
  formatPickupSlot,
  formatYuan,
  initShipmentDraft,
  isAbnormalShipment,
  isPartialShipped,
  isSignedShipment,
  normalizePickupCodeInput,
  normalizeTrackBasicState,
  operateTypeLabel,
  operatorTypeLabel,
  orderShipSummary,
  orderStatusLabel,
  orderStatusTagType,
  pickupCodeStatusLabel,
  resolveOrderListInitialState,
  shipmentTrackLabel,
  shipmentTrackTagType,
  summarizeOrderItems,
  validateBuyerPhoneFilter,
  validatePickupCode,
  validateSellerRemark,
  validateShipmentDraft,
} from './order'

function makeItem(overrides: Partial<OrderItemSummary> = {}): OrderItemSummary {
  return {
    itemOrderId: '1001',
    productId: '2001',
    skuId: '3001',
    title: '柑橘伯爵鲜奶生日蛋糕',
    imageKey: null,
    imageUrl: null,
    specText: '6寸',
    quantity: 3,
    shippedQty: 1,
    remainingShipQty: 2,
    unitPrice: 12800,
    originalPrice: 15800,
    goodsAmount: 38400,
    promotionAmount: 2000,
    pointsAmount: 0,
    payAmount: 36400,
    status: 'PAID',
    statusEx: 'PARTIAL_SHIPPED',
    ...overrides,
  }
}

function makeDetail(overrides: Partial<MerchantOrderDetail> = {}): MerchantOrderDetail {
  return {
    shopOrderId: '9001',
    payOrderId: '8001',
    orderNo: 'JZ2026121516180042',
    status: 'PAID',
    statusEx: 'PARTIAL_SHIPPED',
    reverseStatus: null,
    fulfillmentType: 'EXPRESS',
    locationId: '501',
    locationName: '静安寺烘焙坊',
    pickupLocationId: null,
    pickupLocationName: null,
    pickupLocationAddress: null,
    pickupLocationPhone: null,
    customerId: '701',
    customerNickname: '林知夏',
    customerMaskedPhone: '138****8821',
    quantity: 3,
    goodsAmount: 38400,
    promotionAmount: 2000,
    pointsUsed: 0,
    pointsAmount: 0,
    freightAmount: 1000,
    payAmount: 37400,
    promotionSummary: null,
    pickupDate: null,
    pickupSlotStart: null,
    pickupSlotEnd: null,
    pickupOverdue: false,
    expectedShipDate: null,
    buyerRemark: null,
    sellerRemark: null,
    receiveType: null,
    cancelReason: null,
    createdAt: '2026-12-15T16:18:00+08:00',
    payTime: '2026-12-15T16:18:30+08:00',
    shipTime: null,
    receiveTime: null,
    completeTime: null,
    cancelTime: null,
    expiredAt: null,
    shippingAddress: null,
    pickupCode: null,
    items: [makeItem()],
    shipments: [],
    operateLogs: [],
    ...overrides,
  }
}

describe('order list query & filters', () => {
  it('builds tab-specific status and fulfillmentType query params', () => {
    const base = createDefaultOrderFilters()
    expect(buildOrderListQuery('ALL', base, 1, 20, null)).toEqual({
      pageNo: 1,
      pageSize: 20,
      status: undefined,
      fulfillmentType: undefined,
      locationId: undefined,
      orderNo: undefined,
      buyerPhone: undefined,
      createdFrom: undefined,
      createdTo: undefined,
      pickupOverdue: undefined,
    })

    expect(buildOrderListQuery('PAID_EXPRESS', base, 2, 10, '501')).toMatchObject({
      pageNo: 2,
      pageSize: 10,
      status: 'PAID',
      fulfillmentType: 'EXPRESS',
      locationId: '501',
    })

    expect(buildOrderListQuery('PAID_PICKUP', { ...base, pickupOverdue: true }, 1, 20, null)).toMatchObject({
      status: 'PAID',
      fulfillmentType: 'PICKUP',
      pickupOverdue: true,
    })
  })

  it('prefers explicit filter locationId over topbar store scope and trims text filters', () => {
    const filters = {
      ...createDefaultOrderFilters(),
      orderNo: '  JZ2026  ',
      buyerPhone: ' 13800138000 ',
      fulfillmentType: 'PICKUP' as const,
      locationId: '502',
      createdRange: ['2026-12-01', '2026-12-16'] as [string, string],
    }
    expect(buildOrderListQuery('ALL', filters, 1, 20, '501')).toEqual({
      pageNo: 1,
      pageSize: 20,
      status: undefined,
      fulfillmentType: 'PICKUP',
      locationId: '502',
      orderNo: 'JZ2026',
      buyerPhone: '13800138000',
      createdFrom: '2026-12-01',
      createdTo: '2026-12-16',
      pickupOverdue: undefined,
    })
  })

  it('validates buyer phone filter as empty or 11-digit mobile', () => {
    expect(validateBuyerPhoneFilter('')).toBe('')
    expect(validateBuyerPhoneFilter('13800138000')).toBe('')
    expect(validateBuyerPhoneFilter('1380013')).not.toBe('')
    expect(validateBuyerPhoneFilter('23800138000')).not.toBe('')
  })

  it('resolves initial tab and filters from route query params', () => {
    expect(resolveOrderListInitialState({ fulfillmentType: 'EXPRESS', status: 'PAID', locationId: '501' }, ['501', '502'])).toEqual({
      tab: 'PAID_EXPRESS',
      filters: { ...createDefaultOrderFilters(), fulfillmentType: 'EXPRESS', locationId: '501' },
    })

    expect(
      resolveOrderListInitialState({ fulfillmentType: 'PICKUP', status: 'PAID', pickupOverdue: 'true' }, ['501']),
    ).toEqual({
      tab: 'PAID_PICKUP',
      filters: { ...createDefaultOrderFilters(), fulfillmentType: 'PICKUP', pickupOverdue: true },
    })

    // Ignores unauthorized locationId outside allowed store scope
    expect(resolveOrderListInitialState({ status: 'SHIPPED', locationId: '999' }, ['501'])).toEqual({
      tab: 'SHIPPED',
      filters: createDefaultOrderFilters(),
    })
  })
})

describe('partial shipment draft and anti-overshipment validation', () => {
  it('initializes only items with remainingShipQty > 0', () => {
    const items = [
      makeItem({ itemOrderId: '1', quantity: 2, shippedQty: 2, remainingShipQty: 0 }),
      makeItem({ itemOrderId: '2', title: '黄油可颂礼盒', quantity: 3, shippedQty: 1, remainingShipQty: 2 }),
    ]
    const drafts = initShipmentDraft(items)
    expect(drafts).toHaveLength(1)
    expect(drafts[0]).toMatchObject({
      itemOrderId: '2',
      remainingShipQty: 2,
      selected: true,
      shipQty: 2,
    })
  })

  it('validates shipment payload and blocks overshipment', () => {
    const drafts = initShipmentDraft([
      makeItem({ itemOrderId: '10', title: '蛋糕', quantity: 3, shippedQty: 1, remainingShipQty: 2 }),
      makeItem({ itemOrderId: '11', title: '可颂', quantity: 2, shippedQty: 0, remainingShipQty: 2 }),
    ])

    // 正常分包：第一件发 1 件，第二件不勾选（留到下一包裹）
    drafts[0].shipQty = 1
    drafts[1].selected = false
    expect(validateShipmentDraft('SF', ' SF1682930485120 ', drafts)).toEqual({
      payload: {
        companyCode: 'SF',
        waybillNo: 'SF1682930485120',
        items: [{ itemOrderId: '10', quantity: 1 }],
      },
    })

    // 超发拦截
    drafts[0].shipQty = 3
    expect(validateShipmentDraft('SF', 'SF1682930485120', drafts)).toEqual({
      error: '商品「蛋糕」本次发货数量不能超过剩余可发数量（2）',
    })

    // 数量非法
    drafts[0].shipQty = 0
    expect(validateShipmentDraft('SF', 'SF1682930485120', drafts)).toHaveProperty('error')

    // 未勾选商品
    drafts[0].selected = false
    expect(validateShipmentDraft('SF', 'SF1682930485120', drafts)).toEqual({
      error: '请至少勾选一件待发商品',
    })

    // 缺少快递公司或运单号
    drafts[0].selected = true
    drafts[0].shipQty = 1
    expect(validateShipmentDraft('', 'SF123', drafts)).toEqual({ error: '请选择快递公司' })
    expect(validateShipmentDraft('SF', '   ', drafts)).toEqual({ error: '请填写运单号' })
    expect(validateShipmentDraft('SF', 'A'.repeat(65), drafts)).toEqual({ error: '运单号最长 64 位' })
  })

  it('computes ship summary and canShipOrder accurately', () => {
    const items = [
      makeItem({ quantity: 2, shippedQty: 1, remainingShipQty: 1 }),
      makeItem({ itemOrderId: '1002', quantity: 1, shippedQty: 1, remainingShipQty: 0 }),
    ]
    expect(orderShipSummary(items)).toEqual({ totalQty: 3, shippedQty: 2, remainingQty: 1 })
    expect(canShipOrder({ fulfillmentType: 'EXPRESS', status: 'PAID', items })).toBe(true)
    expect(canShipOrder({ fulfillmentType: 'PICKUP', status: 'PAID', items })).toBe(false)
    expect(canShipOrder({ fulfillmentType: 'EXPRESS', status: 'SHIPPED', items })).toBe(false)
    expect(
      canShipOrder({
        fulfillmentType: 'EXPRESS',
        status: 'PAID',
        items: [makeItem({ quantity: 2, shippedQty: 2, remainingShipQty: 0 })],
      }),
    ).toBe(false)
  })
})

describe('pickup code validation & formatting', () => {
  it('normalizes scanner whitespace/hyphens and validates 12 digits', () => {
    expect(normalizePickupCodeInput('8492 6105 3321')).toBe('849261053321')
    expect(normalizePickupCodeInput('8492-6105-3321\n')).toBe('849261053321')
    expect(validatePickupCode('8492 6105 3321')).toEqual({ code: '849261053321' })
    expect(validatePickupCode('')).toEqual({ error: '请输入 12 位核销码' })
    expect(validatePickupCode('84926105')).toEqual({ error: '核销码必须为 12 位数字' })
    expect(validatePickupCode('84926105abcd')).toEqual({ error: '核销码必须为 12 位数字' })
  })

  it('formats 12-digit code in groups of 4', () => {
    expect(formatPickupCodeDisplay('849261053321')).toBe('8492 6105 3321')
    expect(formatPickupCodeDisplay('8492****3321')).toBe('8492****3321')
    expect(formatPickupCodeDisplay(null)).toBe('—')
  })
})

describe('seller remark, labels, progress, and abnormal shipment', () => {
  it('validates seller remark length', () => {
    expect(validateSellerRemark('  加冰袋  ')).toEqual({ sellerRemark: '加冰袋' })
    expect(validateSellerRemark('')).toEqual({ sellerRemark: '' })
    expect(validateSellerRemark('字'.repeat(256))).toEqual({ error: '卖家备注不能超过 255 个字符' })
  })

  it('detects abnormal shipments and maps track tag types', () => {
    expect(normalizeTrackBasicState('301')).toBe('3')
    expect(normalizeTrackBasicState('14')).toBe('4')
    expect(normalizeTrackBasicState('205')).toBe('2')
    expect(normalizeTrackBasicState('1001')).toBe('0')

    expect(isAbnormalShipment({ trackState: '2', trackStateName: '疑难件' })).toBe(true)
    expect(isAbnormalShipment({ trackState: '4', trackStateName: '退签' })).toBe(true)
    expect(isAbnormalShipment({ trackState: '6', trackStateName: '退回' })).toBe(true)
    expect(isAbnormalShipment({ trackState: '14', trackStateName: '拒签' })).toBe(true)
    expect(isAbnormalShipment({ trackState: '201', trackStateName: null })).toBe(true)
    expect(isAbnormalShipment({ trackState: '0', trackStateName: '退回中' })).toBe(true)
    expect(isAbnormalShipment({ trackState: '3', trackStateName: '已签收' })).toBe(false)

    expect(isSignedShipment({ trackState: '301', trackStateName: '本人签收', signedAt: null })).toBe(true)
    expect(isSignedShipment({ trackState: '4', trackStateName: '退签', signedAt: null })).toBe(false)

    expect(shipmentTrackTagType({ trackState: '2', trackStateName: '疑难件', signedAt: null })).toBe('danger')
    expect(shipmentTrackTagType({ trackState: '6', trackStateName: '退回', signedAt: null })).toBe('danger')
    expect(shipmentTrackTagType({ trackState: '3', trackStateName: '已签收', signedAt: '2026-12-16T11:20:00+08:00' })).toBe('success')
    expect(shipmentTrackTagType({ trackState: '0', trackStateName: '在途', signedAt: null })).toBe('primary')
    expect(shipmentTrackTagType({ trackState: null, trackStateName: null, signedAt: null })).toBe('info')

    expect(shipmentTrackLabel({ trackState: '3', trackStateName: null })).toBe('已签收')
    expect(shipmentTrackLabel({ trackState: '6', trackStateName: null })).toBe('退回')
    expect(shipmentTrackLabel({ trackState: '4', trackStateName: '拒签' })).toBe('拒签')
    expect(shipmentTrackLabel({ trackState: null, trackStateName: null })).toBe('已发货')
  })

  it('builds progress steps for express, pickup, and canceled orders', () => {
    const expressPartial = buildOrderProgress(makeDetail({ fulfillmentType: 'EXPRESS', status: 'PAID', statusEx: 'PARTIAL_SHIPPED' }))
    expect(expressPartial.steps.map((s) => s.title)).toEqual(['提交订单', '买家付款', '部分发货', '确认收货', '交易完成'])
    expect(expressPartial.activeIndex).toBe(1)

    const pickupDone = buildOrderProgress(
      makeDetail({
        fulfillmentType: 'PICKUP',
        status: 'COMPLETED',
        statusEx: null,
        completeTime: '2026-12-16T10:15:00+08:00',
        pickupCode: { pickupCodeId: '1', maskedCode: '8492****3321', status: 'USED', verifiedBy: '10', verifiedAt: '2026-12-16T10:15:00+08:00' },
      }),
    )
    expect(pickupDone.steps.map((s) => s.title)).toEqual(['提交订单', '买家付款', '到店核销', '交易完成'])
    expect(pickupDone.activeIndex).toBe(3)

    const canceled = buildOrderProgress(makeDetail({ status: 'CANCELED', cancelTime: '2026-12-15T16:48:00+08:00' }))
    expect(canceled.steps.map((s) => s.title)).toEqual(['提交订单', '订单已取消'])
    expect(canceled.activeIndex).toBe(1)
  })

  it('formats money, slots, addresses, and labels cleanly', () => {
    expect(formatYuan(23200)).toBe('¥232.00')
    expect(formatYuan(null)).toBe('¥0.00')
    expect(formatPickupSlot('2026-12-16', '10:00:00', '11:00:00')).toBe('2026-12-16 10:00-11:00')
    expect(formatPickupSlot(null, null, null)).toBe('—')
    expect(
      formatAddress({
        name: '林知夏',
        phone: '138****8821',
        province: '上海市',
        city: '上海市',
        district: '静安区',
        street: '南京西路街道',
        detail: '恒隆广场 1 座',
      }),
    ).toBe('上海市 上海市 静安区 南京西路街道 恒隆广场 1 座')
    expect(orderStatusLabel('PAID', 'EXPRESS')).toBe('待发货')
    expect(orderStatusLabel('PAID', 'PICKUP')).toBe('待自提')
    expect(orderStatusTagType('PAID', 'EXPRESS')).toBe('warning')
    expect(orderStatusTagType('PAID', 'PICKUP')).toBe('primary')
    expect(isPartialShipped('PAID', 'PARTIAL_SHIPPED')).toBe(true)
    expect(isPartialShipped('SHIPPED', 'PARTIAL_SHIPPED')).toBe(false)
    expect(summarizeOrderItems([makeItem()])).toBe('柑橘伯爵鲜奶生日蛋糕（6寸） ×3')
    expect(pickupCodeStatusLabel('UNUSED')).toBe('待核销')
    expect(operateTypeLabel('PARTIAL_SHIP')).toBe('分包发货')
    expect(operateTypeLabel('SIGNED_SHORTEN_CONFIRM')).toBe('签收缩短确认收货')
    expect(operateTypeLabel('AUTO_CONFIRM_RECEIVE')).toBe('自动确认收货')
    expect(operatorTypeLabel('STAFF')).toBe('商家员工')
  })
})
