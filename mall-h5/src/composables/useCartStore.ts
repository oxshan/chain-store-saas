import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { mallBrowseApi } from '@/api/mall'
import { useShopStore } from '@/stores/useShopStore'
import type { MallShopSummary } from '@/types/mall'

export function useCartStore(shop: () => string) {
  const route = useRoute()
  const router = useRouter()
  const shops = useShopStore()
  const summary = ref<MallShopSummary | null>(null)
  const failed = ref(false)
  const attempt = ref(0)
  const selected = computed(() => shops.selectedId(shop(), route.query.store))
  const storeId = computed(() => summary.value ? selected.value ?? summary.value.defaultStore?.id ?? null : null)
  const name = computed(() => {
    const saved = shops.getSelectedStore(shop())
    if (saved?.id === storeId.value) return saved.name
    if (summary.value?.defaultStore?.id === storeId.value) return summary.value.defaultStore.name
    return storeId.value ? `门店 ${storeId.value}` : '暂无可用门店'
  })

  function switchStore() {
    const redirect = router.resolve({ path: route.path, query: { ...route.query, store: undefined } }).fullPath
    return router.replace({ name: 'store-select', params: { shopCode: shop() }, query: { redirect } })
  }

  watch([shop, selected, attempt], async ([code, id], _, cleanup) => {
    const controller = new AbortController()
    cleanup(() => controller.abort())
    summary.value = null
    failed.value = false
    try {
      const data = await mallBrowseApi(code).shopSummary(controller.signal)
      if (controller.signal.aborted) return
      if (!id && data.requireStoreSelection) {
        await switchStore()
        return
      }
      summary.value = data
    } catch {
      if (!controller.signal.aborted) failed.value = true
    }
  }, { immediate: true, flush: 'sync' })

  return { summary, storeId, name, failed, switchStore, reload: () => attempt.value++ }
}
