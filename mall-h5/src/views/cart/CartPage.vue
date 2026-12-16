<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { showToast } from 'vant'
import { useCheckoutStore } from '@/stores/useCheckoutStore'
import { cartSource } from '@/utils/order'
import ShopTabbar from '@/components/ShopTabbar.vue'
import { useCart } from '@/composables/useCart'
import { useCartStore } from '@/composables/useCartStore'
import { fulfillmentNames, maxQty, reasons, type CartSelection } from '@/utils/cart'
import { isSafeExternalUrl } from '@/utils/mall'
import type { CartChange } from '@/api/cart'
import CartCheckout from './CartCheckout.vue'

const props = defineProps<{ shopCode: string }>()
const { summary, storeId, name, failed, switchStore, reload } = useCartStore(() => props.shopCode)
const { cart, busy, error, pending, retry, dismiss, change } = useCart(() => props.shopCode, () => storeId.value)
const managing = ref(false)
const removal = ref<CartChange | null>(null)
const router = useRouter()
const checkout = useCheckoutStore()
const locked = computed(() => busy.value || !!pending.value)
const count = computed(() => cart.value?.validItems.length ?? 0)

watch(cart, () => {
  removal.value = null
  if (!count.value) managing.value = false
}, { flush: 'sync' })

function confirm(selection: CartSelection) {
  if (!cart.value || !summary.value || selection.shopCode !== props.shopCode || selection.storeId !== storeId.value) return
  const source = cartSource(selection, cart.value.validItems)
  if (!source) return showToast('结算商品已变更，请刷新购物车')
  void router.push(checkout.start({ shop: summary.value, storeId: selection.storeId, source }))
}
</script>

<template>
  <main class="cart">
    <van-nav-bar :title="cart ? `购物车 (${count})` : '购物车'">
      <template v-if="count" #right>
        <button :disabled="locked" @click="managing = !managing">{{ managing ? '完成' : '管理' }}</button>
      </template>
    </van-nav-bar>
    <van-empty v-if="failed" description="门店加载失败">
      <van-button round type="primary" @click="reload">重新加载</van-button>
    </van-empty>
    <section v-if="summary" class="card">
      <header class="row store">
        <van-icon name="shop-o" color="var(--brand)" size="19" />
        <strong>{{ summary.name }} · {{ name }}</strong>
        <button v-if="!summary.hideStoreSelector" @click="switchStore">切换门店 <van-icon name="arrow" /></button>
      </header>
      <div v-if="error" role="alert" class="notice row">
        <span>{{ error }}</span>
        <button v-if="pending" :disabled="busy" @click="retry">重试本次操作</button>
        <button :disabled="busy" @click="dismiss">刷新购物车</button>
      </div>
      <van-skeleton v-if="storeId && busy && !cart" title :row="6" />
      <van-empty v-if="cart && !count && !cart.invalidItems.length" description="购物车还是空的">
        <van-button type="primary" round :to="{ name: 'shop-home', params: { shopCode } }">去逛逛</van-button>
      </van-empty>
      <article v-for="item in cart?.validItems" :key="item.id" class="row item">
        <van-checkbox
          :model-value="item.selected" :aria-label="`选择${item.title}`" :disabled="locked"
          @update:model-value="selected => change({ kind: 'update', id: item.id, patch: { selected } })"
        />
        <router-link class="photo" :to="{ name: 'product-detail', params: { shopCode, id: item.hqProductId }, query: { store: storeId } }">
          <img v-if="item.mainImageUrl && isSafeExternalUrl(item.mainImageUrl)" :src="item.mainImageUrl" :alt="item.title ?? '商品'" />
          <van-icon v-else name="photo-o" size="30" />
        </router-link>
        <div class="info">
          <strong>{{ item.title }}</strong>
          <div class="labels">
            <span v-if="item.specText">{{ item.specText }}</span>
            <span v-if="item.fulfillmentType" :class="item.fulfillmentType">{{ fulfillmentNames[item.fulfillmentType] }}</span>
          </div>
          <div v-if="item.options.length" class="options">
            {{ item.options.map(option => `${option.name}「${option.value}」`).join(' · ') }}
          </div>
          <small :class="{ low: item.qty > item.availableStock }">
            {{ item.qty > item.availableStock ? '库存不足，仅剩' : '可售' }} {{ item.availableStock }} 件
          </small>
          <div class="row controls">
            <b v-if="item.price != null">¥{{ (item.price / 100).toFixed(2) }}</b>
            <button v-if="managing" class="remove" :disabled="locked" @click="removal = { kind: 'delete', id: item.id }">删除</button>
            <div v-else class="row quantity">
              <button
                aria-label="减少数量" :disabled="locked || item.qty <= 1"
                @click="change({ kind: 'update', id: item.id, patch: { qty: Math.min(item.qty - 1, item.availableStock) } })"
              >−</button>
              <span>{{ item.qty }}</span>
              <button
                aria-label="增加数量" :disabled="locked || item.qty >= maxQty(item.availableStock)"
                @click="change({ kind: 'update', id: item.id, patch: { qty: item.qty + 1 } })"
              >+</button>
            </div>
          </div>
        </div>
      </article>
    </section>

    <section v-if="cart?.invalidItems.length" class="card invalid">
      <header class="row">
        失效商品 ({{ cart.invalidItems.length }})
        <button :disabled="locked" @click="removal = { kind: 'clearInvalid' }">清空失效</button>
      </header>
      <div v-for="item in cart.invalidItems" :key="item.id" class="row expired">
        <span class="tag">失效</span>
        <span>{{ item.title || '商品信息不可用' }} {{ item.specText }} ×{{ item.qty }} · {{ item.invalidReason && reasons[item.invalidReason] }}</span>
        <button :disabled="locked" @click="removal = { kind: 'delete', id: item.id }">删除</button>
      </div>
    </section>

    <CartCheckout
      v-if="cart" :cart="cart" :shop-code="shopCode" :locked="locked || !!error"
      @select-all="selected => change({ kind: 'selectAll', selected })"
      @checkout="confirm"
    />
    <van-dialog
      :show="!!removal" show-cancel-button
      :message="removal?.kind === 'clearInvalid' ? '清空当前门店的失效商品？其他门店的购物车也会同步删除。' : '从所有门店共用的购物车中删除此商品？'"
      @confirm="removal && change(removal)" @update:show="removal = null"
    />
    <ShopTabbar :shop-code="shopCode" active="cart" />
  </main>
</template>

<style scoped>
.cart { padding-bottom: calc(122px + env(safe-area-inset-bottom)); font-size: 14px; }
button { border: 0; background: transparent; color: var(--text2); padding: 0; white-space: nowrap; min-height: 32px; }
button:disabled { opacity: .45; }
.card { margin: 10px 12px; border-radius: 13px; background: var(--card); }
.row { display: flex; align-items: center; gap: 9px; }
.store { padding: 7px 13px; overflow-wrap: anywhere; }
.store button { margin-left: auto; color: var(--text2); font-size: 12px; }
.notice { position: fixed; z-index: 2; inset: auto 0 calc(110px + env(safe-area-inset-bottom)); padding: 10px; background: var(--warning-soft); color: var(--warning-text); flex-wrap: wrap; }
.notice button, .remove, .invalid button, .low { color: var(--brand); }
.item { padding: 13px; border-top: 1px solid var(--line); }
.photo { width: 21vw; max-width: 84px; aspect-ratio: 1; background: var(--fill); border-radius: 9px; display: grid; place-items: center; color: var(--strike); overflow: hidden; }
.photo img { width: 100%; height: 100%; object-fit: cover; }
.info { flex: 1; min-width: 0; overflow-wrap: anywhere; line-height: 1.45; }
.labels { display: flex; flex-wrap: wrap; gap: 5px; margin: 4px 0; font-size: 11px; }
.labels span { background: var(--fill); color: var(--text2); border-radius: 4px; padding: 1px 5px; }
.labels .BOTH, .labels .EXPRESS_ONLY { color: var(--link); background: var(--link-soft); }
.labels .PICKUP_ONLY { color: var(--success); background: var(--success-soft); }
.options, small { font-size: 11px; color: var(--sub); }
.controls, .invalid header { justify-content: space-between; flex-wrap: wrap; }
.controls b { color: var(--brand); font-size: 17px; }
.quantity { gap: 2px; font-weight: 600; }
.quantity button, .quantity span { background: var(--bg); border-radius: 4px; min-width: 27px; text-align: center; line-height: 28px; min-height: 28px; }
.quantity button { font-size: 17px; font-weight: bold; }
.invalid { color: var(--sub); padding: 6px 13px 10px; }
.expired { font-size: 12px; line-height: 1.5; overflow-wrap: anywhere; color: var(--text2); }
.expired button { margin-left: auto; font-size: 12px; color: var(--sub); }
.tag { white-space: nowrap; background: var(--sub); color: var(--card); padding: 0 5px; border-radius: 4px; }
</style>
