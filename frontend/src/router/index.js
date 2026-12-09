import { createRouter, createWebHistory } from 'vue-router'
import { useAuthStore } from '../stores/auth'
export const roleHome = { RESIDENT: '/console/shifts', SCHEDULER: '/console/shifts', PURCHASER: '/console/receipts', SUPER_ADMIN: '/console/finance', STAFF_MANAGER: '/console/nurses', NURSE: '/console/nurse-profile' }
const router = createRouter({history: createWebHistory(), routes: [
{ path: '/login', component: () => import('../views/Login.vue'), meta: { public: true } },
{ path: '/console/:section', component: () => import('../views/SingleConsole.vue') },
{ path: '/:pathMatch(.*)*', redirect: () => roleHome[useAuthStore().role] || '/login' },
]})
router.beforeEach(to => { const auth = useAuthStore(); if (!to.meta.public && (!auth.isLoggedIn || !roleHome[auth.role])) return '/login' })
export default router
