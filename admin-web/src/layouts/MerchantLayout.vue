<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { merchantApi } from '@/api/merchant'
import { clearToken } from '@/api/session'
import { planExpiredNotice } from '@/utils/format'

// 商户后台的框架：左侧一级导航 + 二级菜单 + 顶栏。登录接入（F2）前沿用占位登录页的 token。
const route = useRoute()
const router = useRouter()

interface NavItem {
  label: string
  name: string
  /** 也算作选中这个菜单的其他路由（例如列表下的编辑页） */
  match?: string[]
}

interface NavGroup {
  key: string
  label: string
  icon: string
  items: NavItem[]
}

// 一级导航随各功能分支补充；图标用简单的内联 SVG path
const groups: NavGroup[] = [
  { key: 'home', label: '概况', icon: 'M3 3h7v7H3zM14 3h7v7h-7zM3 14h7v7H3zM14 14h7v7h-7z', items: [{ label: '经营概况', name: 'merchant-home' }] },
  {
    key: 'product',
    label: '商品',
    icon: 'M20.6 13.4 13.4 20.6a2 2 0 0 1-2.8 0L3 13V3h10l7.6 7.6a2 2 0 0 1 0 2.8zM7.5 7.5h.01',
    items: [
      { label: '商品列表', name: 'merchant-products', match: ['merchant-product-create', 'merchant-product-edit'] },
      { label: '商品分类', name: 'merchant-categories' },
    ],
  },
  {
    key: 'member',
    label: '会员',
    icon: 'M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2M9 11a4 4 0 1 0 0-8 4 4 0 0 0 0 8zM22 21v-2a4 4 0 0 0-3-3.9M16 3.1a4 4 0 0 1 0 7.8',
    items: [{ label: '会员列表', name: 'merchant-members' }],
  },
  {
    key: 'settings',
    label: '设置',
    icon: 'M12 15a3 3 0 1 0 0-6 3 3 0 0 0 0 6zM19.4 15a1.7 1.7 0 0 0 .3 1.8l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.7 1.7 0 0 0-1.8-.3 1.7 1.7 0 0 0-1 1.5V21a2 2 0 1 1-4 0v-.1a1.7 1.7 0 0 0-1.1-1.5 1.7 1.7 0 0 0-1.8.3l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1a1.7 1.7 0 0 0 .3-1.8 1.7 1.7 0 0 0-1.5-1H3a2 2 0 1 1 0-4h.1a1.7 1.7 0 0 0 1.5-1.1 1.7 1.7 0 0 0-.3-1.8l-.1-.1a2 2 0 1 1 2.8-2.8l.1.1a1.7 1.7 0 0 0 1.8.3H9a1.7 1.7 0 0 0 1-1.5V3a2 2 0 1 1 4 0v.1a1.7 1.7 0 0 0 1 1.5 1.7 1.7 0 0 0 1.8-.3l.1-.1a2 2 0 1 1 2.8 2.8l-.1.1a1.7 1.7 0 0 0-.3 1.8V9a1.7 1.7 0 0 0 1.5 1H21a2 2 0 1 1 0 4h-.1a1.7 1.7 0 0 0-1.5 1z',
    items: [{ label: '运费模板', name: 'merchant-freight-templates' }],
  },
]

function isActive(item: NavItem): boolean {
  const name = String(route.name ?? '')
  return item.name === name || (item.match?.includes(name) ?? false)
}

const activeGroup = computed(() => groups.find((g) => g.items.some(isActive)) ?? groups[0])

// 套餐到期后仍可登录，顶部提示联系平台续期（issue #1）
const planNotice = ref('')
onMounted(async () => {
  const shop = await merchantApi.shopStatus().catch(() => null)
  planNotice.value = shop ? planExpiredNotice(shop) : ''
})

function go(name: string) {
  if (route.name !== name) {
    void router.push({ name })
  }
}

function logout() {
  clearToken('merchant')
  void router.replace({ name: 'merchant-login' })
}
</script>

<template>
  <div class="shell">
    <nav class="rail" aria-label="一级导航">
      <div class="logo">店</div>
      <button
        v-for="group in groups"
        :key="group.key"
        type="button"
        class="rail-item"
        :class="{ active: group.key === activeGroup.key }"
        @click="go(group.items[0].name)"
      >
        <svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
          <path :d="group.icon" />
        </svg>
        <span>{{ group.label }}</span>
      </button>
    </nav>
    <aside class="submenu" aria-label="二级菜单">
      <div class="submenu-title">{{ activeGroup.label }}</div>
      <button
        v-for="item in activeGroup.items"
        :key="item.name"
        type="button"
        class="submenu-item"
        :class="{ active: isActive(item) }"
        @click="go(item.name)"
      >
        {{ item.label }}
      </button>
    </aside>
    <div class="main">
      <header class="topbar">
        <span class="brand">商户后台</span>
        <el-button text @click="logout">退出登录</el-button>
      </header>
      <el-alert v-if="planNotice" type="warning" :closable="false" show-icon :title="planNotice" />
      <main class="content">
        <router-view />
      </main>
    </div>
  </div>
</template>

<style scoped>
.shell {
  display: flex;
  min-height: 100vh;
}
.rail {
  width: 64px;
  flex: none;
  background: #1f2023;
  display: flex;
  flex-direction: column;
  align-items: center;
  padding: 12px 0;
  gap: 4px;
}
.logo {
  width: 32px;
  height: 32px;
  border-radius: 8px;
  background: var(--el-color-primary);
  color: #fff;
  font-weight: 600;
  display: grid;
  place-items: center;
  margin-bottom: 12px;
}
.rail-item {
  width: 52px;
  padding: 8px 0;
  border: 0;
  border-radius: 6px;
  background: transparent;
  color: #a6a8ad;
  font-size: 12px;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4px;
  cursor: pointer;
}
.rail-item:hover {
  color: #fff;
}
.rail-item.active {
  background: var(--el-color-primary);
  color: #fff;
}
.submenu {
  width: 128px;
  flex: none;
  background: #fff;
  border-right: 1px solid var(--el-border-color-lighter);
  padding: 16px 8px;
}
.submenu-title {
  font-size: 14px;
  font-weight: 600;
  padding: 0 12px 12px;
}
.submenu-item {
  display: block;
  width: 100%;
  text-align: left;
  border: 0;
  background: transparent;
  padding: 9px 12px;
  border-radius: 4px;
  font-size: 13px;
  color: #323233;
  cursor: pointer;
}
.submenu-item:hover {
  background: var(--el-fill-color-light);
}
.submenu-item.active {
  background: var(--el-color-primary-light-9);
  color: var(--el-color-primary);
  font-weight: 500;
}
.main {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
}
.topbar {
  height: 56px;
  flex: none;
  background: #fff;
  border-bottom: 1px solid var(--el-border-color-lighter);
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 24px;
}
.brand {
  font-size: 15px;
  font-weight: 600;
}
.content {
  flex: 1;
  padding: 20px 24px;
}
</style>
