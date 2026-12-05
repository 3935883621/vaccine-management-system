<template>
  <div class="login-page">
    <div class="login-shell">
    <section class="login-intro">
      <div class="login-brand"><span class="brand-icon"><AppIcon /></span>疫苗管理系统</div>
      <div class="intro-content"><span class="intro-label">接种服务与协同管理平台</span><h1>接种有安排，<br />管理有条理。</h1><p>连接居民、接种机构与生产商，<br />让预约、库存与批次信息清晰可循。</p>
      <div class="service-list"><div><AppIcon name="appointments" /><span><strong>便捷预约</strong><small>查询疫苗，选择机构与接种班次</small></span></div><div><AppIcon name="supplies" /><span><strong>有序管理</strong><small>协同排班、供货入库与库存预警</small></span></div><div><AppIcon name="records" /><span><strong>全程可溯</strong><small>关联生产批次、供货与接种记录</small></span></div></div></div>
      <span class="intro-footer">疫苗预约 · 库存管理 · 批次追溯</span>
    </section>
    <section class="login-card">
      <span class="login-eyebrow">欢迎使用</span><h2 class="title">登录工作台</h2>
      <p class="subtitle">选择您的角色，使用对应账号登录。</p>
      <el-form :model="form" label-position="top" @keyup.enter="onLogin" size="large">
        <el-form-item label="角色">
          <el-select v-model="form.role" placeholder="请选择登录角色" style="width: 100%">
            <el-option v-for="(t, r) in roleTexts" :key="r" :label="t" :value="r" />
          </el-select>
        </el-form-item>
        <el-form-item label="用户名">
          <el-input v-model="form.username" placeholder="请输入用户名" autocomplete="username" />
        </el-form-item>
        <el-form-item label="密码">
          <el-input v-model="form.password" type="password" show-password placeholder="请输入密码" autocomplete="current-password" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" style="width: 100%" :loading="loading" @click="onLogin">
            登录
          </el-button>
        </el-form-item>
        <el-form-item v-if="form.role === 'USER'">
          <el-button link type="primary" @click="regVisible = true">没有账号？居民注册</el-button>
        </el-form-item>
      </el-form>
    </section>
    </div>

    <!-- 居民注册 -->
    <el-dialog v-model="regVisible" title="居民注册" width="480px">
      <el-form :model="regForm" label-width="90px">
        <el-form-item label="用户名" required><el-input v-model="regForm.username" /></el-form-item>
        <el-form-item label="密码" required><el-input v-model="regForm.password" type="password" show-password /></el-form-item>
        <el-form-item label="姓名" required><el-input v-model="regForm.realName" /></el-form-item>
        <el-form-item label="身份证号" required><el-input v-model="regForm.idCard" /></el-form-item>
        <el-form-item label="手机号" required><el-input v-model="regForm.phone" /></el-form-item>
        <el-form-item label="性别">
          <el-radio-group v-model="regForm.gender">
            <el-radio :value="1">男</el-radio>
            <el-radio :value="2">女</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="出生日期">
          <el-date-picker v-model="regForm.birthDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="regVisible = false">取消</el-button>
        <el-button type="primary" :loading="regLoading" @click="onRegister">注册</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import http from '../api/http'
import { useAuthStore } from '../stores/auth'
import { roleHome } from '../router'
import AppIcon from '../components/AppIcon.vue'

const auth = useAuthStore()
const router = useRouter()
const route = useRoute()

const roleTexts = {
  USER: '居民',
  INSTITUTION_ADMIN: '机构管理员',
  MANUFACTURER: '生产商',
  SUPER_ADMIN: '超级管理员',
}

const form = reactive({ role: 'USER', username: '', password: '' })
const loading = ref(false)

async function onLogin() {
  if (!form.role || !form.username || !form.password) {
    ElMessage.warning('请填写完整的登录信息')
    return
  }
  loading.value = true
  try {
    const res = await http.post('/api/auth/login', {
      username: form.username,
      password: form.password,
      role: form.role,
    })
    auth.setLogin(res.data)
    ElMessage.success(`欢迎，${res.data.realName || res.data.username}`)
    router.replace(route.query.redirect || roleHome[auth.role] || '/')
  } finally {
    loading.value = false
  }
}

// ---------------- 居民注册 ----------------
const regVisible = ref(false)
const regLoading = ref(false)
const regForm = reactive({
  username: '',
  password: '',
  realName: '',
  idCard: '',
  phone: '',
  gender: 1,
  birthDate: '',
})

async function onRegister() {
  if (!regForm.username || !regForm.password || !regForm.realName || !regForm.idCard || !regForm.phone) {
    ElMessage.warning('请填写完整信息（用户名/密码/姓名/身份证/手机号）')
    return
  }
  regLoading.value = true
  try {
    await http.post('/api/auth/register', { ...regForm })
    ElMessage.success('注册成功，请登录')
    regVisible.value = false
    form.username = regForm.username
    form.password = regForm.password
  } finally {
    regLoading.value = false
  }
}
</script>

<style scoped>
.login-page {
  min-height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  background: #f2f6f5;
  padding: 40px 24px;
}
.login-shell { width: 980px; max-width: 100%; display: grid; grid-template-columns: 1fr 1fr; border: 1px solid #e1e9e6; border-radius: 16px; overflow: hidden; background: #fff; box-shadow: 0 16px 64px #294f4010; }
.login-intro { background: #eaf2ee; padding: 36px 40px; display: flex; flex-direction: column; color: #28584d; }
.login-brand { display: flex; align-items: center; gap: 10px; font-size: 17px; font-weight: 600; }
.brand-icon { width: 33px; height: 33px; display: grid; place-items: center; color: white; background: #16776b; border-radius: 9px; }
.brand-icon svg { width: 21px; height: 21px; }
.intro-content { padding: 56px 0 42px; }
.intro-label { font-size: 11px; letter-spacing: 2px; color: #708e83; }
.intro-content h1 { font-size: 36px; line-height: 1.5; font-weight: 600; margin: 15px 0; letter-spacing: 1px; }
.intro-content > p { font-size: 13px; line-height: 1.9; color: #6e877e; }
.service-list { margin-top: 36px; display: grid; gap: 22px; }
.service-list > div { display: flex; gap: 14px; align-items: center; }
.service-list svg { width: 22px; height: 22px; color: #609282; }
.service-list strong { display: block; font-size: 13px; font-weight: 500; }
.service-list small { display: block; font-size: 11px; color: #7c9289; margin-top: 5px; }
.intro-footer { font-size: 11px; color: #8ba096; margin-top: auto; }
.login-card { padding: 60px 48px 40px; min-width: 0; }
.login-eyebrow { font-size: 12px; color: #82928b; }
.title { font-size: 26px; font-weight: 600; margin-top: 8px; }
.subtitle { color: #85928d; font-size: 13px; margin: 12px 0 30px; line-height: 1.7; }
.login-card :deep(.el-form-item) { margin-bottom: 20px; }
.login-card :deep(.el-form-item__label) { color: #56665f; font-size: 13px; padding-bottom: 6px; }
@media (max-width: 800px) { .login-shell { max-width: 480px; grid-template-columns: 1fr; } .login-intro { padding: 24px 32px; } .intro-content, .intro-footer { display: none; } .login-card { padding: 32px; } }
@media (max-width: 420px) { .login-page { padding: 20px 16px; } .login-card { padding: 26px 24px; } }
</style>
