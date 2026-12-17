import { createRouter, createWebHistory, type RouteRecordRaw } from 'vue-router'
import { getToken, type Portal } from '@/api/session'
import { MERCHANT_NAV, navItemOfRoute, permissionOfRoute } from '@/layouts/merchantNav'
import { useMerchantContextStore } from '@/stores/useMerchantContextStore'

// 平台后台（F1）：登录 + 入驻审核、商户、套餐
const platformRoutes: RouteRecordRaw[] = [
  {
    path: '/platform/login',
    name: 'platform-login',
    component: () => import('@/views/platform/PlatformLogin.vue'),
    meta: { public: true },
  },
  {
    path: '/platform',
    component: () => import('@/views/platform/PlatformLayout.vue'),
    meta: { portal: 'platform' },
    redirect: { name: 'platform-home' },
    children: [
      {
        path: 'applications',
        name: 'platform-home',
        component: () => import('@/views/platform/ApplicationList.vue'),
        meta: { nav: 'applications', title: '商户入驻审核' },
      },
      {
        path: 'applications/:id',
        name: 'platform-application-detail',
        component: () => import('@/views/platform/ApplicationDetail.vue'),
        props: true,
        meta: { nav: 'applications', title: '入驻申请详情' },
      },
      {
        path: 'merchants',
        name: 'platform-merchants',
        component: () => import('@/views/platform/MerchantList.vue'),
        meta: { nav: 'merchants', title: '商户列表' },
      },
      {
        path: 'merchants/:id',
        name: 'platform-merchant-detail',
        component: () => import('@/views/platform/MerchantDetail.vue'),
        props: true,
        meta: { nav: 'merchants', title: '商户详情' },
      },
      {
        path: 'plans',
        name: 'platform-plans',
        component: () => import('@/views/platform/PlanList.vue'),
        meta: { nav: 'plans', title: '套餐管理' },
      },
    ],
  },
]

// 商户后台（F2 起）：登录、选择商户、首次设置密码在布局外；业务页面挂在 MerchantLayout 下，权限点见 layouts/merchantNav.ts
const merchantRoutes: RouteRecordRaw[] = [
  {
    path: '/merchant/login',
    name: 'merchant-login',
    component: () => import('@/views/merchant/auth/MerchantLogin.vue'),
    meta: { public: true },
  },
  {
    path: '/merchant/select-merchant',
    name: 'merchant-select',
    component: () => import('@/views/merchant/auth/SelectMerchant.vue'),
    meta: { public: true },
  },
  {
    path: '/merchant/set-password',
    name: 'merchant-set-password',
    component: () => import('@/views/merchant/auth/SetPassword.vue'),
    meta: { portal: 'merchant' },
  },
  {
    path: '/merchant',
    component: () => import('@/layouts/MerchantLayout.vue'),
    meta: { portal: 'merchant' },
    children: [
      { path: '', name: 'merchant-home', component: () => import('@/views/merchant/MerchantHome.vue') },
      {
        path: 'stores',
        name: 'merchant-stores',
        component: () => import('@/views/store/StoreList.vue'),
        props: { mode: 'STORE' },
      },
      {
        path: 'warehouses',
        name: 'merchant-warehouses',
        component: () => import('@/views/store/StoreList.vue'),
        props: { mode: 'WAREHOUSE' },
      },
      { path: 'inventory', name: 'merchant-inventory', component: () => import('@/views/inventory/InventoryList.vue') },
      {
        path: 'after-sales',
        name: 'merchant-after-sales',
        component: () => import('@/views/order/AfterSaleList.vue'),
      },
      {
        path: 'orders',
        name: 'merchant-orders',
        component: () => import('@/views/order/OrderList.vue'),
      },
      {
        path: 'orders/:id',
        name: 'merchant-order-detail',
        component: () => import('@/views/order/OrderDetail.vue'),
        props: true,
      },
      {
        path: 'pickup',
        name: 'merchant-pickup',
        component: () => import('@/views/order/PickupVerify.vue'),
      },
      {
        path: 'shop-setup',
        name: 'merchant-shop-setup',
        component: () => import('@/views/merchant/shopSetup/ShopSetupWizard.vue'),
      },
      { path: 'staff', name: 'merchant-staff', component: () => import('@/views/merchant/staff/StaffList.vue') },
      {
        path: 'products',
        name: 'merchant-products',
        component: () => import('@/views/product/ProductList.vue'),
      },
      {
        path: 'products/new',
        name: 'merchant-product-create',
        component: () => import('@/views/product/ProductEdit.vue'),
      },
      {
        path: 'products/:id/edit',
        name: 'merchant-product-edit',
        component: () => import('@/views/product/ProductEdit.vue'),
        props: true,
      },
      {
        path: 'categories',
        name: 'merchant-categories',
        component: () => import('@/views/product/CategoryList.vue'),
      },
      {
        path: 'branch-products',
        name: 'merchant-branch-products',
        component: () => import('@/views/product/BranchProductList.vue'),
      },
      {
        path: 'branch-products/:id/edit',
        name: 'merchant-branch-product-edit',
        component: () => import('@/views/product/BranchProductEdit.vue'),
        props: true,
      },
      {
        path: 'sync-tasks',
        name: 'merchant-sync-tasks',
        component: () => import('@/views/product/SyncTaskList.vue'),
      },
      {
        path: 'sync-policy',
        name: 'merchant-sync-policy',
        component: () => import('@/views/product/SyncPolicy.vue'),
      },
      {
        path: 'members',
        name: 'merchant-members',
        component: () => import('@/views/member/MemberList.vue'),
      },
      {
        path: 'coupons',
        name: 'merchant-coupons',
        component: () => import('@/views/marketing/CouponList.vue'),
      },
      {
        path: 'full-reductions',
        name: 'merchant-full-reductions',
        component: () => import('@/views/marketing/FullReductionList.vue'),
      },
      {
        path: 'decoration',
        name: 'merchant-decoration',
        component: () => import('@/views/decoration/ShopDecoration.vue'),
      },
      {
        path: 'freight-templates',
        name: 'merchant-freight-templates',
        component: () => import('@/views/freight/FreightTemplates.vue'),
      },
      { path: 'password', name: 'merchant-password', component: () => import('@/views/merchant/auth/ChangePassword.vue') },
    ],
  },
]

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', redirect: '/merchant' },
    ...platformRoutes,
    ...merchantRoutes,
    { path: '/:pathMatch(.*)*', redirect: '/' },
  ],
})

// 未登录访问需要登录的页面时跳到对应入口的登录页（子路由继承父路由的 meta.portal）
router.beforeEach(async (to) => {
  const portal = to.meta.portal as Portal | undefined
  if (to.meta.public || !portal) {
    return true
  }
  if (!getToken(portal)) {
    return { name: `${portal}-login`, query: { redirect: to.fullPath } }
  }
  if (portal !== 'merchant') {
    return true
  }
  // 商户后台：按 /me/context 决定能进哪些页面
  const store = useMerchantContextStore()
  const context = store.context ?? (await store.load().catch(() => null))
  if (!context) {
    // 401 时请求层已经清掉 token 并跳登录页；其他错误也回登录页
    return { name: 'merchant-login', query: { redirect: to.fullPath } }
  }
  if (!context.passwordSet && to.name !== 'merchant-set-password') {
    return { name: 'merchant-set-password', query: { redirect: to.fullPath } }
  }
  const navItem = typeof to.name === 'string' ? navItemOfRoute(MERCHANT_NAV, to.name) : undefined
  if (navItem?.chainCopyOnly && !store.isChainCopyMode) {
    return { name: 'merchant-home' }
  }
  const permission = typeof to.name === 'string' ? permissionOfRoute(MERCHANT_NAV, to.name) : undefined
  if (permission && !store.can(permission)) {
    return to.name === 'merchant-home' ? { name: 'merchant-password' } : { name: 'merchant-home' }
  }
  return true
})

export default router
