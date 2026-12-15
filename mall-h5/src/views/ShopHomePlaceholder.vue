<script setup lang="ts">
defineProps<{ shopCode: string }>()
</script>

<template>
  <div class="page">
    <van-nav-bar :title="`店铺 ${shopCode}`" />
    <van-empty description="占位首页：店铺首页在后续功能分支实现">
      <p class="hint">请求层已就绪：<code>src/api</code>（401 跳登录、code≠0 提示 msg）</p>
    </van-empty>
  </div>
</template>

<style scoped>
.page {
  min-height: 100vh;
  background: var(--van-background);
}
.hint {
  color: var(--van-text-color-2);
  font-size: 13px;
  text-align: center;
}
</style>
