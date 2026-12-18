<script setup lang="ts">
import { computed } from 'vue'
import type { components } from '@/types/afterSale'
import { formatYuan } from './order'

const props = defineProps<{
  modelValue: boolean
  detail: components['schemas']['Detail']
  submitting: boolean
  submitError: string
}>()

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  close: []
  submit: []
}>()

const visible = computed({
  get: () => props.modelValue,
  set: (value: boolean) => {
    if (!value && props.submitting) return
    emit('update:modelValue', value)
    if (!value) emit('close')
  },
})

const shipmentText = computed(() => {
  const shipment = props.detail.returnShipment
  if (!shipment) return ''
  return [shipment.companyName, shipment.waybillNo].filter(Boolean).join(' ')
})
</script>

<template>
  <el-dialog
    v-model="visible"
    title="确认收货并退款"
    width="520px"
    :close-on-click-modal="false"
    :close-on-press-escape="!submitting"
    :show-close="!submitting"
  >
    <div class="confirm-body">
      <el-alert
        type="warning"
        title="确认收货后将立即发起退款，操作不可撤销"
        :closable="false"
        show-icon
      />

      <dl class="confirm-summary">
        <dt>售后单号</dt>
        <dd><strong>{{ detail.summary.afterSaleNo }}</strong></dd>
        <dt>订单号</dt>
        <dd>{{ detail.summary.orderNo }}</dd>
        <dt>退款金额</dt>
        <dd>
          <strong class="refund-amount">{{ formatYuan(detail.summary.refundAmount) }}</strong>
          <span class="freight-note">（含运费 {{ formatYuan(detail.refundFreightAmount) }}）</span>
        </dd>
        <dt>退还积分</dt>
        <dd>{{ detail.summary.refundPoints }} 积分</dd>
        <template v-if="shipmentText">
          <dt>寄回物流</dt>
          <dd>{{ shipmentText }}</dd>
        </template>
      </dl>

      <el-alert v-if="submitError" type="error" :title="submitError" :closable="false" show-icon />
    </div>

    <template #footer>
      <el-button :disabled="submitting" @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="submitting" :disabled="submitting" @click="emit('submit')">
        确认收货并退款
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.confirm-body {
  display: grid;
  gap: 14px;
}
.confirm-summary {
  display: grid;
  grid-template-columns: auto 1fr;
  gap: 8px 16px;
  margin: 0;
  padding: 12px 14px;
  border-radius: var(--el-border-radius-base);
  background: var(--el-fill-color-light);
  border: 1px solid var(--el-border-color-lighter);
  font-size: 14px;
  line-height: 1.6;
  overflow-wrap: anywhere;
}
.confirm-summary dt {
  color: var(--el-text-color-secondary);
}
.confirm-summary dd {
  margin: 0;
  text-align: right;
  color: var(--el-text-color-primary);
}
.refund-amount {
  color: var(--el-color-primary);
}
.freight-note {
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
</style>
