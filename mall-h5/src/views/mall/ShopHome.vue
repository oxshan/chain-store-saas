<script setup lang="ts">
import { computed, nextTick, onScopeDispose, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { mallBrowseApi } from '@/api/mall'
import { ApiError } from '@/api/http'
import ShopTabbar from '@/components/ShopTabbar.vue'
import { useShopStore } from '@/stores/useShopStore'
import type { HomeBanner, MallCategory, MallHome, MallProductCard } from '@/types/mall'
import { formatDistance, formatFen, resolveBannerAction } from '@/utils/mall'

const props = defineProps<{ shopCode: string }>()
const router = useRouter()
const route = useRoute()
const shopStore = useShopStore()

const api = computed(() => mallBrowseApi(props.shopCode))
const loadingHome = ref(true)
const homeData = ref<MallHome | null>(null)
const categories = ref<MallCategory[]>([])
const activeCategoryId = ref<string | null>(null)
const searchKeyword = ref('')

// 分类商品无限滚动
const products = ref<MallProductCard[]>([])
const loadingMore = ref(false)
const finished = ref(false)
const nextCursor = ref<string | null>(null)
const catalog = ref<HTMLElement | null>(null)
let loadVersion = 0
onScopeDispose(() => { loadVersion++ })

const currentStore = computed(() => {
  const store = homeData.value?.currentStore
  if (!store) return null
  const saved = shopStore.getSelectedStore(props.shopCode)
  return saved?.id === store.id ? saved : store
})

const filteredProducts = computed(() => {
  const kw = searchKeyword.value.trim().toLowerCase()
  if (!kw) return products.value
  return products.value.filter(
    (p) => p.title.toLowerCase().includes(kw) || (p.subtitle ?? '').toLowerCase().includes(kw),
  )
})

function isImageUrl(key: string | null | undefined): boolean {
  return Boolean(key && /^https?:\/\//i.test(key.trim()))
}

async function loadHomeAndCategories() {
  const shopCode = props.shopCode
  const client = api.value
  const version = ++loadVersion
  loadingHome.value = true
  homeData.value = null
  try {
    let storeId = shopStore.selectedId(shopCode, route.query.store)
    const home = await client.home(storeId ?? undefined).catch((error: unknown) => {
      if (version !== loadVersion) return null
      if (!storeId || !(error instanceof ApiError) || ![132001, 133001, 133002].includes(error.code)) throw error
      shopStore.clearStore(shopCode)
      storeId = null
      return client.home()
    })
    if (!home || version !== loadVersion) return
    if (!storeId && home.shop.requireStoreSelection) {
      await router.replace({ name: 'store-select', params: { shopCode }, query: { redirect: returnPath() } })
      return
    }
    const cats = await client.categories()
    if (version !== loadVersion) return
    homeData.value = home
    categories.value = cats
    if (home.currentStore) {
      const previous = shopStore.getSelectedStore(shopCode)
      shopStore.selectStore(shopCode, {
        ...home.currentStore,
        distanceMeters: previous?.id === home.currentStore.id ? previous.distanceMeters : null,
      })
    }
    loadingHome.value = false
    await resetAndLoadProducts()
    if (route.query.tab === 'catalog' || activeCategoryId.value) scrollToCatalog()
  } finally {
    if (version === loadVersion) loadingHome.value = false
  }
}

async function resetAndLoadProducts() {
  loadVersion++
  products.value = []
  nextCursor.value = null
  finished.value = false
  await loadMoreProducts()
}

async function loadMoreProducts() {
  if (finished.value) return
  const version = loadVersion
  loadingMore.value = true
  try {
    const page = await api.value.listProducts({
      storeId: currentStore.value?.id,
      categoryId: activeCategoryId.value ?? undefined,
      cursor: nextCursor.value ?? undefined,
      pageSize: 20,
    })
    if (version !== loadVersion) return
    products.value = [...products.value, ...page.list]
    nextCursor.value = page.nextCursor
    finished.value = !page.hasMore
  } catch {
    if (version === loadVersion) finished.value = true
  } finally {
    if (version === loadVersion) loadingMore.value = false
  }
}

function selectCategory(categoryId: string | null) {
  scrollToCatalog()
  if (activeCategoryId.value === categoryId) return
  activeCategoryId.value = categoryId
  void resetAndLoadProducts()
}

function scrollToCatalog() {
  void nextTick(() => catalog.value?.scrollIntoView({ block: 'start' }))
}

function returnPath() {
  return router.resolve({ path: route.path, query: { ...route.query, store: undefined } }).fullPath
}

function openStoreSelect() {
  void router.push({
    name: 'store-select',
    params: { shopCode: props.shopCode },
    query: { redirect: returnPath() },
  })
}

function openProduct(hqProductId: string) {
  void router.push({
    name: 'product-detail',
    params: { shopCode: props.shopCode, id: hqProductId },
  })
}

function handleBannerClick(banner: HomeBanner) {
  const action = resolveBannerAction(banner.link)
  if (action.kind === 'product') {
    openProduct(action.hqProductId)
  } else if (action.kind === 'category') {
    selectCategory(action.categoryId)
  } else if (action.kind === 'internal') {
    void router.push(action.path)
  } else if (action.kind === 'external') {
    window.open(action.url, '_blank', 'noopener,noreferrer')
  }
}

watch(
  [() => props.shopCode, () => route.query.store],
  () => {
    activeCategoryId.value = typeof route.query.categoryId === 'string' ? route.query.categoryId : null
    void loadHomeAndCategories()
  },
  { immediate: true },
)

watch(() => route.query.tab, (tab) => {
  if (tab === 'catalog') scrollToCatalog()
  else window.scrollTo(0, 0)
})
</script>

<template>
  <div class="shop-home">
    <!-- 顶部品牌与门店切换条（wxshop 风格） -->
    <header class="store-header">
      <div class="store-top">
        <div class="brand-left">
          <div class="logo-box" aria-hidden="true">
            <span class="logo-mark">{{ (homeData?.shop.name ?? '店').slice(0, 1) }}</span>
          </div>
          <div>
            <div class="name-row">
              <h1 class="s-name">{{ homeData?.shop.name ?? '加载中…' }}</h1>
              <span class="s-cert">官方门店</span>
            </div>
            <button
              v-if="homeData && !homeData.shop.hideStoreSelector"
              type="button"
              class="store-pill"
              @click="openStoreSelect"
            >
              <van-icon name="location-o" />
              <span>{{ currentStore ? currentStore.name : '请选择门店' }}</span>
              <span v-if="currentStore?.distanceMeters != null">· {{ formatDistance(currentStore.distanceMeters) }}</span>
              <span>▾</span>
            </button>
          </div>
        </div>
      </div>

      <div class="search-bar">
        <van-icon name="search" class="search-ico" />
        <input
          v-model="searchKeyword"
          type="search"
          class="search-input"
          placeholder="搜索商品名称或关键字"
          aria-label="搜索商品"
        />
        <button v-if="searchKeyword" type="button" class="search-clear" @click="searchKeyword = ''">清空</button>
      </div>
    </header>

    <!-- 店铺公告 -->
    <div v-if="homeData?.notice" class="notice-strip">
      <van-icon name="volume-o" />
      <span>{{ homeData.notice }}</span>
    </div>

    <main class="content">
      <van-skeleton v-if="loadingHome" title :row="6" class="skeleton-box" />

      <template v-else-if="homeData">
        <!-- 首页轮播图 -->
        <section v-if="homeData.banners.length > 0" class="banner-wrap">
          <van-swipe :autoplay="4000" indicator-color="var(--on-brand)" class="hero-swipe">
            <van-swipe-item v-for="(banner, idx) in homeData.banners" :key="idx" @click="handleBannerClick(banner)">
              <div class="banner-slide">
                <img v-if="isImageUrl(banner.imageUrl)" :src="banner.imageUrl!" :alt="banner.title ?? '活动轮播'" class="banner-img" />
                <div v-else class="banner-copy">
                  <div class="b-en">FEATURED SELECTION</div>
                  <div class="b-title">{{ banner.title || homeData.shop.name }}</div>
                  <div v-if="banner.subtitle" class="b-sub">{{ banner.subtitle }}</div>
                  <span class="b-btn">立即选购</span>
                </div>
              </div>
            </van-swipe-item>
          </van-swipe>
        </section>

        <!-- 首页分类入口 -->
        <section v-if="homeData.categoryEntries.length > 0" class="cat-card">
          <button
            v-for="(entry, idx) in homeData.categoryEntries"
            :key="idx"
            type="button"
            class="cat-item"
            :class="{ active: activeCategoryId === entry.categoryId }"
            @click="selectCategory(activeCategoryId === entry.categoryId ? null : entry.categoryId)"
          >
            <div class="cat-ico">
              <img v-if="isImageUrl(entry.iconUrl)" :src="entry.iconUrl!" :alt="entry.name ?? '分类'" class="cat-ico-img" />
              <span v-else>{{ (entry.name || '类').slice(0, 1) }}</span>
            </div>
            <span class="cat-txt">{{ entry.name || `分类 ${entry.categoryId}` }}</span>
          </button>
        </section>

        <!-- 首页商品分组 -->
        <section v-for="(group, gIdx) in homeData.productGroups" :key="gIdx" class="group-section">
          <template v-if="group.products.length > 0">
            <div class="sec-div">
              <span class="sec-line" />
              <h2 class="sec-name">{{ group.title }}</h2>
              <span class="sec-line" />
            </div>
            <div class="p-grid">
              <article
                v-for="item in group.products"
                :key="item.hqProductId"
                class="p-card"
                :class="{ 'is-sold-out': item.soldOut }"
                @click="openProduct(item.hqProductId)"
              >
                <div class="p-img">
                  <img v-if="isImageUrl(item.mainImageUrl)" :src="item.mainImageUrl!" :alt="item.title" class="p-photo" />
                  <span v-else class="p-placeholder">{{ item.title.slice(0, 2) }}</span>
                  <span v-if="item.soldOut" class="sold-out-mask">已售罄</span>
                </div>
                <div class="p-body">
                  <div class="p-title">
                    <span v-for="lbl in item.fulfillmentLabels" :key="lbl" class="tag-o">{{ lbl }}</span>
                    {{ item.title }}
                  </div>
                  <div v-if="item.presaleHint" class="p-hint">{{ item.presaleHint }}</div>
                  <div class="p-foot">
                    <div class="price">
                      <span class="p-sym">¥</span>
                      <span class="p-num">{{ formatFen(item.minPrice) }}</span>
                      <span v-if="item.minOriginalPrice > item.minPrice" class="p-orig">¥{{ formatFen(item.minOriginalPrice) }}</span>
                    </div>
                    <span class="plus">+</span>
                  </div>
                </div>
              </article>
            </div>
          </template>
        </section>

        <!-- 全部商品 / 分类商品流 -->
        <section ref="catalog" class="catalog-section">
          <div class="sec-div">
            <span class="sec-line" />
            <h2 class="sec-name">全部商品</h2>
            <span class="sec-line" />
          </div>

          <div v-if="categories.length > 0" class="cat-tabs">
            <button
              type="button"
              class="cat-tab"
              :class="{ on: activeCategoryId === null }"
              @click="selectCategory(null)"
            >
              全部
            </button>
            <button
              v-for="cat in categories"
              :key="cat.id"
              type="button"
              class="cat-tab"
              :class="{ on: activeCategoryId === cat.id }"
              @click="selectCategory(cat.id)"
            >
              {{ cat.name }}
            </button>
          </div>

          <van-list
            v-model:loading="loadingMore"
            :finished="finished"
            finished-text="没有更多商品了"
            :immediate-check="false"
            @load="loadMoreProducts"
          >
            <div v-if="filteredProducts.length > 0" class="p-grid">
              <article
                v-for="item in filteredProducts"
                :key="item.hqProductId"
                class="p-card"
                :class="{ 'is-sold-out': item.soldOut }"
                @click="openProduct(item.hqProductId)"
              >
                <div class="p-img">
                  <img v-if="isImageUrl(item.mainImageUrl)" :src="item.mainImageUrl!" :alt="item.title" class="p-photo" />
                  <span v-else class="p-placeholder">{{ item.title.slice(0, 2) }}</span>
                  <span v-if="item.soldOut" class="sold-out-mask">已售罄</span>
                </div>
                <div class="p-body">
                  <div class="p-title">
                    <span v-for="lbl in item.fulfillmentLabels" :key="lbl" class="tag-o">{{ lbl }}</span>
                    {{ item.title }}
                  </div>
                  <div v-if="item.presaleHint" class="p-hint">{{ item.presaleHint }}</div>
                  <div class="p-foot">
                    <div class="price">
                      <span class="p-sym">¥</span>
                      <span class="p-num">{{ formatFen(item.minPrice) }}</span>
                      <span v-if="item.minOriginalPrice > item.minPrice" class="p-orig">¥{{ formatFen(item.minOriginalPrice) }}</span>
                    </div>
                    <span class="plus">+</span>
                  </div>
                </div>
              </article>
            </div>
            <van-empty v-else-if="!loadingMore" description="当前门店暂无在售商品" />
          </van-list>
        </section>
      </template>
    </main>

    <ShopTabbar :shop-code="shopCode" :active="route.query.tab === 'catalog' ? 'category' : 'home'" />
  </div>
</template>

<style scoped>
.shop-home {
  min-height: 100vh;
  background: var(--bg);
  padding-bottom: 12px;
}

.store-header {
  background: var(--brand-header-gradient);
  padding: 12px 12px 14px;
  color: var(--on-brand);
}

.store-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 10px;
}

.brand-left {
  display: flex;
  align-items: center;
  gap: 10px;
}

.logo-box {
  width: 38px;
  height: 38px;
  border-radius: 10px;
  background: var(--card);
  color: var(--brand);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 18px;
  font-weight: 800;
  flex-shrink: 0;
}

.name-row {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-bottom: 4px;
}

.s-name {
  margin: 0;
  font-size: 16px;
  font-weight: 700;
}

.s-cert {
  font-size: 10px;
  font-weight: 700;
  background: var(--gold);
  color: var(--text);
  padding: 1px 5px;
  border-radius: 3px;
}

.store-pill {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  background: rgba(0, 0, 0, 0.16);
  border: none;
  padding: 3px 9px;
  border-radius: 12px;
  font-size: 11px;
  color: var(--on-brand);
  cursor: pointer;
}

.search-bar {
  height: 36px;
  background: var(--card);
  border-radius: 18px;
  padding: 0 12px;
  display: flex;
  align-items: center;
  gap: 6px;
}

.search-ico {
  color: var(--sub);
  font-size: 15px;
}

.search-input {
  flex: 1;
  border: none;
  outline: none;
  background: transparent;
  font-size: 13px;
  color: var(--text);
}

.search-clear {
  border: none;
  background: transparent;
  color: var(--sub);
  font-size: 12px;
  cursor: pointer;
}

.notice-strip {
  background: var(--warning-soft);
  color: var(--warning-text);
  padding: 8px 12px;
  font-size: 12px;
  font-weight: 500;
  display: flex;
  align-items: center;
  gap: 6px;
}

.content {
  padding: 10px 12px 16px;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.skeleton-box {
  background: var(--card);
  border-radius: 12px;
  padding: 16px;
}

.hero-swipe {
  border-radius: 12px;
  overflow: hidden;
}

.banner-slide {
  height: 142px;
  background: linear-gradient(135deg, var(--purple) 0%, var(--brand) 100%);
  color: var(--on-brand);
  display: flex;
  align-items: center;
  cursor: pointer;
}

.banner-img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.banner-copy {
  padding: 16px;
  display: flex;
  flex-direction: column;
  gap: 5px;
}

.b-en {
  font-size: 10px;
  letter-spacing: 1px;
  opacity: 0.85;
}

.b-title {
  font-size: 18px;
  font-weight: 800;
}

.b-sub {
  font-size: 12px;
  opacity: 0.9;
}

.b-btn {
  margin-top: 4px;
  align-self: flex-start;
  background: var(--gold);
  color: var(--text);
  font-size: 11px;
  font-weight: 700;
  padding: 4px 12px;
  border-radius: 12px;
}

.cat-card {
  background: var(--card);
  border-radius: 12px;
  padding: 12px 6px;
  display: grid;
  grid-template-columns: repeat(5, 1fr);
  gap: 10px 4px;
}

.cat-item {
  border: none;
  background: transparent;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
  cursor: pointer;
  padding: 0;
}

.cat-ico {
  width: 40px;
  height: 40px;
  border-radius: 12px;
  background: var(--brand-soft);
  color: var(--brand);
  font-size: 16px;
  font-weight: 700;
  display: flex;
  align-items: center;
  justify-content: center;
  overflow: hidden;
}

.cat-ico-img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.cat-txt {
  font-size: 11px;
  color: var(--text);
  font-weight: 500;
}

.cat-item.active .cat-txt {
  color: var(--brand);
  font-weight: 700;
}

.sec-div {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 10px;
  margin-bottom: 10px;
}

.sec-line {
  width: 22px;
  height: 1px;
  background: var(--line);
}

.sec-name {
  margin: 0;
  font-size: 15px;
  font-weight: 700;
  color: var(--text);
}

.cat-tabs {
  display: flex;
  gap: 8px;
  overflow-x: auto;
  padding-bottom: 10px;
}

.cat-tab {
  flex-shrink: 0;
  border: 1px solid var(--line);
  background: var(--card);
  color: var(--text2);
  border-radius: 16px;
  padding: 5px 12px;
  font-size: 12px;
  cursor: pointer;
}

.cat-tab.on {
  border-color: var(--brand);
  background: var(--brand-soft);
  color: var(--brand);
  font-weight: 600;
}

.p-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px;
}

.p-card {
  background: var(--card);
  border-radius: 12px;
  overflow: hidden;
  display: flex;
  flex-direction: column;
  cursor: pointer;
}

.p-card.is-sold-out {
  opacity: 0.72;
}

.p-img {
  height: 144px;
  background: var(--brand-soft);
  position: relative;
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--brand);
  font-size: 20px;
  font-weight: 700;
}

.p-photo {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.sold-out-mask {
  position: absolute;
  inset: 0;
  background: var(--mask);
  color: var(--on-brand);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 13px;
  font-weight: 700;
}

.p-body {
  padding: 10px;
  display: flex;
  flex-direction: column;
  gap: 6px;
  flex: 1;
}

.p-title {
  font-size: 13px;
  font-weight: 500;
  line-height: 1.4;
  color: var(--text);
}

.tag-o {
  display: inline-block;
  font-size: 10px;
  font-weight: 500;
  color: var(--brand);
  border: 1px solid var(--brand);
  padding: 0 4px;
  border-radius: 3px;
  margin-right: 4px;
}

.p-hint {
  font-size: 10px;
  color: var(--warning-text);
  background: var(--warning-soft);
  padding: 2px 6px;
  border-radius: 4px;
  align-self: flex-start;
}

.p-foot {
  margin-top: auto;
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.price {
  display: flex;
  align-items: baseline;
  gap: 3px;
}

.p-sym {
  font-size: 11px;
  font-weight: 700;
  color: var(--brand);
}

.p-num {
  font-size: 17px;
  font-weight: 800;
  color: var(--brand);
}

.p-orig {
  font-size: 11px;
  color: var(--strike);
  text-decoration: line-through;
}

.plus {
  width: 24px;
  height: 24px;
  border-radius: 12px;
  background: var(--brand);
  color: var(--on-brand);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 16px;
  font-weight: 700;
}
</style>
