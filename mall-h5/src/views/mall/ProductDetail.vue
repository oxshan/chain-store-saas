<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { showToast } from 'vant'
import { mallBrowseApi } from '@/api/mall'
import { isLoggedIn } from '@/api/session'
import { useCart } from '@/composables/useCart'
import { useCartStore } from '@/composables/useCartStore'
import { cartAddition, maxQty } from '@/utils/cart'
import { useCheckoutStore } from '@/stores/useCheckoutStore'
import type { MallProductDetail, MallSku } from '@/types/mall'
import { formatFen } from '@/utils/mall'

const props = defineProps<{ shopCode: string; hqProductId: string }>()
const router = useRouter()
const route = useRoute()
const checkout = useCheckoutStore()
const { summary, storeId, failed, reload } = useCartStore(() => props.shopCode)
const { cart, change, pending, retry, dismiss, busy, error } =
  useCart(() => props.shopCode, () => storeId.value, () => props.hqProductId)

const api = computed(() => mallBrowseApi(props.shopCode))
const loading = ref(true)
const detail = ref<MallProductDetail | null>(null)
const currentImageIdx = ref(0)
const showSkuSheet = ref(false)
const selectedSkuId = ref<string | null>(null)
const quantity = ref(1)
const optionValues = reactive<Record<string, string>>({})

const gallery = computed(() => {
  if (!detail.value) return []
  if (detail.value.imageUrls.length > 0) return detail.value.imageUrls
  return detail.value.mainImageUrl ? [detail.value.mainImageUrl] : []
})

const selectedSku = computed<MallSku | null>(() => {
  if (!detail.value) return null
  return detail.value.skus.find((s) => s.skuId === selectedSkuId.value) ?? detail.value.skus[0] ?? null
})

const maxQuantity = computed(() => maxQty(selectedSku.value?.availableStock ?? null))
const locked = computed(() => busy.value || !!pending.value)

function isImageUrl(key: string | null | undefined): boolean {
  return Boolean(key && /^https?:\/\//i.test(key.trim()))
}

async function loadDetail(signal: AbortSignal) {
  loading.value = true
  detail.value = null
  showSkuSheet.value = false
  currentImageIdx.value = 0
  if (!summary.value) return
  try {
    const data = await api.value.productDetail(props.hqProductId, storeId.value ?? undefined, signal)
    if (signal.aborted) return
    detail.value = data
    const firstBuyable = data.skus.find((s) => !s.soldOut) ?? data.skus[0] ?? null
    selectedSkuId.value = firstBuyable?.skuId ?? null
    quantity.value = 1
    initDefaultOptions(firstBuyable)
  } catch {
    if (!signal.aborted) detail.value = null
  } finally {
    if (!signal.aborted) loading.value = false
  }
}

function initDefaultOptions(sku: MallSku | null) {
  for (const key of Object.keys(optionValues)) delete optionValues[key]
  if (!sku) return
  for (const opt of sku.options) {
    if (opt.required && opt.type === 'SELECT' && opt.choices.length > 0) {
      optionValues[opt.id] = opt.choices[0] ?? ''
    }
  }
}

function selectSku(sku: MallSku) {
  if (sku.soldOut || sku.skuId === selectedSkuId.value) return
  selectedSkuId.value = sku.skuId
  quantity.value = 1
  initDefaultOptions(sku)
}

function handleAddToCart() {
  if (!selectedSku.value || locked.value) return
  if (!storeId.value) return showToast('暂无可用门店')
  if (!isLoggedIn()) {
    return router.push({ name: 'login', params: { shopCode: props.shopCode }, query: { redirect: route.fullPath } })
  }
  const item = cartAddition(selectedSku.value, quantity.value, optionValues)
  if (typeof item === 'string') return showToast(item)
  void change({ kind: 'add', item })
}

watch(cart, data => {
  if (!data) return
  showSkuSheet.value = false
  showToast('已加入购物车')
})

function handleBuyNow() {
  if (!selectedSku.value || !detail.value || !summary.value || locked.value) return
  if (!storeId.value) return showToast('暂无可用门店')
  const item = cartAddition(selectedSku.value, quantity.value, optionValues)
  if (typeof item === 'string') return showToast(item)
  const { title, mainImageUrl, fulfillmentType } = detail.value
  const extras = item.options.map(option => option.value).join(' · ')
  showSkuSheet.value = false
  void router.push(checkout.start({
    shop: summary.value, storeId: storeId.value,
    source: {
      kind: 'direct', items: [item], restriction: fulfillmentType,
      lines: [{ title, mainImageUrl, specText: selectedSku.value.specText, qty: item.qty, extras }],
    },
  }))
}

function goBack() {
  if (window.history.length > 1) {
    router.back()
  } else {
    void router.replace({ name: 'shop-home', params: { shopCode: props.shopCode } })
  }
}

watch(
  [() => props.shopCode, () => props.hqProductId, summary, storeId],
  (_, __, cleanup) => {
    const controller = new AbortController()
    cleanup(() => controller.abort())
    void loadDetail(controller.signal)
  },
  { immediate: true, flush: 'sync' },
)
</script>

<template>
  <div class="detail-page">
    <van-empty v-if="failed" description="门店加载失败"><van-button @click="reload">重试</van-button></van-empty>
    <van-skeleton v-else-if="loading" title :row="8" class="skeleton-box" />

    <template v-else-if="detail">
      <!-- 主图轮播 -->
      <div class="hero">
        <button type="button" class="back-btn" aria-label="返回" @click="goBack">
          <van-icon name="arrow-left" />
        </button>

        <van-swipe v-if="gallery.length > 0" :show-indicators="false" class="hero-swipe" @change="(i) => (currentImageIdx = i)">
          <van-swipe-item v-for="(img, idx) in gallery" :key="idx">
            <img v-if="isImageUrl(img)" :src="img" :alt="detail.title" class="hero-img" />
            <div v-else class="hero-placeholder">{{ detail.title }}</div>
          </van-swipe-item>
        </van-swipe>
        <div v-else class="hero-placeholder">{{ detail.title }}</div>

        <span v-if="gallery.length > 0" class="counter">{{ currentImageIdx + 1 }} / {{ gallery.length }}</span>
      </div>

      <!-- 价格与履约提示卡 -->
      <section class="card">
        <div class="price-row">
          <span class="price-now">¥{{ formatFen(selectedSku?.price ?? detail.minPrice) }}</span>
          <span
            v-if="(selectedSku?.originalPrice ?? detail.minOriginalPrice) > (selectedSku?.price ?? detail.minPrice)"
            class="price-orig"
          >
            ¥{{ formatFen(selectedSku?.originalPrice ?? detail.minOriginalPrice) }}
          </span>
          <span v-if="detail.soldOut" class="sold-out-tag">已售罄</span>
        </div>

        <h1 class="p-title">{{ detail.title }}</h1>
        <p v-if="detail.subtitle" class="p-sub">{{ detail.subtitle }}</p>

        <div class="badge-row">
          <span v-for="lbl in detail.fulfillmentLabels" :key="lbl" class="ful-tag">{{ lbl }}</span>
          <span v-if="detail.sevenDayReturn" class="service-tag">支持七天无理由</span>
          <span v-if="detail.totalStock != null" class="stock-tag">当前门店可售 {{ detail.totalStock }} 件</span>
        </div>

        <div v-if="detail.presaleHint" class="preorder-box">
          <van-icon name="clock-o" />
          <span>{{ detail.presaleHint }}</span>
        </div>
      </section>

      <!-- 规格选择触发条 -->
      <section class="card spec-trigger" @click="showSkuSheet = true">
        <div class="spec-label">已选规格</div>
        <div class="spec-val">
          <span>{{ selectedSku?.specText || '默认规格' }}</span>
          <van-icon name="arrow" />
        </div>
      </section>

      <!-- 商品详情富文本 -->
      <section class="card">
        <h2 class="sec-title">商品详情</h2>
        <!-- detailHtml 已由后端保存时做过白名单安全清洗 -->
        <!-- eslint-disable-next-line vue/no-v-html -->
        <div v-if="detail.detailHtml" class="rich-html" v-html="detail.detailHtml" />
        <div v-else class="empty-detail">暂无更多图文详情</div>
      </section>

      <!-- 底部固定操作条 -->
      <div class="bottom-bar">
        <router-link class="cart-link" :to="{ name: 'cart', params: { shopCode }, query: { store: route.query.store } }">
          <van-icon name="shopping-cart-o" size="22" />购物车
        </router-link>
        <div class="dual-bar">
          <button type="button" class="btn-cart" :disabled="detail.soldOut" @click="showSkuSheet = true">
            加入购物车
          </button>
          <button type="button" class="btn-buy" :disabled="detail.soldOut" @click="showSkuSheet = true">
            {{ detail.soldOut ? '已售罄' : '立即购买' }}
          </button>
        </div>
      </div>

      <!-- SKU 规格选择弹层 -->
      <van-popup v-model:show="showSkuSheet" position="bottom" round closeable>
        <div class="sku-sheet">
          <fieldset :disabled="locked">
          <div class="sheet-head">
            <div class="thumb">
              <img
                v-if="isImageUrl(detail.mainImageUrl)"
                :src="detail.mainImageUrl!"
                :alt="detail.title"
                class="thumb-img"
              />
              <span v-else>{{ detail.title.slice(0, 2) }}</span>
            </div>
            <div class="sheet-info">
              <div class="sheet-price">¥{{ formatFen(selectedSku?.price ?? detail.minPrice) }}</div>
              <div class="sheet-stock">
                <span v-if="selectedSku?.availableStock != null">库存 {{ selectedSku.availableStock }} 件</span>
                <span v-else>规格：{{ selectedSku?.specText || '默认' }}</span>
              </div>
              <div v-if="detail.presaleHint" class="sheet-preorder">{{ detail.presaleHint }}</div>
            </div>
          </div>

          <div class="sheet-group">
            <div class="g-title">选择规格</div>
            <div class="chips">
              <button
                v-for="sku in detail.skus"
                :key="sku.skuId"
                type="button"
                class="chip"
                :class="{ on: selectedSku?.skuId === sku.skuId, disabled: sku.soldOut }"
                :disabled="sku.soldOut"
                @click="selectSku(sku)"
              >
                <span>{{ sku.specText || '默认规格' }}</span>
                <span v-if="sku.soldOut" class="chip-note">（无货）</span>
                <span v-else-if="sku.availableStock != null" class="chip-note">（余 {{ sku.availableStock }}）</span>
              </button>
            </div>
          </div>

          <div v-for="opt in selectedSku?.options ?? []" :key="opt.id" class="sheet-group">
            <div class="g-title">
              <span>{{ opt.name }}</span>
              <span v-if="opt.required" class="req-mark">必选</span>
            </div>
            <div v-if="opt.type === 'SELECT'" class="chips">
              <button
                v-for="choice in opt.choices"
                :key="choice"
                type="button"
                class="chip"
                :class="{ on: optionValues[opt.id] === choice }"
                @click="optionValues[opt.id] = !opt.required && optionValues[opt.id] === choice ? '' : choice"
              >
                {{ choice }}
              </button>
            </div>
            <input
              v-else
              v-model="optionValues[opt.id]"
              type="text"
              class="opt-input"
              :placeholder="`请输入${opt.name}`"
              maxlength="200"
            />
          </div>

          <div class="qty-row">
            <span class="g-title">购买数量</span>
            <van-stepper v-model="quantity" :min="1" :max="maxQuantity" :disabled="locked" integer />
          </div>
          </fieldset>
          <p v-if="error" role="alert">{{ error }}</p>
          <div v-if="pending" class="dual-bar">
            <button class="cancel-retry" :disabled="busy" @click="dismiss">放弃重试</button>
            <button class="btn-cart" :disabled="busy" @click="retry">重试本次加购</button>
          </div>
          <div v-else class="dual-bar">
            <button type="button" class="btn-cart" :disabled="selectedSku?.soldOut || busy" @click="handleAddToCart">
              {{ busy ? '加购中…' : '加入购物车' }}
            </button>
            <button type="button" class="btn-buy" :disabled="selectedSku?.soldOut || busy" @click="handleBuyNow">
              立即购买
            </button>
          </div>
        </div>
      </van-popup>
    </template>

    <van-empty v-else description="商品不存在或已下架">
      <van-button type="primary" round size="small" @click="goBack">返回逛逛</van-button>
    </van-empty>
  </div>
</template>

<style scoped>
.detail-page {
  min-height: 100vh;
  background: var(--bg);
  padding-bottom: 74px;
}

.skeleton-box {
  background: var(--card);
  padding: 16px;
}

.hero {
  height: 300px;
  background: var(--brand-soft);
  position: relative;
  display: flex;
  align-items: center;
  justify-content: center;
}

.hero-swipe {
  width: 100%;
  height: 100%;
}

.hero-img {
  width: 100%;
  height: 300px;
  object-fit: cover;
}

.hero-placeholder {
  width: 100%;
  height: 300px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--brand);
  font-size: 18px;
  font-weight: 700;
  padding: 20px;
  text-align: center;
}

.back-btn {
  position: absolute;
  top: 12px;
  left: 12px;
  z-index: 2;
  width: 34px;
  height: 34px;
  border-radius: 17px;
  border: none;
  background: var(--scrim-medium);
  color: var(--on-brand);
  display: flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
}

.counter {
  position: absolute;
  right: 12px;
  bottom: 12px;
  background: var(--scrim-strong);
  color: var(--on-brand);
  font-size: 11px;
  padding: 2px 9px;
  border-radius: 10px;
}

.card {
  background: var(--card);
  padding: 14px;
  margin-bottom: 10px;
}

.price-row {
  display: flex;
  align-items: baseline;
  gap: 8px;
  margin-bottom: 6px;
}

.price-now {
  font-size: 24px;
  font-weight: 800;
  color: var(--brand);
}

.price-orig {
  font-size: 12px;
  color: var(--strike);
  text-decoration: line-through;
}

.sold-out-tag {
  font-size: 11px;
  background: var(--fill);
  color: var(--sub);
  padding: 2px 8px;
  border-radius: 10px;
}

.p-title {
  margin: 0;
  font-size: 16px;
  font-weight: 700;
  line-height: 1.4;
}

.p-sub {
  margin: 4px 0 0;
  font-size: 12px;
  color: var(--sub);
}

.badge-row {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 10px;
}

.ful-tag {
  font-size: 11px;
  padding: 2px 7px;
  border-radius: 4px;
  background: var(--brand-soft);
  color: var(--brand);
  font-weight: 600;
}

.service-tag {
  font-size: 11px;
  padding: 2px 7px;
  border-radius: 4px;
  background: var(--success-soft);
  color: var(--success);
}

.stock-tag {
  font-size: 11px;
  padding: 2px 7px;
  border-radius: 4px;
  background: var(--fill);
  color: var(--text2);
}

.preorder-box {
  margin-top: 10px;
  background: var(--warning-soft);
  color: var(--warning-text);
  font-size: 12px;
  font-weight: 600;
  padding: 8px 10px;
  border-radius: 6px;
  display: flex;
  align-items: center;
  gap: 6px;
}

.spec-trigger {
  display: flex;
  justify-content: space-between;
  align-items: center;
  cursor: pointer;
}

.spec-label {
  font-size: 13px;
  color: var(--sub);
}

.spec-val {
  display: flex;
  align-items: center;
  gap: 4px;
  font-size: 13px;
  font-weight: 600;
  color: var(--text);
}

.sec-title {
  margin: 0 0 10px;
  font-size: 14px;
  font-weight: 700;
}

.rich-html {
  font-size: 13px;
  line-height: 1.65;
  color: var(--text2);
}

.empty-detail {
  font-size: 13px;
  color: var(--sub);
  padding: 12px 0;
}

.bottom-bar {
  display: grid;
  grid-template-columns: 44px 1fr;
  gap: 10px;
  position: fixed;
  left: 0;
  right: 0;
  bottom: 0;
  background: var(--card);
  border-top: 1px solid var(--line);
  padding: 10px 14px;
}

.cart-link {
  display: grid;
  justify-items: center;
  font-size: 11px;
  color: var(--text2);
}

.sku-sheet fieldset {
  border: 0;
  padding: 0;
  margin: 0;
  min-width: 0;
}

.sku-sheet [role="alert"] {
  font-size: 13px;
  color: var(--danger);
}

.cancel-retry {
  border: none;
  background: var(--fill);
  color: var(--text2);
}

.dual-bar {
  display: grid;
  grid-template-columns: 1fr 1fr;
  height: 42px;
  border-radius: 21px;
  overflow: hidden;
}

.btn-cart {
  border: none;
  background: var(--cart-gradient);
  color: var(--on-brand);
  font-size: 14px;
  font-weight: 700;
  cursor: pointer;
}

.btn-buy {
  border: none;
  background: var(--brand-gradient);
  color: var(--on-brand);
  font-size: 14px;
  font-weight: 700;
  cursor: pointer;
}

.btn-cart:disabled,
.btn-buy:disabled {
  opacity: 0.45;
  cursor: not-allowed;
}

.sku-sheet {
  padding: 16px 14px 18px;
}

.sheet-head {
  display: flex;
  gap: 12px;
  padding-bottom: 12px;
  border-bottom: 1px solid var(--line);
}

.thumb {
  width: 76px;
  height: 76px;
  border-radius: 8px;
  background: var(--brand-soft);
  color: var(--brand);
  display: flex;
  align-items: center;
  justify-content: center;
  font-weight: 700;
  overflow: hidden;
  flex-shrink: 0;
}

.thumb-img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.sheet-info {
  display: flex;
  flex-direction: column;
  justify-content: flex-end;
  gap: 4px;
}

.sheet-price {
  font-size: 22px;
  font-weight: 800;
  color: var(--brand);
  line-height: 1;
}

.sheet-stock {
  font-size: 12px;
  color: var(--sub);
}

.sheet-preorder {
  font-size: 11px;
  color: var(--warning-text);
  font-weight: 600;
}

.sheet-group {
  padding: 12px 0;
  border-bottom: 1px solid var(--line);
}

.g-title {
  font-size: 13px;
  font-weight: 700;
  margin-bottom: 8px;
  display: flex;
  align-items: center;
  gap: 6px;
}

.req-mark {
  font-size: 10px;
  color: var(--brand);
  background: var(--brand-soft);
  padding: 1px 5px;
  border-radius: 3px;
}

.chips {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.chip {
  font-size: 12px;
  padding: 6px 12px;
  border-radius: 6px;
  background: var(--fill);
  color: var(--text);
  border: 1px solid transparent;
  cursor: pointer;
}

.chip.on {
  background: var(--brand-soft);
  color: var(--brand);
  border-color: var(--brand);
  font-weight: 600;
}

.chip.disabled {
  color: var(--strike);
  text-decoration: line-through;
  cursor: not-allowed;
}

.chip-note {
  font-size: 11px;
  color: var(--sub);
}

.opt-input {
  width: 100%;
  height: 36px;
  border: 1px solid var(--line);
  border-radius: 8px;
  background: var(--fill);
  padding: 0 10px;
  font-size: 12px;
  box-sizing: border-box;
}

.qty-row {
  padding: 12px 0 16px;
  display: flex;
  justify-content: space-between;
  align-items: center;
}
</style>
