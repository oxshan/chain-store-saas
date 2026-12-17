import { describe, expect, it } from 'vitest'
import { MERCHANT_NAV, permissionOfRoute, visibleNav } from './merchantNav'
import { resolveStoreId } from '@/utils/storeScope'
import type { MeContext } from '@/types/merchantAuth'

// 与后端 Permission 的角色映射一致（节选）
const MANAGER = new Set([
  'dashboard:view',
  'store:view',
  'inventory:view',
  'inventory:edit',
  'order:view',
  'order:manage',
  'after-sale:view',
  'pickup:verify',
  'staff:view',
  'staff:manage',
  'product:store-edit',
  'member:view',
  'marketing:view',
  'shop-settings:view',
])
const CLERK = new Set(['dashboard:view', 'store:view', 'inventory:view', 'order:view', 'pickup:verify'])
const OWNER = new Set([
  ...MANAGER,
  'store:edit',
  'product:edit',
  'shop-settings:edit',
  'decoration:edit',
  'member:adjust-points',
  'marketing:edit',
])

const labels = (can: Set<string>, isChainCopyMode = false) =>
  visibleNav(MERCHANT_NAV, (p) => can.has(p), isChainCopyMode).map((g) => [g.label, g.items.map((i) => i.label)])

describe('visibleNav', () => {
  it('shows everything implemented to the owner', () => {
    expect(labels(OWNER)).toEqual([
      ['概况', ['经营概况']],
      ['商品', ['商品列表', '商品分类']],
      ['门店', ['门店列表', '仓库管理']],
      ['库存', ['库存管理']],
      ['订单', ['订单列表', '售后列表', '自提核销']],
      ['员工', ['员工管理']],
      ['会员', ['会员列表']],
      ['营销', ['优惠券', '满减活动']],
      ['设置', ['开店引导', '店铺装修', '运费模板', '修改密码']],
    ])
  })

  it('shows sync and branch entries only in chain + independent inventory mode', () => {
    expect(labels(OWNER, true)).toEqual([
      ['概况', ['经营概况']],
      ['商品', ['商品列表', '商品分类', '门店商品', '同步任务']],
      ['门店', ['门店列表', '仓库管理']],
      ['库存', ['库存管理']],
      ['订单', ['订单列表', '售后列表', '自提核销']],
      ['员工', ['员工管理']],
      ['会员', ['会员列表']],
      ['营销', ['优惠券', '满减活动']],
      ['设置', ['开店引导', '店铺装修', '同步策略', '运费模板', '修改密码']],
    ])
    expect(labels(MANAGER, true)).toEqual([
      ['概况', ['经营概况']],
      ['商品', ['门店商品']],
      ['门店', ['门店列表', '仓库管理']],
      ['库存', ['库存管理']],
      ['订单', ['订单列表', '售后列表', '自提核销']],
      ['员工', ['员工管理']],
      ['会员', ['会员列表']],
      ['营销', ['优惠券', '满减活动']],
      ['设置', ['修改密码']],
    ])
  })

  it('hides shop settings from store managers but keeps staff and read-only members', () => {
    expect(labels(MANAGER)).toEqual([
      ['概况', ['经营概况']],
      ['门店', ['门店列表', '仓库管理']],
      ['库存', ['库存管理']],
      ['订单', ['订单列表', '售后列表', '自提核销']],
      ['员工', ['员工管理']],
      ['会员', ['会员列表']],
      ['营销', ['优惠券', '满减活动']],
      ['设置', ['修改密码']],
    ])
  })

  it('drops whole groups a clerk cannot see', () => {
    expect(labels(CLERK)).toEqual([
      ['概况', ['经营概况']],
      ['门店', ['门店列表', '仓库管理']],
      ['库存', ['库存管理']],
      ['订单', ['订单列表', '自提核销']],
      ['设置', ['修改密码']],
    ])
  })

  it('maps routes to permissions', () => {
    expect(permissionOfRoute(MERCHANT_NAV, 'merchant-staff')).toBe('staff:view')
    expect(permissionOfRoute(MERCHANT_NAV, 'merchant-product-edit')).toBe('product:edit')
    expect(permissionOfRoute(MERCHANT_NAV, 'merchant-orders')).toBe('order:view')
    expect(permissionOfRoute(MERCHANT_NAV, 'merchant-after-sales')).toBe('after-sale:view')
    expect(permissionOfRoute(MERCHANT_NAV, 'merchant-order-detail')).toBe('order:view')
    expect(permissionOfRoute(MERCHANT_NAV, 'merchant-pickup')).toBe('pickup:verify')
    expect(permissionOfRoute(MERCHANT_NAV, 'merchant-password')).toBeUndefined()
    expect(permissionOfRoute(MERCHANT_NAV, 'nope')).toBeUndefined()
  })
})

function context(allLocations: boolean, storeIds: string[]): MeContext {
  return {
    merchant: { id: '1', shopCode: 's', name: 'm', businessMode: 'CHAIN', inventoryMode: null, status: 'ACTIVE', planExpireAt: null, planExpired: false },
    staff: { id: '2', name: 'n', phone: '138****0000', role: allLocations ? 'OWNER' : 'STORE_MANAGER' },
    passwordSet: true,
    allLocations,
    stores: storeIds.map((id) => ({ id, name: id, code: id, type: 'STORE', status: 'ACTIVE' })),
    permissions: [],
  }
}

describe('resolveStoreId', () => {
  it('lets owners pick all stores and keeps a valid saved choice', () => {
    expect(resolveStoreId(context(true, ['a', 'b']), null)).toBeNull()
    expect(resolveStoreId(context(true, ['a', 'b']), 'b')).toBe('b')
  })

  it('forces managers onto an accessible store', () => {
    expect(resolveStoreId(context(false, ['a', 'b']), null)).toBe('a')
    expect(resolveStoreId(context(false, ['a', 'b']), 'x')).toBe('a')
    expect(resolveStoreId(context(false, ['a', 'b']), 'b')).toBe('b')
    expect(resolveStoreId(context(false, []), 'b')).toBeNull()
  })
})
