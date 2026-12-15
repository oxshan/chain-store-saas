// 商户后台登录、当前上下文、员工管理（F2）的接口类型。按后端 OpenAPI 手写，生成脚本加入后替换。

export type StaffRole = 'OWNER' | 'ADMIN' | 'STORE_MANAGER' | 'CLERK'
export type EnableStatus = 'ACTIVE' | 'DISABLED'

export interface MerchantOption {
  merchantId: string
  shopCode: string
  name: string
  role: StaffRole
  selectable: boolean
  reason: string | null
  planExpired: boolean
}

export interface MerchantSession {
  token: string
  expiresAt: string
  merchantId: string
  role: StaffRole
  passwordSet: boolean
}

export interface LoginResult {
  ticket: string | null
  passwordSet: boolean
  merchants: MerchantOption[]
  session: MerchantSession | null
}

export interface StoreView {
  id: string
  name: string
  code: string
  type: 'STORE' | 'WAREHOUSE'
  status: EnableStatus
}

export interface MeContext {
  merchant: {
    id: string
    shopCode: string
    name: string
    businessMode: 'SINGLE' | 'CHAIN'
    inventoryMode: 'SHARED' | 'PER_STORE' | null
    status: 'ACTIVE' | 'SUSPENDED'
    planExpireAt: string | null
    planExpired: boolean
  }
  staff: { id: string; name: string; phone: string; role: StaffRole }
  passwordSet: boolean
  allLocations: boolean
  stores: StoreView[]
  permissions: string[]
}

export interface StaffItem {
  id: string
  name: string
  phone: string
  role: StaffRole
  allLocations: boolean
  stores: StoreView[]
  status: EnableStatus
  passwordSet: boolean
  editable: boolean
  createdAt: string
}

export interface StaffQuery {
  pageNo: number
  pageSize: number
  keyword?: string
  role?: StaffRole
  status?: EnableStatus
  storeId?: string
}

export interface StaffForm {
  phone: string
  name: string | null
  role: StaffRole
  storeIds: string[]
}
