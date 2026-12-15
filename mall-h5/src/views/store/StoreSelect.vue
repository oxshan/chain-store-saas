<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { showToast } from 'vant'
import { listMallLocations } from '@/api/store'
import type { MallLocationItem } from '@/types/store'
import {
  buildAmapNavUrl,
  formatBusinessHours,
  formatDistance,
  formatFullAddress,
  getSelectedStoreId,
  setSelectedStoreId,
} from '@/utils/store'

const props = defineProps<{ shopCode: string }>()
const router = useRouter()

const keyword = ref('')
const loading = ref(false)
const locating = ref(false)
const stores = ref<MallLocationItem[]>([])
const selectedId = ref<string | null>(getSelectedStoreId(props.shopCode))
const coords = ref<{ lat: number; lng: number } | null>(null)
const locationTip = ref('未获取定位，默认按门店编码展示')

async function loadStores() {
  loading.value = true
  try {
    stores.value = await listMallLocations(props.shopCode, {
      lat: coords.value?.lat,
      lng: coords.value?.lng,
      keyword: keyword.value.trim() || undefined,
    })
  } finally {
    loading.value = false
  }
}

function requestLocation() {
  if (!('geolocation' in navigator)) {
    locationTip.value = '当前浏览器不支持定位'
    void loadStores()
    return
  }
  locating.value = true
  locationTip.value = '正在获取当前位置...'
  navigator.geolocation.getCurrentPosition(
    (pos) => {
      coords.value = {
        lat: Number(pos.coords.latitude.toFixed(6)),
        lng: Number(pos.coords.longitude.toFixed(6)),
      }
      locationTip.value = `已定位（${coords.value.lat.toFixed(4)}, ${coords.value.lng.toFixed(4)}）`
      locating.value = false
      void loadStores()
    },
    () => {
      locationTip.value = '未授权定位，可点击重新定位或直接选择门店'
      locating.value = false
      void loadStores()
    },
    { enableHighAccuracy: false, timeout: 6000 },
  )
}

function selectStore(store: MallLocationItem) {
  selectedId.value = store.id
  setSelectedStoreId(props.shopCode, store.id)
  showToast(`已切换至「${store.name}」`)
  if (window.history.length > 1) {
    router.back()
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

onMounted(() => {
  requestLocation()
})
</script>

<template>
  <div class="store-select-page">
    <van-nav-bar title="选择门店" left-arrow @click-left="goBack" />

    <van-search
      v-model="keyword"
      shape="round"
      placeholder="搜索门店名称或地址"
      @search="loadStores"
      @clear="loadStores"
    />

    <div class="location-bar">
      <span class="location-text">{{ locationTip }}</span>
      <button type="button" class="relocate-btn" :disabled="locating" @click="requestLocation">
        {{ locating ? '定位中...' : '重新定位' }}
      </button>
    </div>

    <div class="list-header">
      <span>附近门店（共 {{ stores.length }} 家）</span>
      <span v-if="coords" class="sort-hint">按距离由近到远排序</span>
    </div>

    <div v-if="loading" class="loading-box">
      <van-loading size="24px">加载门店中...</van-loading>
    </div>

    <van-empty v-else-if="stores.length === 0" description="暂无可选自提门店" />

    <div v-else class="store-list">
      <div
        v-for="store in stores"
        :key="store.id"
        class="store-card"
        :class="{ active: selectedId === store.id }"
      >
        <div class="card-top">
          <div class="title-wrap">
            <span class="store-name">{{ store.name }}</span>
            <span v-if="selectedId === store.id" class="current-badge">当前门店</span>
          </div>
          <span v-if="store.distanceMeters != null" class="distance">
            {{ formatDistance(store.distanceMeters) }}
          </span>
        </div>

        <div class="tag-row">
          <span v-if="store.pickupEnabled" class="feature-tag">支持到店自提</span>
        </div>

        <div class="meta-line">{{ formatFullAddress(store) }}</div>
        <div class="meta-line">营业时间：{{ formatBusinessHours(store.businessHours) }}</div>

        <div class="card-footer">
          <div class="links">
            <a v-if="store.phone" :href="`tel:${store.phone}`" class="link-item">电话联系</a>
            <span v-if="store.phone && buildAmapNavUrl(store)" class="divider">|</span>
            <a
              v-if="buildAmapNavUrl(store)"
              :href="buildAmapNavUrl(store) ?? '#'"
              target="_blank"
              rel="noopener noreferrer"
              class="link-item"
            >
              在高德地图中打开
            </a>
          </div>
          <button
            type="button"
            class="select-btn"
            :class="{ primary: selectedId === store.id }"
            @click="selectStore(store)"
          >
            {{ selectedId === store.id ? '去逛本店' : '切换此店' }}
          </button>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.store-select-page {
  min-height: 100vh;
  background: var(--bg);
  padding-bottom: 24px;
}

.location-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 10px 16px;
  background: var(--surface);
  border-bottom: 1px solid var(--line);
  font-size: 13px;
}

.location-text {
  color: var(--ink-2);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  padding-right: 12px;
}

.relocate-btn {
  border: none;
  background: transparent;
  color: var(--brand);
  font-size: 13px;
  font-weight: 500;
  cursor: pointer;
  flex-shrink: 0;
}

.list-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 12px 16px 8px;
  font-size: 13px;
  color: var(--ink-3);
}

.sort-hint {
  font-size: 12px;
}

.loading-box {
  display: flex;
  justify-content: center;
  padding: 40px 0;
}

.store-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding: 0 12px;
}

.store-card {
  background: var(--surface);
  border-radius: 12px;
  padding: 14px;
  border: 1.5px solid transparent;
}

.store-card.active {
  border-color: var(--brand);
}

.card-top {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 8px;
}

.title-wrap {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
}

.store-name {
  font-size: 16px;
  font-weight: 600;
  color: var(--ink);
}

.current-badge {
  font-size: 11px;
  padding: 2px 6px;
  border-radius: 4px;
  background: var(--brand);
  color: var(--surface);
}

.distance {
  font-size: 14px;
  font-weight: 600;
  color: var(--brand);
  flex-shrink: 0;
}

.tag-row {
  display: flex;
  gap: 6px;
  margin-top: 8px;
}

.feature-tag {
  font-size: 11px;
  padding: 2px 6px;
  border-radius: 4px;
  background: var(--brand-soft, var(--bg));
  color: var(--brand);
}

.meta-line {
  margin-top: 6px;
  font-size: 13px;
  color: var(--ink-2);
  line-height: 1.45;
}

.card-footer {
  margin-top: 12px;
  padding-top: 10px;
  border-top: 1px solid var(--line);
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.links {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
}

.link-item {
  color: var(--ink-2);
  text-decoration: none;
}

.divider {
  color: var(--line);
}

.select-btn {
  padding: 6px 14px;
  border-radius: 16px;
  font-size: 13px;
  font-weight: 500;
  cursor: pointer;
  border: 1px solid var(--brand);
  background: var(--surface);
  color: var(--brand);
}

.select-btn.primary {
  background: var(--brand);
  color: var(--surface);
}
</style>
