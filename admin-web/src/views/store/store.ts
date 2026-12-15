import type { BusinessHours, LocationItem, PickupSlotRuleInput } from '@/types/store'

export const WEEKDAY_OPTIONS = [
  { value: 1, label: '周一' },
  { value: 2, label: '周二' },
  { value: 3, label: '周三' },
  { value: 4, label: '周四' },
  { value: 5, label: '周五' },
  { value: 6, label: '周六' },
  { value: 7, label: '周日' },
] as const

export function shortTime(time: string | null | undefined): string {
  if (!time) return ''
  return time.length >= 5 ? time.slice(0, 5) : time
}

export function formatBusinessHoursSummary(hours: BusinessHours[]): string {
  if (!hours || hours.length === 0) return '未设置'
  const first = hours[0]
  const allSame = hours.every((h) => shortTime(h.open) === shortTime(first.open) && shortTime(h.close) === shortTime(first.close))
  const range = `${shortTime(first.open)} - ${shortTime(first.close)}`
  if (allSame && hours.length === 7) {
    return `每天 ${range}`
  }
  return range
}

export function formatFullAddress(loc: Pick<LocationItem, 'provinceName' | 'cityName' | 'districtName' | 'address'>): string {
  const parts = [loc.provinceName, loc.cityName, loc.districtName, loc.address].filter((p): p is string => Boolean(p && p.trim()))
  return parts.length > 0 ? parts.join(' ') : '未填写地址'
}

export function buildUniformBusinessHours(open: string, close: string): BusinessHours[] {
  return [1, 2, 3, 4, 5, 6, 7].map((weekday) => ({ weekday, open, close }))
}

export function validatePickupRules(rules: PickupSlotRuleInput[]): string | null {
  for (let i = 0; i < rules.length; i++) {
    const r = rules[i]
    if (!r.weekdays || r.weekdays.length === 0) {
      return `第 ${i + 1} 条规则请选择适用星期`
    }
    if (!r.startTime || !r.endTime || r.endTime <= r.startTime) {
      return `第 ${i + 1} 条规则的结束时间必须晚于开始时间`
    }
    if (r.slotMinutes < 15 || r.slotMinutes > 480) {
      return `第 ${i + 1} 条规则的时段时长需在 15–480 分钟之间`
    }
    if (r.capacityPerSlot < 1) {
      return `第 ${i + 1} 条规则的每时段接单上限至少为 1`
    }
  }
  return null
}
