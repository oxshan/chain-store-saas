<script setup lang="ts">
import { computed } from 'vue'
import { RETURN_ADDRESS_MAX_LENGTH } from '@/composables/useAfterSales'

const props = defineProps<{
  modelValue: boolean
  afterSaleNo: string
  returnAddress: string
  trimmedLength: number
  validationError: string
  submitting: boolean
  submitError: string
}>()

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  'update:returnAddress': [value: string]
  blur: []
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

const address = computed({
  get: () => props.returnAddress,
  set: (value: string) => emit('update:returnAddress', value),
})

const overLimit = computed(() => props.trimmedLength > RETURN_ADDRESS_MAX_LENGTH)
</script>

<template>
  <el-dialog
    v-model="visible"
    title="同意退货"
    width="520px"
    :close-on-click-modal="false"
    :close-on-press-escape="!submitting"
    :show-close="!submitting"
  >
    <div class="approve-meta">
      <div>售后单号：<strong>{{ afterSaleNo }}</strong></div>
      <p>同意后状态将变为「待顾客寄回」，顾客会按此退货地址寄回商品，当前不会触发退款。</p>
    </div>

    <form class="approve-form" @submit.prevent="emit('submit')">
      <label class="field-label" for="after-sale-return-address">
        退货地址 <span class="required">*</span>
      </label>
      <el-input
        id="after-sale-return-address"
        v-model="address"
        type="textarea"
        :rows="4"
        :disabled="submitting"
        :aria-invalid="!!validationError"
        aria-label="退货地址"
        placeholder="请填写退货收件人、联系电话及详细收货地址（必填，最多 255 个字符）"
        @blur="emit('blur')"
      />
      <div class="field-footer">
        <small v-if="validationError" class="field-error" role="alert">{{ validationError }}</small>
        <small v-else class="field-hint">提交时将自动去除首尾空白</small>
        <span class="char-count" :class="{ over: overLimit }">
          {{ trimmedLength }} / {{ RETURN_ADDRESS_MAX_LENGTH }}
        </span>
      </div>
      <el-alert v-if="submitError" type="error" :title="submitError" :closable="false" show-icon />
    </form>

    <template #footer>
      <el-button :disabled="submitting" @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="submitting" :disabled="submitting" @click="emit('submit')">
        确认同意退货
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.approve-meta {
  padding: 10px 12px;
  border-radius: var(--el-border-radius-base);
  background: var(--cs-banner-bg);
  border: 1px solid var(--cs-banner-border);
  font-size: 13px;
  line-height: 1.6;
  margin-bottom: 14px;
}
.approve-meta p {
  margin: 4px 0 0;
  color: var(--el-text-color-secondary);
}
.approve-form {
  display: grid;
  gap: 8px;
}
.field-label {
  font-size: 14px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}
.required {
  color: var(--el-color-danger);
}
.field-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  min-height: 20px;
}
.field-error {
  color: var(--el-color-danger);
}
.field-hint {
  color: var(--el-text-color-secondary);
}
.char-count {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  flex-shrink: 0;
}
.char-count.over {
  color: var(--el-color-danger);
  font-weight: 600;
}
</style>
