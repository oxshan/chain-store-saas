import { defineStore } from 'pinia'
import { ref } from 'vue'
import type { PickupVerifyRsp } from '@/types/staff'

export interface StaffPickupFailure {
  code: string
  errorCode: number | null
  title: string
  message: string
}

export interface StaffPickupSuccess {
  result: PickupVerifyRsp
  totalQuantity: number
  operatorName: string
}

/** 店员核销 03 确认页 → 04 结果页之间的临时状态载体。 */
export const useStaffPickupStore = defineStore('staffPickup', () => {
  const lastSuccess = ref<StaffPickupSuccess | null>(null)
  const lastFailure = ref<StaffPickupFailure | null>(null)

  function setSuccess(payload: StaffPickupSuccess) {
    lastSuccess.value = payload
    lastFailure.value = null
  }

  function setFailure(payload: StaffPickupFailure) {
    lastFailure.value = payload
    lastSuccess.value = null
  }

  function clear() {
    lastSuccess.value = null
    lastFailure.value = null
  }

  return {
    lastSuccess,
    lastFailure,
    setSuccess,
    setFailure,
    clear,
  }
})
