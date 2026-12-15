<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { showToast } from 'vant'
import { mallBrowseApi } from '@/api/mall'
import { safeRedirect } from '@/router'
import { useShopStore } from '@/stores/useShopStore'
import type { MallShopSummary, MallStore } from '@/types/mall'
import { buildAmapUrl, formatBusinessHours, formatDistance } from '@/utils/mall'

const props = defineProps<{ shopCode: string }>()
const router = useRouter()
const route = useRoute()
const shopStore = useShopStore()

const api = computed(() => mallBrowseApi(props.shopCode))
const loading = ref(true)
const summary = ref<MallShopSummary | null>(null)
const stores = ref<MallStore[]>([])
const keyword = ref('')
const city = ref('')
const userLat = ref<number | undefined>(undefined)
const userLng = ref<number | undefined>(undefined)
const locationLabel = ref('未定位（按门店编码排序）')
const locating = ref(false)

const currentStoreId = computed(() => shopStore.selectedId(props.shopCode))
let loadVersion = 0

async function fetchStores() {
  const version = ++loadVersion
  loading.value = true
  try {
    const entries = await api.value.listStores({
      lat: userLat.value,
      lng: userLng.value,
      city: city.value.trim() || undefined,
      keyword: keyword.value.trim() || undefined,
    })
    if (version === loadVersion) stores.value = entries
  } finally {
    if (version === loadVersion) loading.value = false
  }
}

async function locateUser() {
  locating.value = true
  try {
    if (typeof navigator !== 'undefined' && navigator.geolocation) {
      const pos = await new Promise<GeolocationPosition | null>((resolve) => {
        navigator.geolocation.getCurrentPosition(
          (p) => resolve(p),
          () => resolve(null),
          { timeout: 5000 },
        )
      })
      if (pos) {
        userLat.value = pos.coords.latitude
        userLng.value = pos.coords.longitude
        const hint = await api.value.reverseLocation(userLat.value, userLng.value).catch(() => null)
        locationLabel.value = hint?.address || hint?.city || '已定位当前位置'
        await fetchStores()
        return
      }
    }
    const ipHint = await api.value.locateByIp().catch(() => null)
    if (ipHint?.enabled && ipHint.city) {
      locationLabel.value = `IP 定位：${ipHint.city}`
      if (ipHint.lat != null && ipHint.lng != null) {
        userLat.value = ipHint.lat
        userLng.value = ipHint.lng
      }
      await fetchStores()
    } else {
      locationLabel.value = '暂未获取到定位，按默认顺序展示'
      showToast('未能获取定位，请手动搜索门店')
    }
  } finally {
    locating.value = false
  }
}

function chooseStore(store: MallStore) {
  shopStore.selectStore(props.shopCode, {
    id: store.id,
    name: store.name,
    code: store.code,
    pickupEnabled: store.pickupEnabled,
    address: store.address,
    lat: store.lat,
    lng: store.lng,
    distanceMeters: store.distanceMeters,
  })
  const redirect = route.query.redirect
  if (typeof redirect === 'string' && redirect) {
    void router.replace(safeRedirect(redirect, props.shopCode))
  } else {
    void router.replace({ name: 'shop-home', params: { shopCode: props.shopCode } })
  }
}

function goBack() {
  if (window.history.length > 1) {
    router.back()
  } else {
    void router.replace({ name: 'shop-home', params: { shopCode: props.shopCode } })
  }
}

watch(() => props.shopCode, async (shopCode) => {
  loadVersion++
  stores.value = []
  summary.value = null
  loading.value = true
  const shop = await api.value.shopSummary().catch(() => null)
  if (props.shopCode !== shopCode) return
  summary.value = shop
  if (shop?.hideStoreSelector) {
    await router.replace({ name: 'shop-home', params: { shopCode } })
    return
  }
  await fetchStores()
}, { immediate: true })
</script>

<template>
  <div class="store-select-page">
    <van-nav-bar title="选择门店" left-arrow @click-left="goBack" />

    <div class="search-wrap">
      <div class="search-inputs">
        <van-search
          v-model="keyword"
          shape="round"
          placeholder="搜索门店名称或商圈地址"
          @search="fetchStores"
          @clear="fetchStores"
        />
        <div class="city-row">
          <input
            v-model="city"
            type="text"
            class="city-input"
            placeholder="城市筛选（如 上海 或 310100）"
            @keyup.enter="fetchStores"
          />
          <van-button size="small" type="primary" plain round @click="fetchStores">筛选</van-button>
        </div>
      </div>

      <div class="loc-row">
        <span class="loc-text">当前定位：{{ locationLabel }}</span>
        <button type="button" class="relocate-btn" :disabled="locating" @click="locateUser">
          {{ locating ? '定位中…' : '重新定位' }}
        </button>
      </div>
    </div>

    <div v-if="summary?.inventoryMode === 'PER_STORE'" class="notice-bar">
      独立库存模式：切换门店后，商品售价与库存将按所选门店刷新。
    </div>

    <main class="list-wrap">
      <div class="list-meta">
        <span>营业中门店（共 {{ stores.length }} 家）</span>
        <span>{{ userLat != null ? '按距离由近到远排序' : '按门店编码排序' }}</span>
      </div>

      <van-skeleton v-if="loading" title :row="4" class="skeleton-box" />
      <van-empty v-else-if="stores.length === 0" description="未找到符合条件的营业中门店" />

      <article
        v-for="store in stores"
        :key="store.id"
        class="s-card"
        :class="{ on: currentStoreId === store.id }"
      >
        <div class="s-top">
          <div class="s-name-wrap">
            <span class="s-name">{{ store.name }}</span>
            <span v-if="currentStoreId === store.id" class="pill-on">当前门店</span>
          </div>
          <span v-if="store.distanceMeters != null" class="dist">{{ formatDistance(store.distanceMeters) }}</span>
        </div>

        <div class="tags">
          <span v-if="summary?.pickupEnabled && store.pickupEnabled" class="tag-g">支持到店自提</span>
          <span v-if="store.expressEnabled" class="tag-b">支持快递发货</span>
        </div>

        <div class="meta">
          <div>{{ store.address || '暂无详细地址' }}</div>
          <div>营业时间：{{ formatBusinessHours(store.businessHours) }}</div>
        </div>

        <div class="foot">
          <div class="foot-links">
            <a v-if="store.phone" :href="`tel:${store.phone}`" class="foot-link">电话联系</a>
            <a
              v-if="buildAmapUrl(store)"
              :href="buildAmapUrl(store)!"
              target="_blank"
              rel="noopener noreferrer"
              class="foot-link"
            >
              在高德地图中打开
            </a>
          </div>
          <button
            type="button"
            :class="currentStoreId === store.id ? 'btn-p' : 'btn-s'"
            @click="chooseStore(store)"
          >
            {{ currentStoreId === store.id ? '去逛本店' : '切换此店' }}
          </button>
        </div>
      </article>
    </main>
  </div>
</template>

<style scoped>
.store-select-page {
  min-height: 100vh;
  background: var(--bg);
}

.search-wrap {
  background: var(--card);
  padding-bottom: 10px;
}

.city-row {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 0 12px 8px;
}

.city-input {
  flex: 1;
  height: 32px;
  border: 1px solid var(--line);
  border-radius: 16px;
  padding: 0 12px;
  font-size: 12px;
  color: var(--text);
  background: var(--fill);
  outline: none;
}

.loc-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 14px;
  font-size: 12px;
  color: var(--text2);
}

.relocate-btn {
  border: none;
  background: transparent;
  color: var(--link);
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
}

.notice-bar {
  background: var(--warning-soft);
  color: var(--warning-text);
  padding: 8px 12px;
  font-size: 11px;
  line-height: 1.45;
}

.list-wrap {
  padding: 10px 12px 24px;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.list-meta {
  display: flex;
  justify-content: space-between;
  font-size: 12px;
  color: var(--sub);
  padding: 0 2px;
}

.skeleton-box {
  background: var(--card);
  border-radius: 12px;
  padding: 16px;
}

.s-card {
  background: var(--card);
  border-radius: 12px;
  padding: 14px;
  border: 1.5px solid transparent;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.s-card.on {
  border-color: var(--brand);
}

.s-top {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
}

.s-name-wrap {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
}

.s-name {
  font-size: 15px;
  font-weight: 700;
  color: var(--text);
}

.pill-on {
  font-size: 10px;
  font-weight: 600;
  background: var(--brand);
  color: var(--on-brand);
  padding: 1px 6px;
  border-radius: 3px;
}

.dist {
  font-size: 12px;
  font-weight: 700;
  color: var(--brand);
  flex-shrink: 0;
}

.tags {
  display: flex;
  gap: 6px;
  flex-wrap: wrap;
}

.tag-g {
  font-size: 10px;
  padding: 2px 6px;
  border-radius: 3px;
  background: var(--success-soft);
  color: var(--success);
  font-weight: 500;
}

.tag-b {
  font-size: 10px;
  padding: 2px 6px;
  border-radius: 3px;
  background: var(--link-soft);
  color: var(--link);
  font-weight: 500;
}

.meta {
  font-size: 12px;
  color: var(--text2);
  line-height: 1.5;
}

.foot {
  padding-top: 8px;
  border-top: 1px solid var(--line);
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
}

.foot-links {
  display: flex;
  gap: 12px;
  font-size: 12px;
}

.foot-link {
  color: var(--link);
  text-decoration: none;
}

.btn-p {
  height: 30px;
  padding: 0 14px;
  border: none;
  border-radius: 15px;
  background: var(--brand-gradient);
  color: var(--on-brand);
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
}

.btn-s {
  height: 30px;
  padding: 0 14px;
  border-radius: 15px;
  border: 1px solid var(--brand);
  color: var(--brand);
  background: var(--card);
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
}
</style>
