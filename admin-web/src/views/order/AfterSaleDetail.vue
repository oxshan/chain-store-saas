<script setup lang="ts">
import { computed } from 'vue'
import { statusLabels } from '@/composables/useAfterSales'
import type { components } from '@/types/afterSale'
import { formatDateTime } from '@/utils/format'
import { formatYuan, shipmentTrackLabel, shipmentTrackTagType } from './order'

const props = defineProps<{ detail: components['schemas']['Detail'] }>()
const shipment = computed(() => props.detail.returnShipment)
</script>

<template>
  <article>
    <header>
      <strong>售后详情 · {{ detail.summary.afterSaleNo }}</strong>
      <el-tag>{{ statusLabels[detail.summary.status] }}</el-tag>
    </header>
    <dl>
      <dt>订单号</dt><dd>{{ detail.summary.orderNo }}</dd>
      <dt>申请时间</dt><dd>{{ formatDateTime(detail.summary.createdAt) }}</dd>
      <dt>申请原因</dt><dd>{{ detail.reason || '—' }}</dd>
      <template v-if="detail.description"><dt>补充说明</dt><dd>{{ detail.description }}</dd></template>
      <template v-if="detail.rejectReason"><dt>拒绝原因</dt><dd>{{ detail.rejectReason }}</dd></template>
      <template v-if="detail.reviewedAt"><dt>审核时间</dt><dd>{{ formatDateTime(detail.reviewedAt) }}</dd></template>
      <template v-if="detail.shippedAt"><dt>寄回时间</dt><dd>{{ formatDateTime(detail.shippedAt) }}</dd></template>
      <template v-if="detail.refundedAt"><dt>退款时间</dt><dd>{{ formatDateTime(detail.refundedAt) }}</dd></template>
    </dl>
    <section class="amounts">
      <strong>退款明细</strong>
      <p v-if="!detail.items.length">暂无商品明细</p>
      <div v-for="item in detail.items" :key="item.itemOrderId" class="item">
        <header><b>{{ item.title }} {{ item.specText }}</b><span>× {{ item.quantity }}</span></header>
        商品行实付 {{ formatYuan(item.orderItemPayAmount) }} · 本次退款 {{ formatYuan(item.refundAmount) }}
        · 退积分 {{ item.refundPoints }}
      </div>
      <strong class="total">
        退款合计 {{ formatYuan(detail.summary.refundAmount) }}（含运费 {{ formatYuan(detail.refundFreightAmount) }}）
        · 退积分 {{ detail.summary.refundPoints }}
      </strong>
    </section>
    <section v-if="shipment">
      <header>
        <strong>寄回物流 · {{ shipment.companyName }} {{ shipment.waybillNo }}</strong>
        <el-tag :type="shipmentTrackTagType(shipment)">{{ shipmentTrackLabel(shipment) }}</el-tag>
      </header>
      <el-timeline v-if="shipment.traces.length">
        <el-timeline-item
          v-for="(node, index) in shipment.traces"
          :key="node.id"
          :timestamp="formatDateTime(node.traceTime)"
          :type="index === 0 ? 'primary' : 'info'"
        >
          {{ node.areaName }} {{ node.context }}
        </el-timeline-item>
      </el-timeline>
      <p v-else>暂无寄回轨迹</p>
    </section>
    <section v-else-if="detail.summary.type === 'RETURN_REFUND'">暂无寄回运单</section>
  </article>
</template>

<style scoped>
article { font-size: 14px; line-height: 1.7; overflow-wrap: anywhere; }
header { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
header span { flex-shrink: 0; }
dl { display: grid; grid-template-columns: auto 1fr; gap: 6px 16px; }
dt { color: var(--el-text-color-secondary); }
dd { margin: 0; text-align: right; white-space: pre-wrap; }
section { margin-top: 12px; padding: 12px; background: var(--el-fill-color-light); border-radius: var(--el-border-radius-base); }
.amounts { background: var(--el-color-primary-light-9); }
.item { margin: 8px 0; padding-bottom: 8px; border-bottom: 1px solid var(--el-border-color-light); }
.total { color: var(--el-color-primary); }
.el-timeline { margin: 14px 0 0; padding-left: 4px; }
.el-timeline-item:last-child { padding-bottom: 0; }
</style>
