<template>
  <el-container class="console" @keydown.esc="mobileNavOpen = false">
    <button v-if="mobileNavOpen" class="nav-backdrop" aria-label="关闭导航" @click="mobileNavOpen = false" />
    <el-aside id="workspace-navigation" width="228px" class="aside" :class="{ 'is-open': mobileNavOpen }">
      <div class="brand"><span class="brand-mark"><AppIcon /></span><div><strong>疫苗管理系统</strong><span>接种服务 · 协同管理</span></div></div>
      <div class="nav-label">{{ roleText }}工作台</div>
      <el-menu :default-active="$route.path" router aria-label="功能导航">
        <el-menu-item v-for="m in menus" :key="m.path" :index="m.path">
          <AppIcon :name="m.path.split('/').pop()" class="nav-icon" /><span>{{ m.title }}</span><AppIcon name="arrow" class="nav-arrow" />
        </el-menu-item>
      </el-menu>
      <div class="aside-footer"><span class="footer-dot" />疫苗预约与全流程管理</div>
    </el-aside>
    <el-container class="workspace">
      <el-header class="header">
        <div class="header-location"><el-button class="nav-toggle" text aria-label="切换导航" aria-controls="workspace-navigation" :aria-expanded="mobileNavOpen" @click="mobileNavOpen = !mobileNavOpen"><AppIcon name="menu" /></el-button><span class="workspace-label">{{ roleText }}工作台</span><span class="breadcrumb-sep">/</span><span>{{ $route.meta.title }}</span></div>
        <span class="user-info">
          <span class="avatar">{{ (auth.realName || auth.username || '用户').slice(0, 1) }}</span>
          <span class="name">{{ auth.realName || auth.username }}</span>
          <el-tag size="small" type="info" effect="plain">{{ roleText }}</el-tag><span class="user-divider" />
          <el-button link @click="onLogout">退出登录</el-button>
        </span>
      </el-header>
      <el-main class="main">
        <div class="page-heading"><div><h1>{{ $route.meta.title }}</h1><p>{{ pageDescriptions[$route.path] }}</p></div><span class="page-context">{{ roleText }} · {{ menus.length }} 项服务</span></div>
        <div class="page-content"><router-view /></div>
        <footer class="workspace-footer">疫苗管理系统<span>让每一次接种有序可循</span></footer>
      </el-main>
    </el-container>
  </el-container>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '../stores/auth'
import AppIcon from '../components/AppIcon.vue'

const mobileNavOpen = ref(false)
const route = useRoute()
watch(() => route.path, () => { mobileNavOpen.value = false })
const pageDescriptions = {
  '/user/query': '选择疫苗、接种机构与班次，安排您的下一次接种。',
  '/user/appointments': '查看预约进度与接种安排，管理您的预约。',
  '/user/records': '查看历次接种信息与疫苗批次，留存健康记录。',
  '/admin/alerts': '关注库存风险，及时处理临期、过期与低库存疫苗。',
  '/admin/shifts': '掌握疫苗库存，安排接种班次与护士排班。',
  '/admin/nurses': '维护接种护士资料，为日常排班做好准备。',
  '/admin/supplies': '核对供货信息与批次，完成疫苗入库。',
  '/admin/appointments': '核对居民预约信息，登记接种结果。',
  '/manufacturer/vaccines': '维护疫苗资料，管理本厂的疫苗关联。',
  '/manufacturer/batches': '维护生产批次、产量与有效期，支持全程追溯。',
  '/manufacturer/supplies': '创建供货安排，查看机构收货与入库进度。',
  '/super/institutions': '维护接种机构资料与联系方式，开通机构管理员账号。',
  '/super/vaccines': '统一维护疫苗基础资料与生产商关联信息。',
  '/super/manufacturers': '维护生产商资质、联系方式与登录账号。',
}

const auth = useAuthStore()
const router = useRouter()

const roleTexts = {
  USER: '居民',
  INSTITUTION_ADMIN: '机构管理员',
  MANUFACTURER: '生产商',
  SUPER_ADMIN: '超级管理员',
}

const menusByRole = {
  USER: [
    { path: '/user/workflows', title: '业务作业中心' },
    { path: '/user/query', title: '疫苗查询与预约' },
    { path: '/user/appointments', title: '我的预约' },
    { path: '/user/records', title: '接种记录' },
  ],
  INSTITUTION_ADMIN: [
    { path: '/admin/workflows', title: '业务作业中心' },
    { path: '/admin/alerts', title: '预警看板' },
    { path: '/admin/shifts', title: '班次与排班' },
    { path: '/admin/nurses', title: '护士管理' },
    { path: '/admin/supplies', title: '供货入库' },
    { path: '/admin/appointments', title: '接种处理' },
  ],
  MANUFACTURER: [
    { path: '/manufacturer/workflows', title: '业务作业中心' },
    { path: '/manufacturer/vaccines', title: '疫苗维护' },
    { path: '/manufacturer/batches', title: '批次管理' },
    { path: '/manufacturer/supplies', title: '供货记录' },
  ],
  SUPER_ADMIN: [
    { path: '/super/workflows', title: '业务作业中心' },
    { path: '/super/institutions', title: '机构管理' },
    { path: '/super/vaccines', title: '疫苗维护' },
    { path: '/super/manufacturers', title: '生产商管理' },
  ],
}

const menus = computed(() => menusByRole[auth.role] || [])
const roleText = computed(() => roleTexts[auth.role] || auth.role)

function onLogout() {
  auth.logout()
  router.replace('/login')
}
</script>

<style scoped>
.console {
  height: 100%;
  background: var(--el-bg-color-page);
}

.aside {
  display: flex;
  flex-direction: column;
  background: #fff;
  border-right: 1px solid #e3e9e9;
  flex-shrink: 0;
}

.aside :deep(.el-menu) {
  border-right: none;
  padding: 0 12px;
}

.header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  background: #fff;
  border-bottom: 1px solid #e6ecec;
  height: 68px;
  flex-shrink: 0;
  padding: 0 32px;
  gap: 16px;
}

.user-info {
  display: flex;
  align-items: center;
  gap: 10px;
}

.name {
  color: #303133;
}

.main {
  padding: 30px 32px 0;
}
.brand { height: 94px; display: flex; align-items: center; gap: 11px; padding: 0 22px; }
.brand-mark { display: grid; place-items: center; width: 36px; height: 36px; border-radius: 10px; color: #fff; background: #16776b; }
.brand-mark svg { width: 22px; height: 22px; }
.brand strong { display: block; font-size: 17px; letter-spacing: .3px; }
.brand div > span { display: block; font-size: 11px; color: #84918f; margin-top: 5px; }
.nav-label { color: #8b969d; font-size: 11px; letter-spacing: 1px; padding: 20px 24px 12px; }
.aside :deep(.el-menu-item) { height: 46px; margin-bottom: 6px; border-radius: 7px; padding: 0 14px !important; color: #596a73; gap: 12px; }
.aside :deep(.el-menu-item:hover) { background: #f5f8f7; }
.aside :deep(.el-menu-item.is-active) { background: #edf5f2; color: #16776b; font-weight: 600; }
.nav-icon { width: 19px; height: 19px; }
.nav-arrow { width: 13px; height: 13px; margin-left: auto; opacity: 0; }
.is-active .nav-arrow { opacity: .7; }
.aside-footer { margin: auto 20px 0; padding: 22px 0; border-top: 1px solid #edf1f1; font-size: 11px; color: #8c989e; display: flex; align-items: center; gap: 7px; }
.footer-dot { width: 6px; height: 6px; background: #89aca1; border-radius: 50%; }
.workspace { min-width: 0; }
.header-location { display: flex; align-items: center; gap: 15px; font-size: 13px; white-space: nowrap; }
.workspace-label { color: #7b8b93; }
.breadcrumb-sep { color: #c4ced1; }
.user-info { white-space: nowrap; font-size: 13px; }
.avatar { display: grid; place-items: center; width: 30px; height: 30px; border-radius: 50%; color: #37786b; background: #eaf2ef; font-size: 12px; font-weight: 600; }
.user-divider { height: 16px; width: 1px; background: #e5ebed; margin: 0 6px; }
.page-heading { display: flex; justify-content: space-between; align-items: center; gap: 16px; margin: 0 auto 26px; max-width: 1600px; }
.page-heading h1 { font-size: 25px; font-weight: 600; letter-spacing: -.5px; line-height: 1.4; }
.page-heading p { color: #7a8991; font-size: 13px; line-height: 1.8; margin-top: 8px; }
.page-context { color: #8a999f; font-size: 12px; white-space: nowrap; }
.page-content { max-width: 1600px; margin: 0 auto; min-width: 0; }
.workspace-footer { display: flex; justify-content: space-between; gap: 12px; color: #98a4a9; font-size: 11px; padding: 24px 0; max-width: 1600px; margin: 0 auto; }
.nav-toggle, .nav-backdrop { display: none; }
@media (max-width: 1100px) { .header { padding: 0 22px; } .main { padding: 24px 22px 0; } .page-context { display: none; } }
@media (max-width: 760px) {
  .aside { position: fixed; z-index: 110; height: 100dvh; left: 0; top: 0; transform: translateX(-100%); visibility: hidden; transition: transform .2s; }
  .aside.is-open { transform: translateX(0); visibility: visible; }
  .nav-backdrop { display: block; position: fixed; inset: 0; background: #1f343b55; border: 0; z-index: 109; }
  .nav-toggle { display: inline-flex; padding: 6px; }
  .nav-toggle svg { width: 21px; height: 21px; }
  .header { padding: 0 16px; height: 60px; }
  .header-location { gap: 8px; }
  .workspace-label, .breadcrumb-sep, .user-info .el-tag, .user-divider { display: none; }
  .user-info { gap: 8px; }
  .main { padding: 22px 16px 0; }
  .page-heading { margin-bottom: 20px; }
  .page-heading h1 { font-size: 22px; }
  .workspace-footer span { display: none; }
}
@media (max-width: 380px) { .name { display: none; } }
</style>
