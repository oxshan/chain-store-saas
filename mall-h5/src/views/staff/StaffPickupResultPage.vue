<script setup lang="ts">
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useStaffPickupStore } from '@/stores/useStaffPickupStore'
import { formatDateTime, formatPickupCode } from '@/utils/orderDisplay'

const props = defineProps<{ shopCode: string }>()

const route = useRoute()
const router = useRouter()
const pickupStore = useStaffPickupStore()

const isSuccess = computed(
  () => route.query.status === 'success' && pickupStore.lastSuccess !== null,
)
const isFailure = computed(
  () => route.query.status === 'error' || pickupStore.lastFailure !== null,
)

function goHome() {
  pickupStore.clear()
  void router.replace({ name: 'staff-home', params: { shopCode: props.shopCode } })
}

function goRecords() {
  void router.push({ name: 'staff-records', params: { shopCode: props.shopCode } })
}
</script>

<template>
  <div class="result-page">
    <van-nav-bar title="核销结果" left-arrow @click-left="goHome" />

    <main class="content">
      <!-- 核销成功态 -->
      <section v-if="isSuccess && pickupStore.lastSuccess" class="card hero-card" data-testid="verify-success-card">
        <div class="status-circle success-circle" aria-hidden="true">
          <van-icon name="success" size="30" color="var(--success)" />
        </div>
        <h1 class="hero-title">核销成功</h1>
        <p class="hero-desc">订单状态已更新为「已完成」，请交付商品给顾客</p>

        <div class="summary-box">
          <div class="summary-row">
            <span>核销码：</span>
            <strong class="mono">{{ formatPickupCode(pickupStore.lastSuccess.result.code) }}</strong>
          </div>
          <div class="summary-row">
            <span>订单号：</span>
            <span class="mono">
              {{ pickupStore.lastSuccess.result.shopOrderNo }}（共 {{ pickupStore.lastSuccess.totalQuantity }} 件）
            </span>
          </div>
          <div class="summary-row">
            <span>核销门店：</span>
            <span>
              {{ pickupStore.lastSuccess.result.pickupLocationName }} ｜ 操作员：{{ pickupStore.lastSuccess.operatorName }}
            </span>
          </div>
          <div class="summary-row">
            <span>核销时间：</span>
            <span>{{ formatDateTime(pickupStore.lastSuccess.result.verifiedAt) }}</span>
          </div>
          <div
            v-if="pickupStore.lastSuccess.result.outsidePickupSlot && pickupStore.lastSuccess.result.outsidePickupSlotTip"
            class="slot-note"
          >
            {{ pickupStore.lastSuccess.result.outsidePickupSlotTip }}
          </div>
        </div>

        <div class="btn-pair">
          <van-button plain type="primary" round class="btn-half" @click="goRecords">
            查看今日记录
          </van-button>
          <van-button type="primary" round class="btn-half" @click="goHome">
            继续核销下一单
          </van-button>
        </div>
      </section>

      <!-- 核销失败 / 拦截态 -->
      <section v-else-if="isFailure && pickupStore.lastFailure" class="card hero-card" data-testid="verify-error-card">
        <div class="status-circle error-circle" aria-hidden="true">
          <van-icon name="warning-o" size="30" color="var(--danger)" />
        </div>
        <h1 class="hero-title error-title">{{ pickupStore.lastFailure.title }}</h1>
        <p class="hero-desc">{{ pickupStore.lastFailure.message }}</p>

        <div v-if="pickupStore.lastFailure.code" class="summary-box">
          <div class="summary-row">
            <span>输入核销码：</span>
            <strong class="mono">{{ formatPickupCode(pickupStore.lastFailure.code) }}</strong>
          </div>
        </div>

        <div class="btn-pair">
          <van-button plain type="primary" round class="btn-half" @click="goRecords">
            查看今日记录
          </van-button>
          <van-button type="primary" round class="btn-half" @click="goHome">
            返回核销首页
          </van-button>
        </div>
      </section>

      <!-- 兜底空态 -->
      <section v-else class="card hero-card">
        <van-empty description="暂无最近核销结果">
          <van-button type="primary" round size="small" @click="goHome">返回核销首页</van-button>
        </van-empty>
      </section>
    </main>
  </div>
</template>

<style scoped>
.result-page {
  min-height: 100vh;
  background: var(--bg);
  color: var(--text);
  display: flex;
  flex-direction: column;
}

.content {
  padding: 14px;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.card {
  background: var(--card);
  border-radius: 14px;
  padding: 24px 16px 20px;
}

.hero-card {
  display: flex;
  flex-direction: column;
  align-items: center;
  text-align: center;
  gap: 10px;
}

.status-circle {
  width: 60px;
  height: 60px;
  border-radius: 50%;
  display: flex;
  align-items: center;
  justify-content: center;
}

.success-circle {
  background: var(--success-soft);
}

.error-circle {
  background: var(--danger-soft);
}

.hero-title {
  margin: 0;
  font-size: 20px;
  font-weight: 800;
  color: var(--text);
}

.error-title {
  color: var(--danger);
}

.hero-desc {
  margin: 0;
  font-size: 13px;
  color: var(--sub);
  line-height: 19px;
}

.summary-box {
  width: 100%;
  box-sizing: border-box;
  margin-top: 6px;
  padding: 14px;
  border-radius: 12px;
  background: var(--fill);
  text-align: left;
  display: flex;
  flex-direction: column;
  gap: 6px;
  font-size: 13px;
  color: var(--text2);
}

.summary-row {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
  line-height: 20px;
}

.mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  color: var(--text);
}

.slot-note {
  margin-top: 4px;
  padding: 6px 8px;
  border-radius: 6px;
  background: var(--warning-soft);
  color: var(--warning-text);
  font-size: 12px;
}

.btn-pair {
  width: 100%;
  display: flex;
  gap: 10px;
  margin-top: 10px;
}

.btn-half {
  flex: 1;
  height: 42px;
  font-size: 14px;
  font-weight: 600;
}
</style>
