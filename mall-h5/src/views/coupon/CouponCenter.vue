<script setup lang="ts">
import { showSuccessToast } from 'vant'
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { marketingApi } from '@/api/marketing'
import { isLoggedIn } from '@/api/session'
import type { MallCouponTemplateRsp } from '@/types/marketing'
import {
  formatCouponValue,
  formatFenShort,
  formatScopeSummary,
  formatTemplateValidity,
  formatThreshold,
  remainingPercent,
} from '@/utils/coupon'

// 领券中心（原型 08b-领券中心）
const props = defineProps<{ shopCode: string }>()
const router = useRouter()
const api = computed(() => marketingApi(props.shopCode))

const coupons = ref<MallCouponTemplateRsp[]>([])
const loading = ref(false)
const claimingId = ref<string | null>(null)

const claimableCount = computed(() => coupons.value.filter((c) => c.claimable).length)

async function load() {
  loading.value = true
  try {
    coupons.value = await api.value.listCoupons()
  } finally {
    loading.value = false
  }
}

function goBack() {
  router.back()
}

function toMyCoupons() {
  void router.push({ name: 'my-coupons', params: { shopCode: props.shopCode } })
}

function toShopHome() {
  void router.push({ name: 'shop-home', params: { shopCode: props.shopCode } })
}

async function claim(item: MallCouponTemplateRsp) {
  if (!isLoggedIn()) {
    void router.push({
      name: 'login',
      params: { shopCode: props.shopCode },
      query: { redirect: `/s/${props.shopCode}/coupons` },
    })
    return
  }
  if (claimingId.value) return
  claimingId.value = item.id
  try {
    await api.value.claimCoupon(item.id)
    showSuccessToast('领取成功')
    await load()
  } catch {
    // 请求层已统一提示 msg
  } finally {
    claimingId.value = null
  }
}

onMounted(() => {
  void load()
})
</script>

<template>
  <div class="page">
    <van-nav-bar title="领券中心" left-arrow @click-left="goBack" @click-right="toMyCoupons">
      <template #right>
        <span class="nav-right">我的券</span>
      </template>
    </van-nav-bar>

    <main class="main">
      <section class="hero">
        <div class="hero-left">
          <div class="hero-title">领券享优惠</div>
          <div class="hero-sub">单笔订单限用 1 张券，可与满减及积分叠加</div>
        </div>
        <span class="hero-pill">{{ claimableCount }} 张可领</span>
      </section>

      <div v-if="loading" class="loading-box">
        <van-loading size="24px">加载中…</van-loading>
      </div>

      <van-empty v-else-if="coupons.length === 0" description="暂无可领优惠券" />

      <div v-else class="list">
        <article
          v-for="item in coupons"
          :key="item.id"
          class="coupon-card"
          :class="{ 'is-soldout': item.issuedQty >= item.totalQty }"
        >
          <div class="stub" :class="item.type === 'DISCOUNT' ? 'stub-discount' : 'stub-amount'">
            <div class="stub-value">
              <span v-if="formatCouponValue(item.type, item.discountAmount, item.discountRate).prefix" class="stub-prefix">
                {{ formatCouponValue(item.type, item.discountAmount, item.discountRate).prefix }}
              </span>
              <span class="stub-main">
                {{ formatCouponValue(item.type, item.discountAmount, item.discountRate).main }}
              </span>
              <span v-if="formatCouponValue(item.type, item.discountAmount, item.discountRate).suffix" class="stub-suffix">
                {{ formatCouponValue(item.type, item.discountAmount, item.discountRate).suffix }}
              </span>
            </div>
            <div class="stub-cond">{{ formatThreshold(item.thresholdAmount) }}</div>
            <div v-if="item.type === 'DISCOUNT' && item.maxDiscountAmount" class="stub-cap">
              最高减¥{{ formatFenShort(item.maxDiscountAmount) }}
            </div>
          </div>

          <div class="body">
            <div class="title-row">
              <span class="type-tag">{{ item.type === 'DISCOUNT' ? '折扣券' : '满减券' }}</span>
              <span class="name">{{ item.name }}</span>
            </div>
            <div class="scope">{{ formatScopeSummary(item.storeScope, item.productScope) }}</div>
            <div class="valid">{{ formatTemplateValidity(item) }}</div>
          </div>

          <div class="action">
            <template v-if="item.issuedQty >= item.totalQty">
              <van-button size="small" round disabled class="act-btn">已抢光</van-button>
              <span class="act-sub muted">下期再来</span>
            </template>
            <template v-else-if="!item.claimable && item.claimedCount > 0">
              <van-button size="small" round plain type="primary" class="act-btn" @click="toShopHome">去使用</van-button>
              <span class="act-sub">已领取</span>
            </template>
            <template v-else>
              <van-button
                size="small"
                round
                type="primary"
                class="act-btn"
                :loading="claimingId === item.id"
                @click="claim(item)"
              >
                立即领取
              </van-button>
              <span class="act-sub">
                {{ item.perCustomerLimit === 1 ? '每人限 1 张' : `剩 ${remainingPercent(item.totalQty, item.issuedQty)}%` }}
              </span>
            </template>
          </div>
        </article>
      </div>

      <section class="notice">
        领券说明：领取成功后自动存入「我的优惠券」，结算时系统自动推荐最优可用券。订单取消或整单退款时，未过期优惠券原路退回。
      </section>
    </main>
  </div>
</template>

<style scoped>
.page {
  min-height: 100vh;
  background: var(--bg);
}

.nav-right {
  color: var(--brand);
  font-size: 14px;
  font-weight: 500;
}

.main {
  padding: 12px;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.hero {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 16px;
  border-radius: 12px;
  color: var(--on-brand);
  background: var(--brand-gradient);
}

.hero-title {
  font-size: 17px;
  font-weight: 700;
}

.hero-sub {
  margin-top: 4px;
  font-size: 12px;
  opacity: 0.92;
}

.hero-pill {
  flex: none;
  padding: 4px 10px;
  border-radius: 999px;
  font-size: 12px;
  font-weight: 600;
  background: var(--on-brand-fill-strong);
}

.loading-box {
  padding: 40px 0;
  display: flex;
  justify-content: center;
}

.list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.coupon-card {
  display: flex;
  align-items: stretch;
  border-radius: 12px;
  overflow: hidden;
  background: var(--card);
}

.stub {
  flex: none;
  width: 104px;
  padding: 14px 8px;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  color: var(--on-brand);
  text-align: center;
}

.stub-amount {
  background: var(--brand-gradient);
}

.stub-discount {
  background: var(--cart-gradient);
}

.is-soldout .stub {
  background: var(--strike);
}

.stub-value {
  display: flex;
  align-items: baseline;
  line-height: 1;
}

.stub-prefix,
.stub-suffix {
  font-size: 13px;
  font-weight: 600;
}

.stub-main {
  font-size: 28px;
  font-weight: 700;
}

.stub-cond {
  margin-top: 6px;
  font-size: 11px;
  opacity: 0.95;
}

.stub-cap {
  margin-top: 2px;
  font-size: 10px;
  opacity: 0.9;
}

.body {
  flex: 1;
  min-width: 0;
  padding: 12px 8px 12px 12px;
  display: flex;
  flex-direction: column;
  justify-content: center;
  gap: 5px;
}

.title-row {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
}

.type-tag {
  flex: none;
  padding: 1px 6px;
  border-radius: 4px;
  font-size: 10px;
  font-weight: 600;
  color: var(--brand);
  background: var(--brand-soft);
}

.is-soldout .type-tag {
  color: var(--sub);
  background: var(--fill);
}

.name {
  font-size: 14px;
  font-weight: 700;
  color: var(--text);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.is-soldout .name {
  color: var(--sub);
}

.scope {
  font-size: 11px;
  color: var(--text2);
}

.valid {
  font-size: 11px;
  color: var(--sub);
}

.action {
  flex: none;
  width: 86px;
  padding: 12px 10px 12px 4px;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 4px;
}

.act-btn {
  width: 72px;
  height: 28px;
  padding: 0;
  font-size: 12px;
}

.act-sub {
  font-size: 10px;
  color: var(--brand);
}

.act-sub.muted {
  color: var(--sub);
}

.notice {
  padding: 12px 14px;
  border-radius: 10px;
  background: var(--card);
  font-size: 12px;
  line-height: 1.6;
  color: var(--sub);
}
</style>
