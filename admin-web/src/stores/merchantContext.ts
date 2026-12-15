import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { merchantAuthApi, type MeContext, type MerchantSession } from '@/api/merchantAuth'
import { clearToken, setToken } from '@/api/session'

const STORE_KEY = (merchantId: string) => `chainstore.merchant.store.${merchantId}`

/** 当前选中的门店：老板 / 管理员可以选「全部门店」（null），店长 / 店员只能在可访问的门店里选。 */
export function resolveStoreId(context: MeContext, saved: string | null): string | null {
  const ids = context.stores.map((s) => s.id)
  if (saved && ids.includes(saved)) {
    return saved
  }
  if (context.allLocations) {
    return null
  }
  return ids[0] ?? null
}

/**
 * 商户后台的当前上下文（GET /me/context）：商户、角色、可访问门店、权限点，以及顶部选中的门店。
 * 菜单、路由守卫、按钮的只读状态都从这里取。
 */
export const useMerchantContext = defineStore('merchantContext', () => {
  const context = ref<MeContext | null>(null)
  const currentStoreId = ref<string | null>(null)

  const permissions = computed(() => new Set(context.value?.permissions ?? []))
  const currentStore = computed(() => context.value?.stores.find((s) => s.id === currentStoreId.value) ?? null)

  function can(permission: string): boolean {
    return permissions.value.has(permission)
  }

  async function load(): Promise<MeContext> {
    const loaded = await merchantAuthApi.context()
    context.value = loaded
    currentStoreId.value = resolveStoreId(loaded, localStorage.getItem(STORE_KEY(loaded.merchant.id)))
    return loaded
  }

  function selectStore(storeId: string | null) {
    if (!context.value) {
      return
    }
    currentStoreId.value = resolveStoreId(context.value, storeId)
    if (currentStoreId.value) {
      localStorage.setItem(STORE_KEY(context.value.merchant.id), currentStoreId.value)
    } else {
      localStorage.removeItem(STORE_KEY(context.value.merchant.id))
    }
  }

  /** 登录 / 切换商户 / 改密码后换上新 token；上下文下次进入页面时重新加载。 */
  function startSession(session: MerchantSession) {
    setToken('merchant', session.token)
    context.value = null
  }

  function reset() {
    clearToken('merchant')
    context.value = null
    currentStoreId.value = null
  }

  return { context, currentStoreId, currentStore, can, load, selectStore, startSession, reset }
})
