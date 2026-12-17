<script setup lang="ts">
import { ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ApiError } from '@/api/http'
import { listAfterSales, type AfterSale } from '@/api/afterSale'
import { getToken } from '@/api/session'
import { saleStatus, saleType } from '@/utils/afterSale'
import { formatDateTime } from '@/utils/orderDisplay'
import { formatFenFixed, isValidShopCode } from '@/utils/payment'

const props = defineProps<{ shopCode: string }>()
const router = useRouter()
const sales = ref<AfterSale[]>([])
const cursor = ref<string>()
const loading = ref(false)
const error = ref('')
let controller: AbortController

watch([() => props.shopCode, getToken], ([shop, token], _, cleanup) => {
  sales.value = []
  cursor.value = undefined
  loading.value = false
  error.value = ''
  controller = new AbortController()
  cleanup(() => controller.abort())
  if (token && isValidShopCode(shop)) void load()
}, { immediate: true, flush: 'sync' })

async function load() {
  const { signal } = controller
  if (loading.value || signal.aborted || !getToken()) return
  loading.value = true
  error.value = ''
  try {
    const page = await listAfterSales(props.shopCode, cursor.value, signal)
    if (signal.aborted) return
    sales.value.push(...page.list)
    cursor.value = page.hasMore && page.nextCursor ? page.nextCursor : undefined
  } catch (reason) {
    if (!signal.aborted) error.value = reason instanceof ApiError ? reason.message : '售后列表加载失败'
  } finally {
    if (!signal.aborted) loading.value = false
  }
}
</script>

<template>
  <main class="sales">
    <van-nav-bar title="退款/售后" left-arrow @click-left="router.replace({ name: 'profile', params: { shopCode } })" />
    <router-link
      v-for="sale in sales" :key="sale.id" class="sale"
      :to="{ name: 'after-sale-detail', params: { shopCode, id: sale.id } }"
    >
      <header>
        <strong>{{ saleType[sale.type] }} · {{ sale.locationName || sale.orderNo }}</strong>
        <b>{{ saleStatus[sale.status] }}</b>
      </header>
      <div>售后单号 {{ sale.afterSaleNo }}</div>
      <div>申请时间 {{ formatDateTime(sale.createdAt, false) }}</div>
      <footer>
        <span>退款金额 <b>¥{{ formatFenFixed(sale.refundAmount) }}</b></span>
        <span>查看详情 <van-icon name="arrow" /></span>
      </footer>
    </router-link>
    <van-loading v-if="loading">加载中</van-loading>
    <van-empty v-else-if="error" image="error" :description="error">
      <van-button round size="small" type="primary" @click="load">重试</van-button>
    </van-empty>
    <van-empty v-else-if="!sales.length" description="暂无售后记录" />
    <van-button v-else-if="cursor" round @click="load">加载更多</van-button>
    <p v-else>没有更多了</p>
  </main>
</template>

<style scoped>
.sales { padding-bottom: 24px; color: var(--sub); font-size: 13px; text-align: center; }
.sale {
  display: grid;
  gap: 8px;
  margin: 12px;
  padding: 16px;
  background: var(--card);
  border-radius: 14px;
  text-align: left;
  color: var(--text2);
  overflow-wrap: anywhere;
}
header, footer { display: flex; justify-content: space-between; align-items: center; gap: 12px; }
header { margin-bottom: 4px; color: var(--text); font-size: 15px; }
b { color: var(--brand); flex-shrink: 0; }
footer { border-top: 1px solid var(--line); padding-top: 12px; margin-top: 6px; }
footer b { font-size: 18px; }
.van-loading { margin: 28px; }
</style>
