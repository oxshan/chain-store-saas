<script setup lang="ts">
import { showToast } from 'vant'
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ApiError } from '@/api/http'
import { fetchShopPublicInfo, type ShopPublicInfo } from '@/api/shop'
import { MERCHANT_SUSPENDED, SHOP_NOT_FOUND } from '@/router/shopGate'

const props = defineProps<{ shopCode: string }>()
const router = useRouter()

const loading = ref(false)
const shop = ref<ShopPublicInfo | null>(null)

const displayName = computed(() => shop.value?.name || '线上商城')

async function load(manual = false) {
  loading.value = true
  try {
    const info = await fetchShopPublicInfo(props.shopCode)
    shop.value = info
    if (info.setupCompleted) {
      await router.replace({ name: 'shop-home', params: { shopCode: props.shopCode } })
      return
    }
    if (manual) {
      showToast('店铺仍在筹备中，请稍后再来看看')
    }
  } catch (e) {
    if (e instanceof ApiError && e.code === MERCHANT_SUSPENDED) {
      await router.replace({ name: 'shop-unavailable', params: { shopCode: props.shopCode }, query: { reason: 'closed' } })
      return
    }
    if (e instanceof ApiError && e.code === SHOP_NOT_FOUND) {
      await router.replace({ name: 'shop-unavailable', params: { shopCode: props.shopCode }, query: { reason: 'not-found' } })
      return
    }
    if (manual) {
      showToast('网络开小差了，请稍后重试')
    }
  } finally {
    loading.value = false
  }
}

function contactStore() {
  const phone = shop.value?.contactPhone?.trim()
  if (!phone) {
    showToast('暂未留存门店联系电话')
    return
  }
  window.location.href = `tel:${phone}`
}

onMounted(() => {
  void load(false)
})
</script>

<template>
  <div class="page">
    <header class="shop-header">
      <div class="shop-logo">
        <img v-if="shop?.logoUrl" :src="shop.logoUrl" :alt="displayName" class="shop-logo-img" />
        <span v-else class="shop-logo-text">{{ displayName.slice(0, 1) }}</span>
      </div>
      <div class="shop-meta">
        <div class="shop-name">{{ displayName }}</div>
        <span class="shop-tag">筹备中</span>
      </div>
    </header>

    <main class="center-wrap">
      <div class="illus" aria-hidden="true">
        <svg width="74" height="74" viewBox="0 0 64 64" fill="none">
          <rect x="10" y="26" width="44" height="26" rx="6" class="svg-soft-fill svg-brand-stroke" stroke-width="2.4" />
          <path d="M8 26l5-12h38l5 12" class="svg-light-fill" />
          <path
            d="M8 26c0 4 4 6 8 6s8-2 8-6c0 4 4 6 8 6s8-2 8-6c0 4 4 6 8 6s8-2 8-6"
            class="svg-brand-stroke svg-card-fill"
            stroke-width="2.2"
          />
          <rect x="25" y="38" width="14" height="14" rx="2" class="svg-card-fill svg-brand-stroke" stroke-width="2" />
          <circle cx="32" cy="18" r="3" class="svg-gold-fill" />
        </svg>
      </div>

      <h1 class="title">店铺筹备中，敬请期待</h1>
      <p class="desc">「{{ displayName }}」正在为您精心准备商品与线上商城，马上就好，稍后再来看看吧～</p>

      <div v-if="shop?.contactPhone || shop?.contactAddress" class="info-card">
        <div v-if="shop?.contactPhone" class="info-row">
          <span>联系门店</span>
          <strong>{{ shop.contactPhone }}</strong>
        </div>
        <div v-if="shop?.contactAddress" class="info-row">
          <span>门店地址</span>
          <strong>{{ shop.contactAddress }}</strong>
        </div>
      </div>

      <div class="btn-group">
        <van-button plain type="primary" round block @click="contactStore">联系门店</van-button>
        <van-button type="primary" round block :loading="loading" @click="load(true)">刷新重试</van-button>
      </div>
    </main>
  </div>
</template>

<style scoped>
.page {
  min-height: 100vh;
  background: var(--bg);
  color: var(--text);
}
.shop-header {
  background: var(--card);
  padding: 14px 16px;
  border-bottom: 1px solid var(--line);
  display: flex;
  align-items: center;
  gap: 10px;
}
.shop-logo {
  width: 40px;
  height: 40px;
  border-radius: 10px;
  background: var(--brand-soft);
  color: var(--brand);
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  overflow: hidden;
  font-size: 16px;
  font-weight: 700;
}
.shop-logo-img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}
.shop-name {
  font-size: 16px;
  font-weight: 700;
  color: var(--text);
}
.shop-tag {
  margin-top: 2px;
  display: inline-block;
  padding: 1px 6px;
  border-radius: 8px;
  background: var(--brand-soft);
  color: var(--brand);
  font-size: 10px;
  font-weight: 600;
}
.center-wrap {
  padding: 40px 24px 32px;
  display: flex;
  flex-direction: column;
  align-items: center;
  text-align: center;
  gap: 14px;
}
.illus {
  width: 132px;
  height: 132px;
  border-radius: 50%;
  background: var(--card);
  border: 1px solid var(--line);
  display: flex;
  align-items: center;
  justify-content: center;
  margin-bottom: 6px;
}
.svg-soft-fill {
  fill: var(--brand-soft);
}
.svg-light-fill {
  fill: var(--brand-light);
}
.svg-card-fill {
  fill: var(--card);
}
.svg-gold-fill {
  fill: var(--gold);
}
.svg-brand-stroke {
  stroke: var(--brand);
}
.title {
  margin: 0;
  font-size: 18px;
  font-weight: 700;
  color: var(--text);
}
.desc {
  margin: 0;
  font-size: 13px;
  color: var(--text2);
  line-height: 20px;
  max-width: 280px;
}
.info-card {
  width: 100%;
  max-width: 340px;
  background: var(--card);
  border-radius: 12px;
  padding: 14px;
  display: flex;
  flex-direction: column;
  gap: 8px;
  text-align: left;
  margin-top: 4px;
}
.info-row {
  display: flex;
  justify-content: space-between;
  gap: 12px;
  font-size: 12px;
  color: var(--text2);
}
.info-row strong {
  color: var(--text);
  font-weight: 600;
  text-align: right;
}
.btn-group {
  width: 100%;
  max-width: 340px;
  display: flex;
  gap: 10px;
  margin-top: 8px;
}
</style>
