<script setup lang="ts">
import { useRouter } from 'vue-router'

const props = defineProps<{ shopCode: string; active: 'home' | 'category' | 'cart' | 'me' }>()
const router = useRouter()

function go(name: string) {
  if (name === props.active) return
  if (name === 'home') {
    void router.replace({ name: 'shop-home', params: { shopCode: props.shopCode } })
  } else if (name === 'category') {
    void router.replace({ name: 'shop-home', params: { shopCode: props.shopCode }, query: { tab: 'catalog' } })
  } else if (name === 'me') {
    void router.replace({ name: 'profile', params: { shopCode: props.shopCode } })
  } else if (name === 'cart') {
    void router.replace({ name: 'cart', params: { shopCode: props.shopCode } })
  }
}
</script>

<template>
  <van-tabbar :model-value="active" placeholder safe-area-inset-bottom @update:model-value="go">
    <van-tabbar-item name="home" icon="wap-home-o">首页</van-tabbar-item>
    <van-tabbar-item name="category" icon="apps-o">分类</van-tabbar-item>
    <van-tabbar-item name="cart" icon="shopping-cart-o">购物车</van-tabbar-item>
    <van-tabbar-item name="me" icon="user-o">我的</van-tabbar-item>
  </van-tabbar>
</template>
