<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { showToast } from 'vant'
import type { Cart } from '@/types/cart'
import { checkoutChoices, type CartSelection } from '@/utils/cart'

const props = defineProps<{ shopCode: string; cart: Cart; locked: boolean }>()
const emit = defineEmits<{ selectAll: [selected: boolean]; checkout: [selection: CartSelection] }>()
const groups = computed(() => checkoutChoices(props.cart))
const open = ref(false)
const active = ref(0)
const names = { EXPRESS_ONLY: '快递配送', PICKUP_ONLY: '到店自提', BOTH: '快递或自提' }

watch(() => props.cart, () => { open.value = false })

function checkout(index?: number) {
  if (props.locked || !props.cart.selectedQty) return
  if (!groups.value.length) return showToast('分组信息不完整，请刷新购物车')
  if (props.cart.fulfillmentConflict && index == null) {
    active.value = 0
    open.value = true
    return
  }
  const choice = groups.value[index ?? 0]
  if (choice.items.some(item => item.qty > item.availableStock)) {
    return showToast('所选商品库存不足，请先调整数量')
  }
  open.value = false
  emit('checkout', {
    shopCode: props.shopCode,
    storeId: props.cart.storeId,
    itemIds: choice.items.map(item => item.id),
    fulfillmentType: choice.fulfillmentType,
  })
}
</script>

<template>
  <footer>
    <van-checkbox :model-value="cart.allSelected" :disabled="locked || !cart.validItems.length" @update:model-value="emit('selectAll', $event)">
      全选
    </van-checkbox>
    <span>合计 <b>¥{{ (cart.selectedAmount / 100).toFixed(2) }}</b></span>
    <van-button type="primary" round :disabled="locked || !cart.selectedQty" @click="checkout()">去结算 ({{ cart.selectedQty }})</van-button>
  </footer>
  <van-popup v-model:show="open" round closeable position="bottom" safe-area-inset-bottom>
    <div class="sheet">
      <h2>请分开结算</h2>
      <p>已选商品包含「仅快递」与「仅自提」，请选择一组先结算，其余商品留在购物车。</p>
      <section v-for="(group, index) in groups" :key="index" :class="{ active: active === index }">
        <template v-if="group.fulfillmentType">
          <button class="heading" @click="active = index">
            <van-icon :name="active === index ? 'checked' : 'circle'" size="19" />
            {{ names[group.fulfillmentType] }}组
            <small>共 {{ group.selectedQty }} 件</small>
            <b>¥{{ (group.selectedAmount / 100).toFixed(2) }}</b>
          </button>
          <div class="lines">
            <div v-for="item in group.items" :key="item.id">
              <span>{{ item.title }} {{ item.specText }} ×{{ item.qty }}</span>
              <span v-if="item.price !== null">¥{{ (item.price * item.qty / 100).toFixed(2) }}</span>
            </div>
          </div>
          <div class="action">
            其余 {{ cart.selectedQty - group.selectedQty }} 件留在购物车
            <van-button round size="small" type="primary" :plain="index !== active" @click="checkout(index)">去结算此组</van-button>
          </div>
        </template>
      </section>
    </div>
  </van-popup>
</template>

<style scoped>
footer, .heading, .lines div, .action { display: flex; gap: 6px; align-items: center; justify-content: space-between; }
footer { position: fixed; inset: auto 0 calc(var(--van-tabbar-height) + env(safe-area-inset-bottom)); background: var(--card); padding: 8px 12px; border-top: 1px solid var(--line); flex-wrap: wrap; }
footer span { margin-left: auto; font-size: 12px; }
b { font-size: 17px; color: var(--brand); }
footer .van-button { height: 38px; font-weight: bold; }
.sheet { padding: 16px 14px; max-height: 84vh; overflow: auto; }
h2 { margin: 0; font-size: 17px; }
p, .action { color: var(--sub); font-size: 12px; line-height: 1.5; }
p { margin: 5px 28px 12px 0; }
section { padding: 11px; border: 1.5px solid var(--line); border-radius: 12px; margin-top: 10px; }
.active { border-color: var(--brand); }
.heading { width: 100%; background: transparent; border: none; padding: 0; font-weight: bold; font-size: 14px; color: var(--text); justify-content: start; flex-wrap: wrap; }
.heading b { margin-left: auto; font-size: 15px; }
.heading i { color: var(--strike); }
.active i, small { color: var(--brand); }
small { padding: 2px 6px; background: var(--brand-soft); border-radius: 9px; font-size: 11px; }
.lines { border-block: 1px dashed var(--line); margin-block: 8px; padding-block: 6px; font-size: 12px; line-height: 1.65; overflow-wrap: anywhere; }
.lines span:last-child { flex-shrink: 0; }
</style>
