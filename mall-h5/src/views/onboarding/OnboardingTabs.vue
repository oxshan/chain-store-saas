<script setup lang="ts">
// 入驻申请 / 进度查询两页顶部的切换（原型 07a、07b）
defineProps<{ active: 'apply' | 'progress' }>()
</script>

<template>
  <div class="tabs">
    <router-link class="tab" :class="{ on: active === 'apply' }" :to="{ name: 'apply' }" replace>入驻申请</router-link>
    <router-link class="tab" :class="{ on: active === 'progress' }" :to="{ name: 'apply-progress' }" replace>进度查询</router-link>
  </div>
</template>

<style scoped>
.tabs {
  display: flex;
  margin: 12px;
  padding: 4px;
  border-radius: 10px;
  background: var(--line, #e5e6eb);
}
.tab {
  flex: 1;
  padding: 8px 0;
  border-radius: 8px;
  color: var(--text2, #4e5969);
  font-size: 14px;
  text-align: center;
  text-decoration: none;
}
.tab.on {
  background: var(--card, #fff);
  color: var(--brand, #e8432e);
  font-weight: 600;
}
</style>
