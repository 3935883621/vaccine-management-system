<script setup>
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import http from '../api/http'
import { useAuthStore } from '../stores/auth'
import { roleHome } from '../router'
import { useDemoClockStore, businessMillis } from '../stores/demoClock'
const clock = useDemoClockStore()
const router = useRouter(), auth = useAuthStore(), registering = ref(false), busy = ref(false), formRef = ref()
const form = reactive({ username: '', password: '', name: '', phone: '', birth_date: '', document_type: 'ID_CARD', document_no: '' })
const demoAccounts = ref([]), expanded = ref(false), demoBusy = ref('')
onMounted(async () => {
  if (!import.meta.env.DEV) return
  try { demoAccounts.value = (await http.get('/__demo/accounts')).data || [] } catch { /* Optional local demo accounts. */ }
})
async function demoLogin(account) {
  if (busy.value || demoBusy.value) return
  demoBusy.value = account.username
  try {
    const { data } = await http.post('/__demo/login', { username: account.username })
    auth.setLogin(data)
    await router.push(roleHome[data.role])
  } finally { demoBusy.value = '' }
}
async function submit() {
  if (busy.value || demoBusy.value) return
  if (!await formRef.value.validate().catch(() => false)) return
  busy.value = true
  try {
    if (registering.value) { await http.post('/api/auth/register', form); ElMessage.success('注册成功，请登录'); registering.value = false }
    else { const { data } = await http.post('/api/auth/login', form); auth.setLogin(data); router.push(roleHome[data.role]) }
  } finally { busy.value = false }
}
</script>
<template>
  <main class="single-login">
    <section class="login-intro"><span class="eyebrow">VACCINATION CARE</span><h1>预约有序<br>服务安心</h1><p>单机构疫苗预约、排班与库存管理</p><div class="intro-note">查看接种班次，了解费用构成，随时查询本人预约与接种结果。</div></section>
    <section class="login-panel"><h2>{{ registering ? '创建居民账号' : '欢迎登录' }}</h2><p class="muted">{{ registering ? '仅限本人注册与预约' : '使用机构分配的账号或居民账号登录' }}</p>
      <el-form ref="formRef" :model="form" label-position="top" @submit.prevent="submit">
        <el-form-item label="账号" prop="username" :rules="[{ required: true, message: '请输入账号' }]"><el-input v-model="form.username" maxlength="50" autocomplete="username" /></el-form-item>
        <el-form-item label="密码" prop="password" :rules="[{ required: true, min: registering ? 10 : 1, message: '请输入密码，注册时至少10位' }]"><el-input v-model="form.password" type="password" show-password autocomplete="current-password" maxlength="72" /></el-form-item>
        <template v-if="registering">
          <el-form-item label="本人姓名" prop="name" :rules="[{ required: true, message: '请输入姓名' }]"><el-input v-model="form.name" maxlength="80" /></el-form-item>
          <el-form-item label="联系电话" prop="phone" :rules="[{ required: true, message: '请输入联系电话' }]"><el-input v-model="form.phone" maxlength="30" /></el-form-item>
          <el-form-item label="出生日期" prop="birth_date" :rules="[{ required: true, message: '请选择出生日期' }]"><el-date-picker v-model="form.birth_date" value-format="YYYY-MM-DD" :disabled-date="d => businessMillis(`${d.getFullYear()}-${String(d.getMonth()+1).padStart(2,'0')}-${String(d.getDate()).padStart(2,'0')}T00:00:00`) > clock.nowMillis" /></el-form-item>
          <el-form-item label="证件类型"><el-select v-model="form.document_type"><el-option label="居民身份证" value="ID_CARD" /><el-option label="护照" value="PASSPORT" /><el-option label="其他证件" value="OTHER" /></el-select></el-form-item>
          <el-form-item label="证件号码" prop="document_no" :rules="[{ required: true, message: '请输入本人证件号码' }]"><el-input v-model="form.document_no" maxlength="80" /></el-form-item>
        </template>
        <el-button class="login-submit" type="primary" native-type="submit" :loading="busy" :disabled="!!demoBusy">{{ registering ? '注册居民账号' : '登录' }}</el-button>
        <el-button link @click="registering = !registering">{{ registering ? '已有账号，返回登录' : '居民首次使用？注册账号' }}</el-button>
      </el-form>
      <section v-if="!registering && demoAccounts.length" class="demo-login" aria-label="测试账号快捷登录">
        <button class="demo-toggle" type="button" :aria-expanded="expanded" aria-controls="demo-account-buttons" @click="expanded = !expanded">
          <span>测试账号快捷登录</span><span class="demo-toggle-hint">{{ expanded ? '收起 −' : '展开 ＋' }}</span>
        </button>
        <div v-show="expanded" id="demo-account-buttons" class="demo-content">
          <p>选择角色，直接进入测试账号。</p>
          <div class="demo-buttons"><el-button v-for="account in demoAccounts" :key="account.username" plain :loading="demoBusy === account.username" :disabled="busy || (!!demoBusy && demoBusy !== account.username)" @click="demoLogin(account)">{{ account.label }}</el-button></div>
        </div>
      </section>
    </section>
  </main>
</template>
<style scoped>
.single-login{min-height:100vh;display:grid;grid-template-columns:1.1fr 1fr;background:#f6f8f7}.login-intro{padding:12vh 10%;background:#143f39;color:#fff;display:flex;flex-direction:column;justify-content:center}.eyebrow{letter-spacing:.2em;color:#b4d6be;font-size:12px}h1{font-size:clamp(44px,5vw,76px);line-height:1.3;margin:28px 0}h2{font-size:28px;margin-bottom:12px}.login-intro p{font-size:18px;color:#d0e1d8}.intro-note{margin-top:65px;line-height:1.9;max-width:330px;color:#b5cbc3}.login-panel{padding:7vh 14%;align-self:center;max-height:100vh;overflow:auto}.muted{color:#73818a;margin-bottom:26px}.login-submit{width:100%;margin:8px 0 16px}.el-date-editor{width:100%}@media(max-width:760px){.single-login{display:block}.login-intro{padding:30px}.login-intro h1{font-size:34px;margin:12px 0}.intro-note{display:none}.login-panel{padding:30px}}
</style>
<style scoped>
.demo-login{margin-top:26px;border-top:1px solid #dce5df;padding-top:18px}.demo-toggle{display:flex;justify-content:space-between;align-items:center;width:100%;padding:6px 0;border:0;background:none;color:#426457;cursor:pointer;text-align:left;font-size:13px}.demo-toggle-hint{font-size:12px;color:#7b8d84}.demo-content p{color:#7b8d84;font-size:12px;margin:12px 0 14px;line-height:1.7}.demo-buttons{display:grid;grid-template-columns:1fr 1fr;gap:10px}.demo-buttons .el-button{margin:0;min-height:40px}
</style>
