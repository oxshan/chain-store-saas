<script setup lang="ts">
import { onBeforeUnmount, ref } from 'vue'
import { listCompanies, registerReturn, type ReturnShipment } from '@/api/afterSale'
import { ApiError } from '@/api/http'
import { getToken } from '@/api/session'
import { useOrderLoad } from '@/composables/useOrderLoad'

const props = defineProps<{ shopCode: string; id: string }>()
const emit = defineEmits<{ submitted: [] }>()
const { data: companies, loading, error, retry } = useOrderLoad(
  () => props.shopCode, (_, signal) => listCompanies(signal),
)
const companyCode = ref('')
const waybillNo = ref('')
const saving = ref(false)
const message = ref('')
const owner = getToken()
let attempt: { body: ReturnShipment; key: string } | undefined
let disposed = false
onBeforeUnmount(() => { disposed = true })

async function submit() {
  if (disposed || saving.value || !owner || owner !== getToken()) return
  const body = { companyCode: companyCode.value, waybillNo: waybillNo.value.trim() }
  if (!companies.value?.some(company => company.code === body.companyCode)) {
    message.value = '请选择物流公司'
    return
  }
  if (!body.waybillNo || body.waybillNo.length > 64) {
    message.value = '请填写 1 至 64 个字符的寄回运单号'
    return
  }
  saving.value = true
  message.value = ''
  try {
    if (attempt?.body.companyCode !== body.companyCode || attempt.body.waybillNo !== body.waybillNo) {
      attempt = { body, key: crypto.randomUUID() }
    }
    await registerReturn(props.shopCode, props.id, body, attempt.key)
    if (!disposed && owner === getToken()) emit('submitted')
  } catch (reason) {
    message.value = reason instanceof ApiError ? reason.message : '登记失败，请重试'
    saving.value = false
  }
}
</script>

<template>
  <van-loading v-if="loading">加载物流公司</van-loading>
  <div v-else-if="!companies?.length">
    <p>{{ error || '暂无可选物流公司' }}</p>
    <van-button size="small" round @click="retry">重新加载</van-button>
  </div>
  <form v-else @submit.prevent="submit">
    <label>物流公司
      <select v-model="companyCode" :disabled="saving">
        <option disabled value="">请选择物流公司</option>
        <option v-for="company in companies" :key="company.code" :value="company.code">{{ company.name }}</option>
      </select>
    </label>
    <label>寄回运单号
      <input v-model="waybillNo" :disabled="saving" placeholder="请输入寄回运单号" maxlength="64" autocomplete="off">
    </label>
    <p v-if="message" role="alert">{{ message }}</p>
    <van-button block round type="primary" native-type="submit" :loading="saving">提交退货运单号</van-button>
  </form>
</template>

<style scoped>
label { display: grid; grid-template-columns: 5.5em minmax(0, 1fr); align-items: center; margin-bottom: 12px; }
input, select { background: var(--fill); border-radius: 8px; border: 0; padding: 0 10px; height: 44px; color: var(--text); font: inherit; }
input::placeholder { color: var(--sub); }
p { color: var(--danger); }
</style>
