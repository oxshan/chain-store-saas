<script setup lang="ts">
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { clearAdminName, clearToken, getAdminName } from '@/api/session'

const route = useRoute()
const router = useRouter()
const adminName = getAdminName()

const navs = [
  { key: 'applications', label: '入驻', to: { name: 'platform-home' } },
  { key: 'merchants', label: '商户', to: { name: 'platform-merchants' } },
  { key: 'plans', label: '套餐', to: { name: 'platform-plans' } },
]
const title = computed(() => (route.meta.title as string | undefined) ?? '')

function logout() {
  clearToken('platform')
  clearAdminName()
  void router.replace({ name: 'platform-login' })
}
</script>

<template>
  <div class="layout">
    <aside class="side">
      <div class="logo">平台</div>
      <router-link
        v-for="nav in navs"
        :key="nav.key"
        :to="nav.to"
        class="nav"
        :class="{ active: route.meta.nav === nav.key }"
      >
        {{ nav.label }}
      </router-link>
    </aside>
    <div class="main">
      <header class="header">
        <span class="tag">平台运营后台</span>
        <h1>{{ title }}</h1>
        <span class="spacer" />
        <span class="admin">平台管理员：{{ adminName || '—' }}</span>
        <el-button text @click="logout">退出登录</el-button>
      </header>
      <main class="content">
        <router-view />
      </main>
    </div>
  </div>
</template>

<style scoped>
.layout {
  display: flex;
  min-height: 100vh;
  background: var(--el-bg-color-page);
}
.side {
  flex: none;
  width: 84px;
  padding: 14px 8px;
  background: var(--cs-platform-nav-bg);
  display: flex;
  flex-direction: column;
  align-items: stretch;
  gap: 6px;
}
.logo {
  align-self: center;
  width: 40px;
  height: 40px;
  margin-bottom: 14px;
  border-radius: 10px;
  background: var(--el-color-primary);
  color: var(--el-color-white);
  font-size: 13px;
  font-weight: 700;
  display: flex;
  align-items: center;
  justify-content: center;
}
.nav {
  padding: 12px 0;
  border-radius: 6px;
  color: var(--cs-platform-nav-text);
  font-size: 13px;
  text-align: center;
  text-decoration: none;
}
.nav:hover {
  color: var(--el-color-white);
}
.nav.active {
  background: var(--el-color-primary);
  color: var(--el-color-white);
  font-weight: 600;
}
.main {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
}
.header {
  display: flex;
  align-items: center;
  gap: 12px;
  height: 56px;
  padding: 0 24px;
  background: var(--el-color-white);
  border-bottom: 1px solid var(--el-border-color-lighter);
}
.header h1 {
  margin: 0;
  font-size: 16px;
  color: var(--el-text-color-primary);
}
.tag {
  padding: 3px 10px;
  border-radius: 4px;
  background: var(--cs-platform-nav-bg);
  color: var(--el-color-white);
  font-size: 12px;
  font-weight: 600;
}
.spacer {
  flex: 1;
}
.admin {
  color: var(--el-text-color-regular);
  font-size: 13px;
}
.content {
  flex: 1;
  padding: 20px 24px;
}
</style>
