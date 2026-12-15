import { createRouter, createWebHistory } from 'vue-router'
import { mallHttp } from '@/api'
import { createShopGate } from './shopGate'

// 店铺入口：/s/{shopCode}（PRD 4.1）；商户入驻申请：/apply（申请时还没有店铺）
const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', name: 'landing', component: () => import('@/views/Landing.vue') },
    { path: '/apply', name: 'apply', component: () => import('@/views/onboarding/Apply.vue') },
    { path: '/apply/progress', name: 'apply-progress', component: () => import('@/views/onboarding/ApplyProgress.vue') },
    { path: '/s/:shopCode', name: 'shop-home', component: () => import('@/views/ShopHomePlaceholder.vue'), props: true },
    { path: '/s/:shopCode/login', name: 'login', component: () => import('@/views/LoginPlaceholder.vue'), props: true },
    {
      path: '/s/:shopCode/unavailable',
      name: 'shop-unavailable',
      component: () => import('@/views/ShopUnavailable.vue'),
      props: (route) => ({ shopCode: route.params.shopCode, reason: route.query.reason }),
    },
    { path: '/:pathMatch(.*)*', redirect: '/' },
  ],
})

// 停用 / 套餐到期的店铺：所有店铺页面都进不去，统一显示"店铺暂停营业"
router.beforeEach(createShopGate((shopCode) => mallHttp(shopCode).get('/shop', { silent: true })))

export default router
