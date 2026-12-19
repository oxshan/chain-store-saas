<script setup lang="ts">
import { showToast } from 'vant'
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ApiError } from '@/api'
import { productApi } from '@/api/product'
import { useCurrentStore } from '@/composables/useCurrentStore'
import type { MallProductDetail } from '@/types/product'
import { FULFILLMENT_TAG, defaultSelection, findSku, presaleNotice, priceText, valueAvailable } from '@/utils/product'

// 商品详情（原型「C 端 H5 · 核心购物流程」03，含提前预订提示与规格弹层）。加购、下单随购物车（F10 / F11）接入。
const props = defineProps<{ shopCode: string; id: string }>()
const router = useRouter()
const api = productApi(props.shopCode)
const { locationId } = useCurrentStore(props.shopCode)

const product = ref<MallProductDetail | null>(null)
const notFound = ref(false)
const selected = reactive<Record<string, string>>({})
const optionValues = reactive<Record<string, string>>({})
const quantity = ref(1)
const showSku = ref(false)

const specNames = computed(() => product.value?.specs.map((s) => s.name) ?? [])
const currentSku = computed(() => (product.value ? findSku(product.value.skus, selected, specNames.value) : null))
const displayPrice = computed(() => currentSku.value?.price ?? product.value?.minPrice ?? 0)
const displayOriginal = computed(() => currentSku.value?.originalPrice ?? product.value?.minOriginalPrice ?? 0)
const images = computed(() => (product.value?.imageUrls ?? []).filter((u): u is string => !!u))
const selectionText = computed(() => {
  if (!product.value || specNames.value.length === 0) return '默认规格'
  return currentSku.value ? currentSku.value.specText : `请选择 ${specNames.value.filter((n) => !selected[n]).join('、')}`
})

onMounted(async () => {
  try {
    product.value = await api.detail(props.id, locationId())
    Object.assign(selected, defaultSelection(product.value.skus))
  } catch (e) {
    if (e instanceof ApiError) {
      notFound.value = true
    } else {
      throw e
    }
  }
})

function pick(name: string, value: string) {
  if (!product.value || !valueAvailable(product.value.skus, selected, name, value)) return
  selected[name] = selected[name] === value ? '' : value
}

function addToCart() {
  if (!product.value) return
  if (!currentSku.value || !currentSku.value.onSale) {
    showSku.value = true
    showToast('请选择规格')
    return
  }
  const missing = product.value.options.find((o) => o.required && !optionValues[o.id]?.trim())
  if (missing) {
    showSku.value = true
    showToast(`请选择${missing.name}`)
    return
  }
  showToast('购物车即将上线')
}

function back() {
  if (window.history.length > 1) {
    router.back()
  } else {
    void router.replace({ name: 'shop-home', params: { shopCode: props.shopCode } })
  }
}
</script>

<template>
  <div class="page">
    <van-nav-bar left-arrow :border="false" class="nav" @click-left="back" />

    <van-empty v-if="notFound" image="search" description="商品已下架或不存在">
      <van-button round type="primary" @click="router.replace({ name: 'shop-home', params: { shopCode } })">去首页逛逛</van-button>
    </van-empty>

    <template v-else-if="product">
      <van-swipe v-if="images.length" class="gallery" indicator-color="var(--on-brand)">
        <van-swipe-item v-for="url in images" :key="url"><img :src="url" alt="" /></van-swipe-item>
      </van-swipe>
      <div v-else class="gallery placeholder"><van-icon name="photo-o" /></div>

      <section class="block">
        <div class="price-row">
          <span class="price"><small>¥</small>{{ priceText(displayPrice) }}</span>
          <span v-if="displayOriginal > displayPrice" class="strike">¥{{ priceText(displayOriginal) }}</span>
        </div>
        <h1 class="title">{{ product.title }}</h1>
        <p v-if="product.subtitle" class="subtitle">{{ product.subtitle }}</p>
        <div v-if="product.presaleLeadMinutes > 0" class="presale">
          {{ presaleNotice(product.presaleLeadMinutes) }} · {{ FULFILLMENT_TAG[product.fulfillmentType] }}
        </div>
      </section>

      <van-cell-group inset class="cells">
        <van-cell title="规格" :value="selectionText" is-link @click="showSku = true" />
        <van-cell title="配送" :value="FULFILLMENT_TAG[product.fulfillmentType]" />
        <van-cell title="服务" :value="product.sevenDayReturn ? '支持七天无理由退货' : '不支持七天无理由退货'" />
      </van-cell-group>

      <section class="block detail">
        <div class="detail-title">商品详情</div>
        <!-- detailHtml 已在后端保存时按白名单清洗（去掉脚本、事件属性、javascript: 链接） -->
        <div v-if="product.detailHtml" class="rich" v-html="product.detailHtml" />
        <van-empty v-else description="暂无详情" image-size="60" />
      </section>

      <van-action-bar placeholder>
        <van-action-bar-icon icon="wap-home-o" text="首页" @click="router.push({ name: 'shop-home', params: { shopCode } })" />
        <van-action-bar-button type="warning" text="加入购物车" class="cart-btn" @click="addToCart" />
        <van-action-bar-button type="danger" text="立即购买" @click="addToCart" />
      </van-action-bar>

      <van-popup v-model:show="showSku" position="bottom" round closeable>
        <div class="sku-panel">
          <div class="sku-head">
            <div class="sku-thumb">
              <img v-if="product.mainImageUrl" :src="product.mainImageUrl" alt="" />
              <van-icon v-else name="photo-o" />
            </div>
            <div>
              <div class="price"><small>¥</small>{{ priceText(displayPrice) }}</div>
              <div v-if="product.presaleLeadMinutes > 0" class="presale-text">{{ presaleNotice(product.presaleLeadMinutes) }}</div>
              <div class="sub">{{ selectionText }}</div>
            </div>
          </div>
          <div v-for="group in product.specs" :key="group.name" class="sku-group">
            <div class="group-name">{{ group.name }}</div>
            <div class="chips">
              <button
                v-for="value in group.values"
                :key="value"
                type="button"
                class="chip"
                :class="{ active: selected[group.name] === value }"
                :disabled="!valueAvailable(product.skus, selected, group.name, value)"
                @click="pick(group.name, value)"
              >
                {{ value }}
              </button>
            </div>
          </div>
          <div v-for="option in product.options" :key="option.id" class="sku-group">
            <div class="group-name">{{ option.name }}<span v-if="option.required" class="required">必选</span></div>
            <div v-if="option.type === 'SELECT'" class="chips">
              <button
                v-for="choice in option.choices"
                :key="choice"
                type="button"
                class="chip"
                :class="{ active: optionValues[option.id] === choice }"
                @click="optionValues[option.id] = optionValues[option.id] === choice ? '' : choice"
              >
                {{ choice }}
              </button>
            </div>
            <van-field v-else v-model="optionValues[option.id]" class="text-option" maxlength="20" :placeholder="`填写${option.name}`" />
          </div>
          <div class="sku-group quantity">
            <div class="group-name">购买数量</div>
            <van-stepper v-model="quantity" min="1" max="99" integer />
          </div>
          <div class="sku-actions">
            <van-button round block class="cart-btn" @click="addToCart">加入购物车</van-button>
            <van-button round block type="primary" @click="addToCart">立即购买</van-button>
          </div>
        </div>
      </van-popup>
    </template>

    <van-loading v-else class="loading" vertical>加载中…</van-loading>
  </div>
</template>

<style scoped>
.page {
  min-height: 100vh;
  background: var(--bg);
}
.nav {
  position: absolute;
  left: 0;
  right: 0;
  z-index: 2;
  background: transparent;
}
.gallery {
  width: 100%;
  aspect-ratio: 1;
  background: var(--fill);
}
.gallery img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}
.gallery.placeholder {
  display: grid;
  place-items: center;
  font-size: 64px;
  color: var(--strike);
}
.block {
  background: var(--card);
  padding: 12px 16px;
}
.price-row {
  display: flex;
  align-items: baseline;
  gap: 6px;
}
.price {
  color: var(--brand);
  font-size: 26px;
  font-weight: 700;
}
.price small {
  font-size: 15px;
}
.strike {
  color: var(--strike);
  font-size: 13px;
  text-decoration: line-through;
}
.title {
  margin: 8px 0 0;
  font-size: 17px;
  line-height: 24px;
  font-weight: 600;
}
.subtitle {
  margin: 4px 0 0;
  color: var(--sub);
  font-size: 13px;
}
.presale {
  margin-top: 10px;
  padding: 6px 10px;
  border-radius: 6px;
  background: var(--warning-soft);
  color: var(--warning-text);
  font-size: 13px;
}
.cells {
  margin: 10px 10px;
}
.detail-title {
  font-weight: 600;
  margin-bottom: 8px;
}
.rich {
  font-size: 14px;
  line-height: 1.7;
  color: var(--text2);
  word-break: break-word;
}
.rich :deep(img) {
  max-width: 100%;
  height: auto;
}
.cart-btn {
  background: var(--cart-gradient);
  color: var(--on-brand);
  border: 0;
}
.sku-panel {
  padding: 16px;
  max-height: 80vh;
  overflow-y: auto;
}
.sku-head {
  display: flex;
  gap: 12px;
  padding-bottom: 12px;
  border-bottom: 1px solid var(--line);
}
.sku-thumb {
  width: 80px;
  height: 80px;
  border-radius: 8px;
  background: var(--fill);
  display: grid;
  place-items: center;
  overflow: hidden;
  font-size: 32px;
  color: var(--strike);
}
.sku-thumb img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}
.presale-text {
  color: var(--warning-text);
  font-size: 12px;
  margin-top: 2px;
}
.sub {
  color: var(--sub);
  font-size: 12px;
  margin-top: 2px;
}
.sku-group {
  padding: 12px 0;
  border-bottom: 1px solid var(--line);
}
.group-name {
  font-size: 14px;
  font-weight: 600;
  margin-bottom: 8px;
}
.required {
  margin-left: 6px;
  font-size: 11px;
  color: var(--brand);
  font-weight: normal;
}
.chips {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}
.chip {
  border: 1px solid var(--fill);
  background: var(--fill);
  color: var(--text);
  border-radius: 6px;
  padding: 6px 14px;
  font-size: 13px;
  cursor: pointer;
}
.chip.active {
  border-color: var(--brand);
  background: var(--brand-soft);
  color: var(--brand);
}
.chip:disabled {
  color: var(--strike);
  cursor: not-allowed;
}
.text-option {
  background: var(--fill);
  border-radius: 6px;
}
.quantity {
  display: flex;
  justify-content: space-between;
  align-items: center;
  border-bottom: 0;
}
.quantity .group-name {
  margin: 0;
}
.sku-actions {
  display: flex;
  gap: 8px;
  margin-top: 8px;
}
.loading {
  padding-top: 40vh;
}
</style>
