import { createRouter, createWebHistory, type RouteRecordRaw } from 'vue-router'
import { getToken, type Portal } from '@/api/session'

const portalRoutes = (portal: Portal, title: string): RouteRecordRaw[] => [
  {
    path: `/${portal}/login`,
    name: `${portal}-login`,
    component: () => import('@/views/LoginPlaceholder.vue'),
    props: { portal, title },
    meta: { public: true },
  },
  {
    path: `/${portal}`,
    name: `${portal}-home`,
    component: () => import('@/views/HomePlaceholder.vue'),
    props: { portal, title },
    meta: { portal },
  },
]

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', redirect: '/merchant' },
    ...portalRoutes('platform', '平台后台'),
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
          path: 'freight-templates',
          name: 'merchant-freight-templates',
          component: () => import('@/views/freight/FreightTemplates.vue'),
        },
      ],
    },
    { path: '/:pathMatch(.*)*', redirect: '/' },
  ],
})

// 未登录访问需要登录的页面时跳到对应入口的登录页
router.beforeEach((to) => {
  const portal = to.meta.portal as Portal | undefined
  if (!to.meta.public && portal && !getToken(portal)) {
    return { name: `${portal}-login`, query: { redirect: to.fullPath } }
  }
  return true
})

export default router
