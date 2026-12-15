import { createRouter, createWebHistory, type RouteRecordRaw } from 'vue-router'
import { getToken, type Portal } from '@/api/session'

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

// 商户后台：登录在 F2 实现；业务页面挂在 MerchantLayout 下，随各功能分支加入
const merchantRoutes: RouteRecordRaw[] = [
  {
    path: '/merchant/login',
    name: 'merchant-login',
    component: () => import('@/views/LoginPlaceholder.vue'),
    props: { portal: 'merchant', title: '商户后台' },
    meta: { public: true },
  },
  {
    path: '/merchant',
    component: () => import('@/layouts/MerchantLayout.vue'),
    meta: { portal: 'merchant' },
    children: [
      { path: '', name: 'merchant-home', component: () => import('@/views/merchant/MerchantHome.vue') },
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
        path: 'members',
        name: 'merchant-members',
        component: () => import('@/views/member/MemberList.vue'),
      },
      {
        path: 'freight-templates',
        name: 'merchant-freight-templates',
        component: () => import('@/views/freight/FreightTemplates.vue'),
      },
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
router.beforeEach((to) => {
  const portal = to.meta.portal as Portal | undefined
  if (!to.meta.public && portal && !getToken(portal)) {
    return { name: `${portal}-login`, query: { redirect: to.fullPath } }
  }
  return true
})

export default router
