import { ref } from 'vue'

// 顾客当前选择的门店。选择门店页面（原型 02）随门店功能（F3）加入；在那之前从链接参数 ?store= 记住门店，
// 没有选择时用 '0'：共享库存模式不影响结果，独立库存模式会提示先选择门店。

const KEY_PREFIX = 'mall.store.'

export function storedStoreId(shopCode: string, storage: Pick<Storage, 'getItem'> = localStorage): string | null {
  const value = storage.getItem(KEY_PREFIX + shopCode)
  return value && /^\d+$/.test(value) ? value : null
}

export function useCurrentStore(shopCode: string, fromQuery?: unknown) {
  if (typeof fromQuery === 'string' && /^\d+$/.test(fromQuery)) {
    localStorage.setItem(KEY_PREFIX + shopCode, fromQuery)
  }
  const storeId = ref(storedStoreId(shopCode))
  return {
    storeId,
    /** 传给接口的门店 ID */
    locationId: () => storeId.value ?? '0',
  }
}
