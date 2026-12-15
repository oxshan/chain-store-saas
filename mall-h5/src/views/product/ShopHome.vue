<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import ShopTabbar from '@/components/ShopTabbar.vue'
import { productApi } from '@/api/product'
import { useCurrentStore } from '@/composables/useCurrentStore'
import type { MallCategory, MallProductCard, ShopInfo } from '@/types/product'
import { FULFILLMENT_TAG, priceText } from '@/utils/product'

// 店铺首页（原型「C 端 H5 · 核心购物流程」01）：分类入口 + 本店商品。首页装修（轮播、商品分组）随 F10 加入。
const props = defineProps<{ shopCode: string }>()
const route = useRoute()
const router = useRouter()
const api = productApi(props.shopCode)
const { storeId, locationId } = useCurrentStore(props.shopCode, route.query.store)

const shop = ref<ShopInfo | null>(null)
const categories = ref<MallCategory[]>([])
const activeCategory = ref<string | null>(null)
const products = ref<MallProductCard[]>([])
const cursor = ref<string | null>(null)
const loading = ref(false)
const finished = ref(false)
const failed = ref(false)
const topCategories = computed(() => categories.value.slice(0, 10))

async function loadMore() {
  if (loading.value || finished.value) return
  loading.value = true
  try {
    const page = await api.list(locationId(), activeCategory.value, cursor.value)
    products.value.push(...page.list)
    cursor.value = page.nextCursor
    finished.value = !page.hasMore
    failed.value = false
  } catch {
    failed.value = true
  } finally {
    loading.value = false
  }
}

function selectCategory(id: string | null) {
  activeCategory.value = activeCategory.value === id ? null : id
  products.value = []
  cursor.value = null
  finished.value = false
  void loadMore()
}

function open(product: MallProductCard) {
  void router.push({ name: 'product-detail', params: { shopCode: props.shopCode, id: product.hqProductId } })
}

onMounted(async () => {
  const [info, tree] = await Promise.all([api.shop().catch(() => null), api.categories().catch(() => [])])
  shop.value = info
  categories.value = tree
  await loadMore()
})
</script>

<template>
  <div class="page">
    <header class="hero">
      <div class="shop">
        <div class="logo">{{ (shop?.name ?? shopCode).slice(0, 1) }}</div>
        <div>
          <div class="name">{{ shop?.name ?? shopCode }}</div>
          <div class="store">
            <van-icon name="location-o" />
            {{ storeId ? `门店 ${storeId}` : '未选择门店' }}
          </div>
        </div>
      </div>
    </header>

    <section v-if="topCategories.length" class="card categories">
      <button
        v-for="c in topCategories"
        :key="c.id"
        type="button"
        class="category"
        :class="{ active: activeCategory === c.id }"
        @click="selectCategory(c.id)"
      >
        <span class="category-icon">{{ c.name.slice(0, 1) }}</span>
        <span class="category-name">{{ c.name }}</span>
      </button>
    </section>

    <div class="section-title">
      <span class="line" />
      {{ activeCategory ? categories.find((c) => c.id === activeCategory)?.name : '本店商品' }}
      <span class="line" />
    </div>

    <van-list
      :loading="loading"
      :finished="finished"
      :error="failed"
      error-text="加载失败，点击重试"
      finished-text="没有更多了"
      @load="loadMore"
      @update:error="failed = $event"
    >
      <div class="grid">
        <article v-for="p in products" :key="p.hqProductId" class="goods" @click="open(p)">
          <div class="cover">
            <img v-if="p.mainImageUrl" :src="p.mainImageUrl" alt="" />
            <van-icon v-else name="photo-o" class="no-image" />
          </div>
          <div class="goods-body">
            <div class="goods-title">
              <span class="tag" :class="{ pickup: p.fulfillmentType === 'PICKUP_ONLY' }">{{ FULFILLMENT_TAG[p.fulfillmentType] }}</span>
              {{ p.title }}
            </div>
            <div class="price-row">
              <span class="price"><small>¥</small>{{ priceText(p.minPrice) }}</span>
              <span v-if="p.minOriginalPrice > p.minPrice" class="strike">¥{{ priceText(p.minOriginalPrice) }}</span>
            </div>
          </div>
        </article>
      </div>
      <van-empty v-if="finished && !products.length" description="这个门店暂时没有在售商品" />
    </van-list>

    <ShopTabbar :shop-code="shopCode" active="home" />
  </div>
</template>

<style scoped>
.page {
  min-height: 100vh;
  background: var(--bg);
}
.hero {
  background: var(--brand-header-gradient);
  color: var(--on-brand);
  padding: 16px 12px 40px;
}
.shop {
  display: flex;
  align-items: center;
  gap: 10px;
}
.logo {
  width: 44px;
  height: 44px;
  border-radius: 12px;
  background: var(--card);
  color: var(--brand);
  font-size: 20px;
  font-weight: 700;
  display: grid;
  place-items: center;
}
.name {
  font-size: 18px;
  font-weight: 700;
}
.store {
  margin-top: 4px;
  font-size: 12px;
  opacity: 0.9;
}
.card {
  background: var(--card);
  border-radius: 12px;
  margin: -28px 10px 0;
  position: relative;
}
.categories {
  display: grid;
  grid-template-columns: repeat(5, 1fr);
  gap: 8px 0;
  padding: 12px 4px;
}
.category {
  border: 0;
  background: transparent;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
  cursor: pointer;
  color: var(--text);
}
.category-icon {
  width: 40px;
  height: 40px;
  border-radius: 12px;
  background: var(--brand-soft);
  color: var(--brand);
  display: grid;
  place-items: center;
  font-weight: 600;
}
.category.active .category-icon {
  background: var(--brand);
  color: var(--on-brand);
}
.category-name {
  font-size: 12px;
}
.category.active .category-name {
  color: var(--brand);
  font-weight: 600;
}
.section-title {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 12px;
  margin: 20px 0 12px;
  font-size: 16px;
  font-weight: 700;
}
.section-title .line {
  width: 32px;
  height: 1px;
  background: var(--line);
}
.grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 8px;
  padding: 0 10px;
}
.goods {
  background: var(--card);
  border-radius: 10px;
  overflow: hidden;
  cursor: pointer;
}
.cover {
  aspect-ratio: 1;
  background: var(--fill);
  display: grid;
  place-items: center;
}
.cover img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}
.no-image {
  font-size: 40px;
  color: var(--strike);
}
.goods-body {
  padding: 8px;
}
.goods-title {
  font-size: 14px;
  line-height: 20px;
  color: var(--text);
  display: -webkit-box;
  -webkit-line-clamp: 2;
  line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  min-height: 40px;
}
.tag {
  font-size: 11px;
  padding: 0 4px;
  border-radius: 3px;
  color: var(--brand);
  border: 1px solid var(--brand);
  margin-right: 2px;
}
.tag.pickup {
  color: var(--success);
  border-color: var(--success-soft);
  background: var(--success-soft);
}
.price-row {
  margin-top: 6px;
  display: flex;
  align-items: baseline;
  gap: 4px;
}
.price {
  color: var(--brand);
  font-size: 18px;
  font-weight: 700;
}
.price small {
  font-size: 12px;
}
.strike {
  color: var(--strike);
  font-size: 12px;
  text-decoration: line-through;
}
</style>
