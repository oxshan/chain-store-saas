<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { marketingApi } from '@/api/marketing'
import type { MallMemberCouponRsp, MemberCouponTab } from '@/types/marketing'
import {
  expiringDaysLeft,
  formatCouponValue,
  formatFenShort,
  formatMemberCouponDateLine,
  formatScopeSummary,
  formatThreshold,
} from '@/utils/coupon'

// 我的优惠券（原型 08c-我的优惠券）
const props = defineProps<{ shopCode: string }>()
const router = useRouter()
const api = computed(() => marketingApi(props.shopCode))

const activeTab = ref<MemberCouponTab>('UNUSED')
const items = ref<MallMemberCouponRsp[]>([])
const cursor = ref<string | null>(null)
const loading = ref(false)
const finished = ref(false)

async function loadMore() {
  if (finished.value) return
  loading.value = true
  try {
    const res = await api.value.myCoupons(activeTab.value, cursor.value)
    items.value.push(...res.list)
    cursor.value = res.nextCursor
    finished.value = !res.hasMore
  } catch {
    finished.value = true
  } finally {
    loading.value = false
  }
}

function resetAndLoad() {
  items.value = []
  cursor.value = null
  finished.value = false
  void loadMore()
}

watch(activeTab, resetAndLoad, { immediate: true })

function goBack() {
  router.back()
}

function toCouponCenter() {
  void router.push({ name: 'coupon-center', params: { shopCode: props.shopCode } })
}

function toShopHome() {
  void router.push({ name: 'shop-home', params: { shopCode: props.shopCode } })
}

const isInactiveTab = computed(() => activeTab.value !== 'UNUSED')
</script>

<template>
  <div class="page">
    <van-nav-bar title="我的优惠券" left-arrow @click-left="goBack" @click-right="toCouponCenter">
      <template #right>
        <span class="nav-right">领券中心</span>
      </template>
    </van-nav-bar>

    <van-tabs v-model:active="activeTab" sticky>
      <van-tab title="未使用" name="UNUSED" />
      <van-tab title="已使用" name="USED" />
      <van-tab title="已过期" name="EXPIRED" />
    </van-tabs>

    <main class="main">
      <van-list
        v-model:loading="loading"
        :finished="finished"
        :immediate-check="false"
        :finished-text="items.length > 0 ? '没有更多了' : ''"
        @load="loadMore"
      >
        <van-empty
          v-if="!loading && items.length === 0"
          :description="activeTab === 'UNUSED' ? '暂无可用优惠券' : activeTab === 'USED' ? '暂无已使用优惠券' : '暂无已过期优惠券'"
        />

        <div v-else class="list">
          <article
            v-for="coupon in items"
            :key="coupon.id"
            class="coupon-card"
            :class="{ 'is-inactive': isInactiveTab }"
          >
            <div class="stub" :class="coupon.type === 'DISCOUNT' ? 'stub-discount' : 'stub-amount'">
              <div class="stub-value">
                <span v-if="formatCouponValue(coupon.type, coupon.discountAmount, coupon.discountRate).prefix" class="stub-prefix">
                  {{ formatCouponValue(coupon.type, coupon.discountAmount, coupon.discountRate).prefix }}
                </span>
                <span class="stub-main">
                  {{ formatCouponValue(coupon.type, coupon.discountAmount, coupon.discountRate).main }}
                </span>
                <span v-if="formatCouponValue(coupon.type, coupon.discountAmount, coupon.discountRate).suffix" class="stub-suffix">
                  {{ formatCouponValue(coupon.type, coupon.discountAmount, coupon.discountRate).suffix }}
                </span>
              </div>
              <div class="stub-cond">{{ formatThreshold(coupon.thresholdAmount) }}</div>
              <div v-if="coupon.type === 'DISCOUNT' && coupon.maxDiscountAmount" class="stub-cap">
                最高减¥{{ formatFenShort(coupon.maxDiscountAmount) }}
              </div>
            </div>

            <div class="body">
              <div class="title-row">
                <span
                  v-if="!isInactiveTab && expiringDaysLeft(coupon.validEnd)"
                  class="tag tag-warn"
                >
                  剩 {{ expiringDaysLeft(coupon.validEnd) }} 天
                </span>
                <span v-else class="tag">
                  {{ coupon.type === 'DISCOUNT' ? '折扣券' : '满减券' }}
                </span>
                <span class="name">{{ coupon.name ?? '优惠券' }}</span>
              </div>
              <div class="scope">{{ formatScopeSummary(coupon.storeScope, coupon.productScope) }}</div>
              <div class="valid">{{ formatMemberCouponDateLine(coupon) }}</div>
            </div>

            <div class="action">
              <van-button
                v-if="!isInactiveTab"
                size="small"
                round
                type="primary"
                class="use-btn"
                @click="toShopHome"
              >
                去使用
              </van-button>
              <span v-else class="status-pill">
                {{ coupon.status === 'USED' ? '已使用' : '已过期' }}
              </span>
            </div>
          </article>
        </div>
      </van-list>

      <div class="footer-cta">
        <van-button block round plain type="primary" @click="toCouponCenter">
          去领券中心发现更多好券 ›
        </van-button>
      </div>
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

.is-inactive .stub {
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

.tag {
  flex: none;
  padding: 1px 6px;
  border-radius: 4px;
  font-size: 10px;
  font-weight: 600;
  color: var(--brand);
  background: var(--brand-soft);
}

.tag-warn {
  color: var(--warning-text);
  background: var(--warning-soft);
}

.is-inactive .tag {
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

.is-inactive .name {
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
  width: 82px;
  padding: 12px 10px 12px 4px;
  display: flex;
  align-items: center;
  justify-content: center;
}

.use-btn {
  width: 68px;
  height: 28px;
  padding: 0;
  font-size: 12px;
}

.status-pill {
  padding: 3px 10px;
  border-radius: 6px;
  border: 1px solid var(--line);
  font-size: 11px;
  color: var(--sub);
}

.footer-cta {
  margin-top: 16px;
  padding-bottom: 24px;
}
</style>
