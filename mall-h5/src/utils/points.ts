import type { MallPointsLedgerRsp, PointsBizType } from '@/types/member'

const TITLE: Record<PointsBizType, string> = {
  EARN: '下单获得',
  USE: '下单抵扣',
  USE_RETURN: '订单取消 / 退款退回',
  EARN_REVOKE: '退款扣回',
  ADJUST: '商家调整',
}

/** 明细标题；商家调整带上原因。 */
export function ledgerTitle(entry: Pick<MallPointsLedgerRsp, 'bizType' | 'remark'>): string {
  const title = TITLE[entry.bizType] ?? entry.bizType
  return entry.bizType === 'ADJUST' && entry.remark ? `${title}：${entry.remark}` : title
}

/** `1280` → `1,280` */
export function formatPoints(points: number): string {
  return points.toLocaleString('en-US')
}

/** 积分变动：`+232` / `-600` */
export function formatChange(points: number): string {
  return points > 0 ? `+${formatPoints(points)}` : `-${formatPoints(Math.abs(points))}`
}

/** `2026-12-15T16:18:00+08:00` → `2026-12-15 16:18` */
export function formatTime(iso: string): string {
  return iso.slice(0, 16).replace('T', ' ')
}
