import type { BusinessHours, PickupSlotItem } from '@/types/store'

export function shanghaiTime(value: string) {
  const zoned = /(?:Z|[+-]\d\d:\d\d)$/.test(value) ? value : `${value}+08:00`
  return Date.parse(zoned)
}

export function shanghaiText(timestamp: number) {
  if (!Number.isFinite(timestamp)) return ''
  return new Date(timestamp + 8 * 3600000).toISOString().slice(0, 16).replace('T', ' ')
}

export function slotText(slot: PickupSlotItem) {
  return `${slot.start.slice(0, 5)} – ${slot.end.slice(0, 5)}`
}

export function slotProblem(slot: PickupSlotItem, earliest: string, hours: BusinessHours[], now = Date.now()) {
  if (slot.remaining <= 0) return '已满额'
  const time = (clock: string) => shanghaiTime(`${slot.date}T${clock}`)
  const start = time(slot.start)
  const end = time(slot.end)
  if (!Number.isInteger(slot.remaining) || slot.remaining > slot.capacity ||
      !(start >= Math.max(now, shanghaiTime(earliest)) && end > start)) return '不可选'
  const weekday = new Date(slot.date).getUTCDay() || 7
  if (hours.length && !hours.some(hour =>
    hour.weekday === weekday && time(hour.open) <= start && time(hour.close) >= end,
  )) return '非营业时间'
  return ''
}
