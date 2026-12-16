<script setup lang="ts">
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useCheckoutStore } from '@/stores/useCheckoutStore'
import OrderConfirm from './OrderConfirm.vue'

const props = defineProps<{ shopCode: string }>()
const router = useRouter()
const route = useRoute()
const checkout = useCheckoutStore()
const order = computed(() => checkout.find(props.shopCode, route.query.checkout))

function back() {
  if (window.history.state?.back) router.back()
  else void router.replace({ name: 'shop-home', params: { shopCode: props.shopCode } })
}
</script>

<template>
  <van-nav-bar title="确认订单" left-arrow @click-left="back" />
  <OrderConfirm v-if="order" :key="route.fullPath" :order="order" />
  <van-empty v-else description="结算清单已失效，请重新选择商品">
    <van-button round type="primary" :to="{ name: 'cart', params: { shopCode } }">去购物车</van-button>
  </van-empty>
</template>
