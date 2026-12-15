import type { StaffRole } from '@/types/merchantAuth'

export const ROLE_LABELS: Record<StaffRole, string> = {
  OWNER: '老板',
  ADMIN: '管理员',
  STORE_MANAGER: '店长',
  CLERK: '店员',
}
