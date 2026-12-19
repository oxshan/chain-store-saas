<script setup lang="ts">
import { ElMessage } from 'element-plus'
import { computed, ref, watch } from 'vue'
import { ApiError, type ValidationErrors } from '@/api'
import { orderApi } from '@/api/order'
import type { LogisticsCompany, OrderItemSummary, OrderShipmentRsp } from '@/types/order'
import { initShipmentDraft, validateShipmentDraft, type ShipmentItemDraft } from './order'

const props = defineProps<{
  modelValue: boolean
  shopOrderId: string
  orderNo: string
  nextPackageSeq: number
  items: OrderItemSummary[]
  companies: LogisticsCompany[]
}>()

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  shipped: [result: OrderShipmentRsp]
}>()

const drafts = ref<ShipmentItemDraft[]>([])
const companyCode = ref('')
const waybillNo = ref('')
const submitting = ref(false)
const submitError = ref('')
let idempotencyKey = ''

const visible = computed({
  get: () => props.modelValue,
  set: (v: boolean) => emit('update:modelValue', v),
})

const selectedCount = computed(() =>
  drafts.value.reduce((sum, d) => (d.selected ? sum + (Number.isInteger(d.shipQty) ? d.shipQty : 0) : sum), 0),
)

const totalRemaining = computed(() => drafts.value.reduce((sum, d) => sum + d.remainingShipQty, 0))

function resetForm() {
  drafts.value = initShipmentDraft(props.items)
  companyCode.value = props.companies[0]?.code ?? ''
  waybillNo.value = ''
  submitError.value = ''
  idempotencyKey = crypto.randomUUID()
}

watch(
  () => props.modelValue,
  (open) => {
    if (open) {
      resetForm()
    }
  },
  { immediate: true },
)

watch(
  () => props.companies,
  (list) => {
    if (props.modelValue && !companyCode.value && list.length > 0) {
      companyCode.value = list[0].code
    }
  },
)

async function submit() {
  const checked = validateShipmentDraft(companyCode.value, waybillNo.value, drafts.value)
  if ('error' in checked) {
    submitError.value = checked.error
    return
  }
  submitError.value = ''
  submitting.value = true
  try {
    const result = await orderApi.createShipment(props.shopOrderId, checked.payload, idempotencyKey)
    visible.value = false
    ElMessage.success(
      result.allShipped
        ? `包裹 ${result.packageSeq} 已发出，本订单商品已全部发货`
        : `包裹 ${result.packageSeq} 已发出，剩余商品可继续分包发货`,
    )
    emit('shipped', result)
  } catch (e) {
    if (e instanceof ApiError) {
      const errors = (e.data as ValidationErrors | null)?.errors
      submitError.value = errors?.length ? errors.map((x) => x.message).join('；') : e.message
      // 业务失败不会生效，下次重试换新的幂等键
      idempotencyKey = crypto.randomUUID()
    } else {
      throw e
    }
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <el-dialog
    v-model="visible"
    :title="nextPackageSeq > 1 ? `继续发新包裹（包裹 ${nextPackageSeq}）` : '订单发货（支持分包）'"
    width="620px"
    :close-on-click-modal="false"
  >
    <div class="ship-meta">
      <span>订单号：<strong>{{ orderNo }}</strong></span>
      <span class="meta-tip">剩余待发共 {{ totalRemaining }} 件 · 本次已选 {{ selectedCount }} 件</span>
    </div>

    <div class="ship-section-title">选择本次发出的商品与数量</div>
    <div v-if="drafts.length" class="draft-list">
      <div v-for="item in drafts" :key="item.itemOrderId" class="draft-row" :class="{ unselected: !item.selected }">
        <el-checkbox v-model="item.selected" class="draft-check" />
        <div class="draft-info">
          <div class="draft-title">{{ item.title }}</div>
          <div class="draft-sub">
            <span v-if="item.specText">{{ item.specText }} · </span>
            购买 {{ item.quantity }} 件 · 已发 {{ item.shippedQty }} 件 · 剩余可发 {{ item.remainingShipQty }} 件
          </div>
        </div>
        <div class="draft-qty">
          <span class="qty-label">本次发</span>
          <el-input-number
            v-model="item.shipQty"
            :min="1"
            :max="item.remainingShipQty"
            :step="1"
            :precision="0"
            :disabled="!item.selected"
            size="small"
            controls-position="right"
          />
        </div>
      </div>
    </div>
    <el-empty v-else description="当前没有剩余待发商品" :image-size="60" />

    <el-form label-width="88px" class="ship-form" @submit.prevent="submit">
      <el-form-item label="快递公司" required>
        <el-select v-model="companyCode" filterable placeholder="请选择启用的快递公司" style="width: 100%">
          <el-option v-for="c in companies" :key="c.code" :value="c.code" :label="`${c.name}（${c.code}）`" />
        </el-select>
      </el-form-item>
      <el-form-item label="运单号" required>
        <el-input v-model="waybillNo" maxlength="64" clearable placeholder="请输入快递运单号" />
      </el-form-item>
      <el-alert v-if="submitError" type="error" :closable="false" show-icon :title="submitError" />
    </el-form>

    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="submitting" :disabled="!drafts.length" @click="submit">
        确认发出包裹 {{ nextPackageSeq }}
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.ship-meta {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 10px 12px;
  border-radius: 6px;
  background: var(--cs-banner-bg);
  border: 1px solid var(--cs-banner-border);
  font-size: 13px;
  margin-bottom: 14px;
}
.meta-tip {
  color: var(--el-color-primary);
  font-weight: 500;
}
.ship-section-title {
  font-size: 13px;
  font-weight: 600;
  color: var(--el-text-color-primary);
  margin-bottom: 8px;
}
.draft-list {
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
  overflow: hidden;
  margin-bottom: 16px;
}
.draft-row {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px 12px;
  border-bottom: 1px solid var(--el-border-color-lighter);
  background: var(--el-color-white);
}
.draft-row:last-child {
  border-bottom: 0;
}
.draft-row.unselected {
  opacity: 0.55;
  background: var(--el-fill-color-lighter);
}
.draft-info {
  flex: 1;
  min-width: 0;
}
.draft-title {
  font-size: 13px;
  font-weight: 500;
  color: var(--el-text-color-primary);
}
.draft-sub {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  margin-top: 2px;
}
.draft-qty {
  display: flex;
  align-items: center;
  gap: 6px;
  flex: none;
}
.qty-label {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.ship-form {
  margin-top: 4px;
}
</style>
