import { createSSRApp, defineComponent, h } from 'vue'
import { renderToString } from 'vue/server-renderer'
import { describe, expect, it, vi } from 'vitest'
import type { LogisticsCompany, OrderItemSummary } from '@/types/order'

vi.mock('@/api', () => ({ ApiError: class ApiError extends Error {} }))
vi.mock('@/api/order', () => ({ orderApi: { createShipment: vi.fn() } }))

import ShipmentDialog from './ShipmentDialog.vue'

function makeItem(overrides: Partial<OrderItemSummary> = {}): OrderItemSummary {
  return {
    itemOrderId: '9001',
    productId: '501',
    skuId: '601',
    title: '手工坚果礼盒',
    imageKey: null,
    imageUrl: null,
    specText: '默认规格',
    quantity: 2,
    shippedQty: 0,
    remainingShipQty: 2,
    unitPrice: 6800,
    originalPrice: 6800,
    goodsAmount: 13600,
    promotionAmount: 0,
    pointsAmount: 0,
    payAmount: 13600,
    status: 'PAID',
    statusEx: null,
    ...overrides,
  }
}

const COMPANIES: LogisticsCompany[] = [
  { code: 'SF', name: '顺丰速运', providerCode: 'shunfeng' },
  { code: 'ZTO', name: '中通快递', providerCode: 'zhongtong' },
]

describe('ShipmentDialog', () => {
  it('首次挂载即 modelValue=true 时应立即初始化待发商品与默认快递公司（修复列表快捷发货首次空白）', async () => {
    const Host = defineComponent({
      setup() {
        return () =>
          h(ShipmentDialog, {
            modelValue: true,
            shopOrderId: '3001',
            orderNo: '202612190847230001',
            nextPackageSeq: 1,
            items: [makeItem()],
            companies: COMPANIES,
          })
      },
    })

    const app = createSSRApp(Host)
    app.component('ElDialog', {
      props: ['modelValue', 'title'],
      template: '<div class="el-dialog" v-if="modelValue"><slot /><slot name="footer" /></div>',
    })
    app.component('ElCheckbox', { props: ['modelValue'], template: '<input type="checkbox" :checked="modelValue" />' })
    app.component('ElInputNumber', { props: ['modelValue'], template: '<input type="number" :value="modelValue" />' })
    app.component('ElForm', { template: '<form><slot /></form>' })
    app.component('ElFormItem', { props: ['label'], template: '<div><slot /></div>' })
    app.component('ElSelect', { props: ['modelValue'], template: '<select :data-value="modelValue"><slot /></select>' })
    app.component('ElOption', { props: ['label', 'value'], template: '<option :value="value">{{ label }}</option>' })
    app.component('ElInput', { props: ['modelValue'], template: '<input :value="modelValue" />' })
    app.component('ElButton', { props: ['disabled'], template: '<button :disabled="disabled"><slot /></button>' })
    app.component('ElAlert', { props: ['title'], template: '<div>{{ title }}</div>' })
    app.component('ElEmpty', { props: ['description'], template: '<div class="empty">{{ description }}</div>' })

    const html = await renderToString(app)
    expect(html).toContain('手工坚果礼盒')
    expect(html).toContain('剩余待发共 2 件 · 本次已选 2 件')
    expect(html).toContain('data-value="SF"')
    expect(html).not.toContain('当前没有剩余待发商品')
  })
})
