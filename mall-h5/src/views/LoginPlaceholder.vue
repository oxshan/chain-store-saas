<script setup lang="ts">
// 占位登录页：手机号验证码登录在 F4 实现。
defineProps<{ shopCode: string }>()
</script>

<template>
  <div class="page">
    <van-nav-bar title="登录" left-arrow @click-left="$router.replace({ name: 'shop-home', params: { shopCode } })" />
    <van-empty description="登录页占位：手机号验证码登录随后续功能加入" />
  </div>
</template>

<style scoped>
.page {
  min-height: 100vh;
}
</style>
