import { createRouter, createWebHistory, type RouteLocationNormalized, type RouteLocationRaw } from 'vue-router'
import { mallHttp } from '@/api'
import { isLoggedIn } from '@/api/session'
import { isStaffLoggedIn } from '@/api/staffSession'
import { createShopGate } from './shopGate'

/** 需要登录的 C 端页面没登录时去顾客登录页，登录后回到原来要去的页面。 */
export function authGuard(to: RouteLocationNormalized, loggedIn: boolean): RouteLocationRaw | true {
  if (to.meta.requiresAuth && !loggedIn) {
    return { name: 'login', params: { shopCode: to.params.shopCode }, query: { redirect: to.fullPath } }
  }
  return true
}

/** 店员端独立路由守卫：仅校验店员 token，未登录跳店员登录页，绝不与顾客登录态混用。 */
export function staffAuthGuard(to: RouteLocationNormalized, staffLoggedIn: boolean): RouteLocationRaw | true {
  if (to.meta.requiresStaffAuth && !staffLoggedIn) {
    return { name: 'staff-login', params: { shopCode: to.params.shopCode }, query: { redirect: to.fullPath } }
  }
  return true
}

/** 登录后的跳转地址只接受本店铺内的站内路径，防止被带到别的网站。 */
export function safeRedirect(redirect: unknown, shopCode: string): string {
  const home = `/s/${encodeURIComponent(shopCode)}/me`
  if (typeof redirect !== 'string') return home
  const prefix = `/s/${encodeURIComponent(shopCode)}`
  const inShop = redirect === prefix || redirect.startsWith(`${prefix}/`) || redirect.startsWith(`${prefix}?`)
  return inShop && !redirect.startsWith(`${prefix}/login`) ? redirect : home
}

/** 店员登录后的跳转地址只接受本店铺的 /staff/{shopCode} 路径。 */
export function safeStaffRedirect(redirect: unknown, shopCode: string): string {
  const home = `/staff/${encodeURIComponent(shopCode)}`
  if (typeof redirect !== 'string') return home
  const inStaff = redirect === home || redirect.startsWith(`${home}/`) || redirect.startsWith(`${home}?`)
  return inStaff && !redirect.startsWith(`${home}/login`) ? redirect : home
}

// 店铺入口：/s/{shopCode}（PRD 4.1）；商户入驻申请：/apply（申请时还没有店铺）
const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', name: 'landing', component: () => import('@/views/Landing.vue') },
    { path: '/apply', name: 'apply', component: () => import('@/views/onboarding/Apply.vue') },
    { path: '/apply/progress', name: 'apply-progress', component: () => import('@/views/onboarding/ApplyProgress.vue') },
    { path: '/s/:shopCode', name: 'shop-home', component: () => import('@/views/mall/ShopHome.vue'), props: true },
    { path: '/s/:shopCode/stores', name: 'store-select', component: () => import('@/views/mall/StoreSelect.vue'), props: true },
    {
      path: '/s/:shopCode/cart',
      name: 'cart',
      component: () => import('@/views/cart/CartPage.vue'),
      props: true,
      meta: { requiresAuth: true },
    },
    {
      path: '/s/:shopCode/after-sales',
      name: 'after-sale-list',
      component: () => import('@/views/afterSale/AfterSaleList.vue'),
      props: true,
      meta: { requiresAuth: true },
    },
    {
      path: '/s/:shopCode/after-sales/apply',
      name: 'after-sale-apply',
      component: () => import('@/views/afterSale/AfterSaleApply.vue'),
      props: (route) => ({
        shopCode: String(route.params.shopCode ?? ''),
        shopOrderId: typeof route.query.shopOrderId === 'string' ? route.query.shopOrderId : '',
      }),
      meta: { requiresAuth: true },
    },
    {
      path: '/s/:shopCode/after-sales/:id(\\d+)',
      name: 'after-sale-detail',
      component: () => import('@/views/afterSale/AfterSaleDetail.vue'),
      props: true,
      meta: { requiresAuth: true },
    },
    {
      path: '/s/:shopCode/orders',
      name: 'order-list',
      component: () => import('@/views/order/OrderListPage.vue'),
      props: true,
      meta: { requiresAuth: true },
    },
    {
      path: '/s/:shopCode/orders/confirm',
      name: 'order-confirm',
      component: () => import('@/views/order/OrderPage.vue'),
      props: true,
      meta: { requiresAuth: true },
    },
    {
      path: '/s/:shopCode/orders/:payOrderId/pay',
      name: 'order-pay',
      component: () => import('@/views/order/OrderPayPage.vue'),
      props: true,
      meta: { requiresAuth: true },
    },
    {
      path: '/s/:shopCode/orders/:payOrderId/pay-result',
      name: 'order-pay-result',
      component: () => import('@/views/order/OrderPayResultPage.vue'),
      props: true,
      meta: { requiresAuth: true },
    },
    {
      path: '/s/:shopCode/orders/:shopOrderId',
      name: 'order-detail',
      component: () => import('@/views/order/OrderDetailPage.vue'),
      props: true,
      meta: { requiresAuth: true },
    },
    {
      path: '/s/:shopCode/products/:id',
      name: 'product-detail',
      component: () => import('@/views/mall/ProductDetail.vue'),
      props: (route) => ({ shopCode: route.params.shopCode, hqProductId: route.params.id }),
    },
    { path: '/s/:shopCode/login', name: 'login', component: () => import('@/views/Login.vue'), props: true },
    { path: '/s/:shopCode/me', name: 'profile', component: () => import('@/views/Profile.vue'), props: true },
    {
      path: '/s/:shopCode/addresses',
      name: 'address-list',
      component: () => import('@/views/address/AddressList.vue'),
      props: true,
      meta: { requiresAuth: true },
    },
    {
      path: '/s/:shopCode/addresses/new',
      name: 'address-new',
      component: () => import('@/views/address/AddressEdit.vue'),
      props: true,
      meta: { requiresAuth: true },
    },
    {
      path: '/s/:shopCode/addresses/:id/edit',
      name: 'address-edit',
      component: () => import('@/views/address/AddressEdit.vue'),
      props: true,
      meta: { requiresAuth: true },
    },
    {
      path: '/s/:shopCode/points',
      name: 'points-ledger',
      component: () => import('@/views/points/PointsLedger.vue'),
      props: true,
      meta: { requiresAuth: true },
    },
    {
      path: '/s/:shopCode/coupons',
      name: 'coupon-center',
      component: () => import('@/views/coupon/CouponCenter.vue'),
      props: true,
    },
    {
      path: '/s/:shopCode/me/coupons',
      name: 'my-coupons',
      component: () => import('@/views/coupon/MyCoupons.vue'),
      props: true,
      meta: { requiresAuth: true },
    },
    {
      path: '/s/:shopCode/preparing',
      name: 'shop-preparing',
      component: () => import('@/views/ShopPreparing.vue'),
      props: true,
    },
    {
      path: '/s/:shopCode/unavailable',
      name: 'shop-unavailable',
      component: () => import('@/views/ShopUnavailable.vue'),
      props: (route) => ({ shopCode: route.params.shopCode, reason: route.query.reason }),
    },
    {
      path: '/staff/:shopCode/login',
      name: 'staff-login',
      component: () => import('@/views/staff/StaffLoginPage.vue'),
      props: true,
      meta: { isStaff: true },
    },
    {
      path: '/staff/:shopCode',
      name: 'staff-home',
      component: () => import('@/views/staff/StaffPickupHomePage.vue'),
      props: true,
      meta: { isStaff: true, requiresStaffAuth: true },
    },
    {
      path: '/staff/:shopCode/verify/:code',
      name: 'staff-verify',
      component: () => import('@/views/staff/StaffPickupVerifyPage.vue'),
      props: true,
      meta: { isStaff: true, requiresStaffAuth: true },
    },
    {
      path: '/staff/:shopCode/result',
      name: 'staff-result',
      component: () => import('@/views/staff/StaffPickupResultPage.vue'),
      props: true,
      meta: { isStaff: true, requiresStaffAuth: true },
    },
    {
      path: '/staff/:shopCode/records',
      name: 'staff-records',
      component: () => import('@/views/staff/StaffPickupRecordsPage.vue'),
      props: true,
      meta: { isStaff: true, requiresStaffAuth: true },
    },
    { path: '/:pathMatch(.*)*', redirect: '/' },
  ],
})

// 停用 / 套餐到期的店铺：所有店铺页面都进不去，统一显示"店铺暂停营业"（店员核销端不受此限制）
router.beforeEach(createShopGate((shopCode) => mallHttp(shopCode).get('/shop', { silent: true })))
router.beforeEach((to) => authGuard(to, isLoggedIn()))
router.beforeEach((to) => staffAuthGuard(to, isStaffLoggedIn()))

declare module 'vue-router' {
  interface RouteMeta {
    requiresAuth?: boolean
    isStaff?: boolean
    requiresStaffAuth?: boolean
  }
}

export default router
