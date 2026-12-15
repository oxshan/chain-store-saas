<script setup lang="ts">
import ShopTabbar from '@/components/ShopTabbar.vue'

defineProps<{ shopCode: string }>()
</script>

<template>
  <div class="page">
    <van-nav-bar :title="`店铺 ${shopCode}`" />
    <van-empty description="占位首页：店铺首页在后续功能分支实现" />
    <ShopTabbar :shop-code="shopCode" active="home" />
  </div>
</template>

<style scoped>
.page {
  min-height: 100vh;
  background: var(--bg);
}
</style>
