// 商户后台导航：一级分组 + 二级菜单。每个菜单项声明需要的权限点（后端 /me/context 返回），没有权限的不显示；
// 分组里一个可见项都没有时整组隐藏。后续功能分支在这里加自己的菜单项和路由。

export interface NavItem {
  label: string
  /** 路由名 */
  name: string
  /** 需要的权限点；不填表示所有员工可见 */
  permission?: string
  /** 也算作选中这个菜单的其他路由（例如列表下的编辑页） */
  match?: string[]
  /** 仅「连锁 + 独立库存」模式可见（PRD 4.1：单店和共享库存隐藏下发、同步任务、门店商品、同步策略） */
  chainCopyOnly?: boolean
}

export interface NavGroup {
  key: string
  label: string
  /** 24×24 的 SVG path */
  icon: string
  items: NavItem[]
}

export const MERCHANT_NAV: NavGroup[] = [
  {
    key: 'home',
    label: '概况',
    icon: 'M3 3h7v7H3zM14 3h7v7h-7zM3 14h7v7H3zM14 14h7v7h-7z',
    items: [{ label: '经营概况', name: 'merchant-home', permission: 'dashboard:view' }],
  },
  {
    key: 'product',
    label: '商品',
    icon: 'M20.6 13.4 13.4 20.6a2 2 0 0 1-2.8 0L3 13V3h10l7.6 7.6a2 2 0 0 1 0 2.8zM7.5 7.5h.01',
    items: [
      { label: '商品列表', name: 'merchant-products', permission: 'product:edit', match: ['merchant-product-create', 'merchant-product-edit'] },
      { label: '商品分类', name: 'merchant-categories', permission: 'product:edit' },
      {
        label: '门店商品',
        name: 'merchant-branch-products',
        permission: 'product:store-edit',
        chainCopyOnly: true,
        match: ['merchant-branch-product-edit'],
      },
      { label: '同步任务', name: 'merchant-sync-tasks', permission: 'product:edit', chainCopyOnly: true },
    ],
  },
  {
    key: 'store',
    label: '门店',
    icon: 'M3 9l9-7 9 7v11a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2zM9 22V12h6v10',
    items: [
      { label: '门店列表', name: 'merchant-stores', permission: 'store:view' },
      { label: '仓库管理', name: 'merchant-warehouses', permission: 'store:view' },
    ],
  },
  {
    key: 'inventory',
    label: '库存',
    icon: 'M21 16V8a2 2 0 0 0-1-1.73l-7-4a2 2 0 0 0-2 0l-7 4A2 2 0 0 0 3 8v8a2 2 0 0 0 1 1.73l7 4a2 2 0 0 0 2 0l7-4A2 2 0 0 0 21 16zM3.27 6.96L12 12.01l8.73-5.05M12 22.08V12',
    items: [{ label: '库存管理', name: 'merchant-inventory', permission: 'inventory:view' }],
  },
  {
    key: 'order',
    label: '订单',
    icon: 'M9 5H7a2 2 0 0 0-2 2v12a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2V7a2 2 0 0 0-2-2h-2M9 5a2 2 0 0 0 2 2h2a2 2 0 0 0 2-2M9 5a2 2 0 0 1 2-2h2a2 2 0 0 1 2 2M9 12h6M9 16h4',
    items: [
      { label: '订单列表', name: 'merchant-orders', permission: 'order:view', match: ['merchant-order-detail'] },
      { label: '售后列表', name: 'merchant-after-sales', permission: 'after-sale:view' },
      { label: '自提核销', name: 'merchant-pickup', permission: 'pickup:verify' },
    ],
  },
  {
    key: 'staff',
    label: '员工',
    icon: 'M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2M9 11a4 4 0 1 0 0-8 4 4 0 0 0 0 8zM22 21v-2a4 4 0 0 0-3-3.87M16 3.13a4 4 0 0 1 0 7.75',
    items: [{ label: '员工管理', name: 'merchant-staff', permission: 'staff:view' }],
  },
  {
    key: 'member',
    label: '会员',
    icon: 'M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2M9 11a4 4 0 1 0 0-8 4 4 0 0 0 0 8zM22 21v-2a4 4 0 0 0-3-3.9M16 3.1a4 4 0 0 1 0 7.8',
    items: [{ label: '会员列表', name: 'merchant-members', permission: 'member:view' }],
  },
  {
    key: 'marketing',
    label: '营销',
    icon: 'M20.59 13.41l-7.17 7.17a2 2 0 0 1-2.83 0L2 12V2h10l8.59 8.59a2 2 0 0 1 0 2.82zM7 7h.01',
    items: [
      { label: '优惠券', name: 'merchant-coupons', permission: 'marketing:view' },
      { label: '满减活动', name: 'merchant-full-reductions', permission: 'marketing:view' },
    ],
  },
  {
    key: 'settings',
    label: '设置',
    icon: 'M12 15a3 3 0 1 0 0-6 3 3 0 0 0 0 6zM19.4 15a1.7 1.7 0 0 0 .3 1.8l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.7 1.7 0 0 0-1.8-.3 1.7 1.7 0 0 0-1 1.5V21a2 2 0 1 1-4 0v-.1a1.7 1.7 0 0 0-1.1-1.5 1.7 1.7 0 0 0-1.8.3l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1a1.7 1.7 0 0 0 .3-1.8 1.7 1.7 0 0 0-1.5-1H3a2 2 0 1 1 0-4h.1a1.7 1.7 0 0 0 1.5-1.1 1.7 1.7 0 0 0-.3-1.8l-.1-.1a2 2 0 1 1 2.8-2.8l.1.1a1.7 1.7 0 0 0 1.8.3H9a1.7 1.7 0 0 0 1-1.5V3a2 2 0 1 1 4 0v.1a1.7 1.7 0 0 0 1 1.5 1.7 1.7 0 0 0 1.8-.3l.1-.1a2 2 0 1 1 2.8 2.8l-.1.1a1.7 1.7 0 0 0-.3 1.8V9a1.7 1.7 0 0 0 1.5 1H21a2 2 0 1 1 0 4h-.1a1.7 1.7 0 0 0-1.5 1z',
    items: [
      { label: '开店引导', name: 'merchant-shop-setup', permission: 'shop-settings:edit' },
      { label: '店铺装修', name: 'merchant-decoration', permission: 'decoration:edit' },
      { label: '同步策略', name: 'merchant-sync-policy', permission: 'product:edit', chainCopyOnly: true },
      { label: '运费模板', name: 'merchant-freight-templates', permission: 'shop-settings:edit' },
      { label: '修改密码', name: 'merchant-password' },
    ],
  },
]

/** 按权限和经营/库存模式过滤导航：去掉无权限、当前模式不显示的菜单项和空分组。 */
export function visibleNav(groups: NavGroup[], can: (permission: string) => boolean, isChainCopyMode = false): NavGroup[] {
  return groups
    .map((group) => ({
      ...group,
      items: group.items.filter((item) => (!item.permission || can(item.permission)) && (!item.chainCopyOnly || isChainCopyMode)),
    }))
    .filter((group) => group.items.length > 0)
}

/** 查找路由对应的导航项（与导航一致）。 */
export function navItemOfRoute(groups: NavGroup[], name: string): NavItem | undefined {
  for (const group of groups) {
    const item = group.items.find((i) => i.name === name || i.match?.includes(name))
    if (item) {
      return item
    }
  }
  return undefined
}

/** 路由需要的权限点（与导航一致）。 */
export function permissionOfRoute(groups: NavGroup[], name: string): string | undefined {
  return navItemOfRoute(groups, name)?.permission
}
