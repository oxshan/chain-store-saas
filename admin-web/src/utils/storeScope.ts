import type { MeContext } from '@/types/merchantAuth'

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
