<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { platformApi, type Plan, type PlanAssignment } from '@/api/platform'
import { defaultExpireDate, endOfDay, formatDate, today } from '@/utils/format'

// 选择套餐与有效期：审核通过、更换套餐 / 续期共用。
const props = defineProps<{
  modelValue: boolean
  title: string
  confirmText: string
  submitting: boolean
  /** 当前套餐（更换时传入，用于默认选中和展示） */
  currentPlanId?: string | null
  currentPlanName?: string | null
  currentExpireAt?: string | null
  /** 当前用量（更换时传入，用于降配超限提醒） */
  locationCount?: number | null
  productCount?: number | null
  hint?: string
}>()
const emit = defineEmits<{ 'update:modelValue': [value: boolean]; confirm: [assignment: PlanAssignment] }>()

const plans = ref<Plan[]>([])
const loading = ref(false)
const planId = ref('')
const expireDate = ref('')

watch(
  () => props.modelValue,
  async (open) => {
    if (!open) {
      return
    }
    planId.value = ''
    // 默认有效期：一年后；续期时如果当前有效期更晚，就保持当前有效期
    expireDate.value = defaultExpireDate(props.currentExpireAt)
    loading.value = true
    try {
      plans.value = (await platformApi.plans({ status: 'ACTIVE', pageSize: 100 })).list
      if (props.currentPlanId && plans.value.some((p) => p.id === props.currentPlanId)) {
        planId.value = props.currentPlanId
      }
    } finally {
      loading.value = false
    }
  },
)

const target = computed(() => plans.value.find((p) => p.id === planId.value))
/** 降配超限：当前用量超过目标套餐上限 */
const overLimit = computed(() => {
  const plan = target.value
  if (!plan) {
    return ''
  }
  const parts: string[] = []
  if (props.locationCount != null && props.locationCount > plan.maxStores) {
    parts.push(`当前 ${props.locationCount} 家门店 / 仓库，超出新套餐上限 ${plan.maxStores} 家`)
  }
  if (props.productCount != null && props.productCount > plan.maxProducts) {
    parts.push(`当前 ${props.productCount} 个商品，超出新套餐上限 ${plan.maxProducts} 个`)
  }
  return parts.length ? `${parts.join('；')}。更换后存量保留正常经营，但不能再新增，需停用至上限以内或升级套餐。` : ''
})
const canSubmit = computed(() => !!planId.value && /^\d{4}-\d{2}-\d{2}$/.test(expireDate.value ?? ''))
const disablePast = (date: Date) => {
  const y = date.getFullYear()
  const m = String(date.getMonth() + 1).padStart(2, '0')
  const d = String(date.getDate()).padStart(2, '0')
  return `${y}-${m}-${d}` < today()
}

function confirm() {
  emit('confirm', { planId: planId.value, planExpireAt: endOfDay(expireDate.value) })
}
</script>

<template>
  <el-dialog :model-value="modelValue" :title="title" width="520px" @update:model-value="emit('update:modelValue', $event)">
    <div v-if="currentPlanName" class="current">
      当前套餐：<b>{{ currentPlanName }}</b>（至 {{ formatDate(currentExpireAt) }}）
    </div>
    <el-form v-loading="loading" label-position="top">
      <el-form-item label="套餐" required>
        <el-select v-model="planId" placeholder="请选择套餐" style="width: 100%" no-data-text="没有启用的套餐，请先到「套餐」里新建">
          <el-option
            v-for="plan in plans"
            :key="plan.id"
            :value="plan.id"
            :label="`${plan.name}（上限 ${plan.maxStores} 店 / ${plan.maxProducts} 商品）`"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="套餐有效期至" required>
        <el-date-picker
          v-model="expireDate"
          type="date"
          value-format="YYYY-MM-DD"
          :disabled-date="disablePast"
          :clearable="false"
          style="width: 100%"
        />
      </el-form-item>
    </el-form>
    <el-alert v-if="overLimit" type="warning" :closable="false" title="降配超限提醒" :description="overLimit" show-icon />
    <el-alert v-else-if="hint" type="info" :closable="false" :title="hint" />
    <template #footer>
      <el-button @click="emit('update:modelValue', false)">取消</el-button>
      <el-button type="primary" :disabled="!canSubmit" :loading="submitting" @click="confirm">{{ confirmText }}</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.current {
  margin-bottom: 16px;
  padding: 10px 12px;
  border-radius: 6px;
  background: var(--el-bg-color-page);
  color: var(--el-text-color-regular);
  font-size: 13px;
}
</style>
