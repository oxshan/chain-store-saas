import { createRouter, createWebHistory } from 'vue-router'

// 店铺入口：/s/{shopCode}（PRD 4.1）
const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', name: 'landing', component: () => import('@/views/Landing.vue') },
    { path: '/s/:shopCode', name: 'shop-home', component: () => import('@/views/ShopHomePlaceholder.vue'), props: true },
    { path: '/s/:shopCode/login', name: 'login', component: () => import('@/views/LoginPlaceholder.vue'), props: true },
    { path: '/:pathMatch(.*)*', redirect: '/' },
  ],
})

export default router
