<script setup lang="ts">
import { showToast } from 'vant'
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { listPickupRecords } from '@/api/staffPickup'
import { getCachedStaffContext } from '@/api/staffSession'
import type { PickupRecord } from '@/types/staff'
import {
  formatMonthDay,
  formatPickupCode,
  formatTimeOnly,
  formatTodayShanghai,
} from '@/utils/orderDisplay'
import { formatFenFixed } from '@/utils/payment'

const props = defineProps<{ shopCode: string }>()

const router = useRouter()

const today = formatTodayShanghai()
const todayShort = formatMonthDay(today)
const keyword = ref('')
const records = ref<PickupRecord[]>([])
const total = ref(0)
const pageNo = ref(1)
const pageSize = 20
const loading = ref(true)
const loadingMore = ref(false)
const errorMessage = ref('')

let activeController: AbortController | null = null
let unmounted = false

const storeLabel = computed(() => {
  const ctx = getCachedStaffContext()
  if (!ctx) return '当前门店'
  if (ctx.stores.length === 1) return ctx.stores[0].name
  return ctx.merchant.name
})

const filteredRecords = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  if (!kw) return records.value
  return records.value.filter((rec) => {
    const code = rec.code.toLowerCase()
    const orderNo = rec.shopOrderNo.toLowerCase()
    const phone = (rec.customerMaskedPhone ?? '').toLowerCase()
    const summary = (rec.itemSummary ?? '').toLowerCase()
    return code.includes(kw) || orderNo.includes(kw) || phone.includes(kw) || summary.includes(kw)
  })
})

const loadedQuantity = computed(() =>
  filteredRecords.value.reduce((sum, rec) => sum + rec.totalQuantity, 0),
)

const hasMore = computed(() => records.value.length < total.value)

function abortActive() {
  if (activeController) {
    activeController.abort()
    activeController = null
  }
}

async function fetchPage(reset: boolean) {
  if (reset) {
    abortActive()
    loading.value = true
    errorMessage.value = ''
    pageNo.value = 1
    records.value = []
    total.value = 0
  } else {
    if (loadingMore.value || !hasMore.value) return
    loadingMore.value = true
    pageNo.value += 1
  }

  const controller = new AbortController()
  activeController = controller

  try {
    const res = await listPickupRecords(
      { from: today, to: today, pageNo: pageNo.value, pageSize },
      controller.signal,
    )
    if (unmounted || controller.signal.aborted) return
    records.value = reset ? res.list : [...records.value, ...res.list]
    total.value = res.total
  } catch (err) {
    if (unmounted || controller.signal.aborted) return
    const msg = err instanceof Error && err.message ? err.message : '加载核销记录失败'
    if (reset) {
      errorMessage.value = msg
    } else {
      pageNo.value = Math.max(1, pageNo.value - 1)
      showToast(msg)
    }
  } finally {
    if (!unmounted && activeController === controller) {
      loading.value = false
      loadingMore.value = false
    }
  }
}

function goBack() {
  void router.push({ name: 'staff-home', params: { shopCode: props.shopCode } })
}

watch(
  () => props.shopCode,
  () => {
    void fetchPage(true)
  },
  { immediate: true },
)

onBeforeUnmount(() => {
  unmounted = true
  abortActive()
})
</script>

<template>
  <div class="records-page">
    <van-nav-bar
      title="今日核销记录"
      :right-text="todayShort"
      left-arrow
      @click-left="goBack"
    />

    <div class="search-bar">
      <input
        v-model="keyword"
        type="search"
        placeholder="搜索 12 位核销码 / 订单号 / 顾客手机"
        class="search-input"
        data-testid="records-search-input"
      />
      <div class="summary-line">
        <span>
          {{ storeLabel }} · 今日共核销 <strong class="accent">{{ total }}</strong> 单
        </span>
        <span class="sub-count">当前展示 {{ loadedQuantity }} 件商品</span>
      </div>
    </div>

    <div v-if="loading" class="state-box">
      <van-loading size="28" vertical>正在加载今日核销记录...</van-loading>
    </div>

    <div v-else-if="errorMessage" class="state-box">
      <van-empty image="error" :description="errorMessage">
        <van-button type="primary" round size="small" @click="fetchPage(true)">重试</van-button>
      </van-empty>
    </div>

    <div v-else-if="filteredRecords.length === 0" class="state-box">
      <van-empty :description="keyword.trim() ? '未找到匹配的核销记录' : '今日暂无已核销记录'" />
    </div>

    <main v-else class="records-list">
      <article
        v-for="rec in filteredRecords"
        :key="rec.pickupCodeId"
        class="record-card"
        :data-record-id="rec.pickupCodeId"
      >
        <div class="rec-top">
          <strong class="rec-code">{{ formatPickupCode(rec.code) }}</strong>
          <span class="rec-badge">已核销 · {{ formatTimeOnly(rec.verifiedAt) }}</span>
        </div>

        <div class="rec-summary">
          {{ rec.itemSummary || '自提订单商品' }}（共 {{ rec.totalQuantity }} 件）
        </div>

        <div class="rec-foot">
          <span class="rec-order-no">单号 {{ rec.shopOrderNo }}</span>
          <span class="rec-right">
            {{ [rec.customerNickname, rec.customerMaskedPhone].filter(Boolean).join(' · ') || rec.pickupLocationName }}
            · ¥{{ formatFenFixed(rec.payAmount) }}
          </span>
        </div>
      </article>

      <div class="load-more-wrap">
        <van-button
          v-if="hasMore"
          round
          size="small"
          :loading="loadingMore"
          @click="fetchPage(false)"
        >
          加载更多
        </van-button>
        <span v-else class="no-more">已加载全部今日记录</span>
      </div>
    </main>
  </div>
</template>

<style scoped>
.records-page {
  min-height: 100vh;
  background: var(--bg);
  color: var(--text);
  display: flex;
  flex-direction: column;
}

.search-bar {
  background: var(--card);
  padding: 10px 14px 12px;
  border-bottom: 1px solid var(--line);
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.search-input {
  width: 100%;
  box-sizing: border-box;
  height: 36px;
  padding: 0 14px;
  border: 0;
  border-radius: 18px;
  background: var(--fill);
  font-size: 13px;
  color: var(--text);
  outline: none;
}

.summary-line {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 12px;
  color: var(--text2);
}

.accent {
  color: var(--brand);
  font-weight: 800;
}

.sub-count {
  color: var(--sub);
}

.state-box {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 48px 16px;
}

.records-list {
  padding: 12px 14px 28px;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.record-card {
  background: var(--card);
  border-radius: 12px;
  padding: 14px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.rec-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.rec-code {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: 16px;
  font-weight: 800;
  color: var(--text);
}

.rec-badge {
  padding: 2px 8px;
  border-radius: 6px;
  background: var(--success-soft);
  color: var(--success);
  font-size: 11px;
  font-weight: 600;
}

.rec-summary {
  font-size: 14px;
  font-weight: 600;
  color: var(--text);
  line-height: 20px;
}

.rec-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  font-size: 12px;
  color: var(--sub);
  flex-wrap: wrap;
}

.rec-order-no {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
}

.load-more-wrap {
  display: flex;
  justify-content: center;
  padding: 10px 0 6px;
}

.no-more {
  font-size: 12px;
  color: var(--sub);
}
</style>
