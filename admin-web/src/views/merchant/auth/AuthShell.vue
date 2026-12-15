<script setup lang="ts">
// 登录后、进入后台前的过渡页面（选择商户、首次设置密码）共用的外壳
defineProps<{ title: string; subtitle?: string }>()
</script>

<template>
  <div class="shell">
    <div class="card">
      <span class="badge">连锁开店 SaaS · 商家工作台</span>
      <h1>{{ title }}</h1>
      <p v-if="subtitle" class="sub">{{ subtitle }}</p>
      <slot />
    </div>
  </div>
</template>

<style scoped>
.shell {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 24px;
  background: var(--cs-brand-gradient);
}
.card {
  width: 480px;
  max-width: 100%;
  padding: 32px;
  border-radius: 12px;
  background: var(--el-color-white);
  box-shadow: var(--el-box-shadow-dark);
}
.badge {
  display: inline-block;
  padding: 3px 10px;
  border-radius: 4px;
  background: var(--el-color-primary-light-9);
  color: var(--el-color-primary);
  font-size: 12px;
  font-weight: 600;
}
h1 {
  margin: 14px 0 4px;
  font-size: 22px;
  color: var(--el-text-color-primary);
}
.sub {
  margin: 0 0 20px;
  color: var(--el-text-color-regular);
  font-size: 13px;
  line-height: 1.6;
}
</style>
