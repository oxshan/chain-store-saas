<script setup lang="ts">
import { ElMessage } from 'element-plus'
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { merchantApi } from '@/api/merchant'
import { merchantAuthApi } from '@/api/merchantAuth'
import type { MerchantOption } from '@/types/merchantAuth'
import { ROLE_LABELS } from '@/utils/staff'
import { useMerchantContextStore } from '@/stores/useMerchantContextStore'
import { planExpiredNotice } from '@/utils/format'
import { MERCHANT_NAV, type NavItem, visibleNav } from './merchantNav'

// 商户后台的框架：左侧一级导航 + 二级菜单 + 顶栏。菜单按 /me/context 的权限点过滤（路由守卫已加载上下文）。
const route = useRoute()
const router = useRouter()
const store = useMerchantContextStore()

function isItemActive(item: NavItem) {
  return item.name === route.name || (!!item.match && typeof route.name === 'string' && item.match.includes(route.name))
}

const groups = computed(() => visibleNav(MERCHANT_NAV, store.can, store.isChainCopyMode))
const activeGroup = computed(() => groups.value.find((g) => g.items.some((i) => isItemActive(i))) ?? groups.value[0])
const context = computed(() => store.context)
const roleLabel = computed(() => (context.value ? ROLE_LABELS[context.value.staff.role] : ''))
/** 店长 / 店员只能在本店之间切换；只有一家可访问的门店时固定显示 */
const storeLocked = computed(() => !!context.value && !context.value.allLocations && context.value.stores.length <= 1)

// 套餐到期后仍可登录，顶部提示联系平台续期（issue #1）
const planNotice = ref('')
// 同一手机号属于多个商户时，顶部可以切换
const merchants = ref<MerchantOption[]>([])
onMounted(async () => {
  const [shop, list] = await Promise.all([merchantApi.shopStatus().catch(() => null), merchantAuthApi.merchants().catch(() => [])])
  planNotice.value = shop ? planExpiredNotice(shop) : ''
  merchants.value = list
})
const otherMerchants = computed(() => merchants.value.filter((m) => m.merchantId !== context.value?.merchant.id))

function go(name: string) {
  if (route.name !== name) {
    void router.push({ name })
  }
}

// 「全部门店」用一个固定值表示（el-select 把空字符串当作未选择）
const ALL_STORES = 'ALL'
const storeValue = computed({
  get: () => store.currentStoreId ?? (context.value?.allLocations ? ALL_STORES : ''),
  set: (value: string) => store.selectStore(value === ALL_STORES ? null : value || null),
})

async function switchMerchant(option: MerchantOption) {
  if (!option.selectable) {
    ElMessage.warning(option.reason ?? '无法进入该商户')
    return
  }
  const session = await merchantAuthApi.switchMerchant(option.merchantId)
  store.startSession(session)
  // 整页刷新：清掉上一个商户页面里的数据
  window.location.assign('/merchant')
}

async function logout() {
  await merchantAuthApi.logout().catch(() => null)
  store.reset()
  void router.replace({ name: 'merchant-login' })
}

function onUserCommand(command: string) {
  if (command === 'password') {
    go('merchant-password')
  } else if (command === 'logout') {
    void logout()
  }
}
</script>

<template>
  <div class="shell">
    <nav class="rail" aria-label="一级导航">
      <div class="logo">{{ context?.merchant.name.slice(0, 1) ?? '店' }}</div>
      <button
        v-for="group in groups"
        :key="group.key"
        type="button"
        class="rail-item"
        :class="{ active: group.key === activeGroup?.key }"
        @click="go(group.items[0].name)"
      >
        <svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
          <path :d="group.icon" />
        </svg>
        <span>{{ group.label }}</span>
      </button>
    </nav>
    <aside v-if="activeGroup" class="submenu" aria-label="二级菜单">
      <div class="submenu-title">{{ activeGroup.label }}</div>
      <button
        v-for="item in activeGroup.items"
        :key="item.name"
        type="button"
        class="submenu-item"
        :class="{ active: isItemActive(item) }"
        @click="go(item.name)"
      >
        {{ item.label }}
      </button>
    </aside>
    <div class="main">
      <header class="topbar">
        <el-dropdown v-if="otherMerchants.length" trigger="click" @command="switchMerchant">
          <span class="brand switchable">
            {{ context?.merchant.name }}
            <svg viewBox="0 0 24 24" width="14" height="14" fill="none" stroke="currentColor" stroke-width="2" aria-hidden="true"><path d="m6 9 6 6 6-6" /></svg>
          </span>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item v-for="m in otherMerchants" :key="m.merchantId" :command="m" :disabled="!m.selectable">
                切换到 {{ m.name }}（{{ ROLE_LABELS[m.role] }}）<span v-if="m.reason" class="reason">{{ m.reason }}</span>
              </el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
        <span v-else class="brand">{{ context?.merchant.name ?? '商户后台' }}</span>

        <div v-if="context" class="store-switch">
          <span class="store-label">门店</span>
          <el-select v-model="storeValue" class="store-select" size="default" :disabled="storeLocked" placeholder="暂无可访问的门店">
            <el-option v-if="context.allLocations" :value="ALL_STORES" :label="`全部门店（${context.stores.length} 家）`" />
            <el-option v-for="s in context.stores" :key="s.id" :value="s.id" :label="s.status === 'ACTIVE' ? s.name : `${s.name}（已停用）`" />
          </el-select>
          <el-tag v-if="!context.allLocations" size="small" type="info" effect="plain">
            {{ storeLocked ? '仅本店 · 不可切换' : '仅限所属门店' }}
          </el-tag>
        </div>

        <span class="spacer" />
        <el-dropdown v-if="context" trigger="click" @command="onUserCommand">
          <span class="user">
            <span class="avatar">{{ context.staff.name.slice(0, 1) }}</span>
            {{ context.staff.name }}（{{ roleLabel }}）
          </span>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item disabled>{{ context.staff.phone }}</el-dropdown-item>
              <el-dropdown-item command="password">修改密码</el-dropdown-item>
              <el-dropdown-item command="logout" divided>退出登录</el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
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
  background: var(--cs-nav-bg);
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
  color: var(--el-color-white);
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
  color: var(--cs-nav-text);
  font-size: 12px;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4px;
  cursor: pointer;
}
.rail-item:hover {
  color: var(--el-color-white);
}
.rail-item.active {
  background: var(--el-color-primary);
  color: var(--el-color-white);
}
.submenu {
  width: 128px;
  flex: none;
  background: var(--el-color-white);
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
  color: var(--el-text-color-primary);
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
  background: var(--el-color-white);
  border-bottom: 1px solid var(--el-border-color-lighter);
  display: flex;
  align-items: center;
  padding: 0 24px;
}
.brand {
  font-size: 15px;
  font-weight: 600;
  display: inline-flex;
  align-items: center;
  gap: 4px;
}
.switchable {
  cursor: pointer;
}
.reason {
  margin-left: 6px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.store-switch {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-left: 24px;
}
.store-label {
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
.store-select {
  width: 220px;
}
.spacer {
  flex: 1;
}
.user {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
  color: var(--el-text-color-primary);
  cursor: pointer;
}
.avatar {
  width: 28px;
  height: 28px;
  border-radius: 50%;
  background: var(--el-color-primary);
  color: var(--el-color-white);
  font-size: 12px;
  display: grid;
  place-items: center;
}
.content {
  flex: 1;
  padding: 20px 24px;
}
</style>
