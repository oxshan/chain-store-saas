<script setup lang="ts">
import { useRouter } from 'vue-router'
import ShopTabbar from '@/components/ShopTabbar.vue'

const props = defineProps<{ shopCode: string }>()
const router = useRouter()

function goSelectStore() {
  void router.push({ name: 'store-select', params: { shopCode: props.shopCode } })
}
</script>

<template>
  <div class="page">
    <van-nav-bar :title="`店铺 ${shopCode}`" right-text="选择门店" @click-right="goSelectStore" />
    <van-empty description="占位首页：店铺首页在后续功能分支实现">
      <van-button round type="primary" size="small" @click="goSelectStore">选择自提门店</van-button>
    </van-empty>
    <ShopTabbar :shop-code="shopCode" active="home" />
  </div>
</template>

<style scoped>
.page {
  min-height: 100vh;
  background: var(--bg);
}
</style>
