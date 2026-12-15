<script setup>
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import http from '../api/http'
import { useAuthStore } from '../stores/auth'
import { roleHome } from '../router'
import BrandMark from '../components/BrandMark.vue'
const router = useRouter(), auth = useAuthStore(), registering = ref(false), busy = ref(false), formRef = ref()
const form = reactive({ username: '', password: '', name: '', phone: '', birth_date: '', document_type: 'ID_CARD', document_no: '' })
const demoAccounts = ref([]), expanded = ref(false), demoBusy = ref('')
onMounted(async () => {
  if (!import.meta.env.DEV) return
  try { demoAccounts.value = (await http.get('/__demo/accounts')).data || [] } catch { /* Optional local demo accounts. */ }
})
async function fillDemoAccount(account) {
  if (busy.value || demoBusy.value) return
  demoBusy.value = account.username
  try {
    const { data } = await http.post('/__demo/credentials', { username: account.username })
    form.username = data.username
    form.password = data.password
    formRef.value?.clearValidate()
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
    <router-link class="login-brand" to="/" aria-label="疫苗服务主页"><span><BrandMark /></span><div>疫苗服务<small>VACCINATION CARE</small></div></router-link>
    <section class="login-intro"><router-link to="/" style="color:#d0e1d8;text-decoration:none;margin-bottom:32px">← 返回服务主页</router-link><span class="eyebrow">VACCINATION CARE</span><h1>预约有序<br>服务安心</h1><p>固定地点疫苗预约、排班与库存管理</p><div class="intro-note">查询疫苗批次与可约班次，随时查看本人预约和接种结果。</div></section>
    <section class="login-panel"><h2>{{ registering ? '创建居民账号' : '欢迎登录' }}</h2><p class="muted">{{ registering ? '仅限本人注册与预约' : '使用机构分配的账号或居民账号登录' }}</p>
      <el-form ref="formRef" :model="form" label-position="top" @submit.prevent="submit">
        <el-form-item label="账号" prop="username" :rules="[{ required: true, message: '请输入账号' }]"><el-input v-model="form.username" maxlength="50" autocomplete="username" /></el-form-item>
        <el-form-item label="密码" prop="password" :rules="[{ required: true, min: registering ? 10 : 1, message: '请输入密码，注册时至少10位' }]"><el-input v-model="form.password" type="password" show-password autocomplete="current-password" maxlength="72" /></el-form-item>
        <template v-if="registering">
          <el-form-item label="本人姓名" prop="name" :rules="[{ required: true, message: '请输入姓名' }]"><el-input v-model="form.name" maxlength="80" /></el-form-item>
          <el-form-item label="联系电话" prop="phone" :rules="[{ required: true, message: '请输入联系电话' }]"><el-input v-model="form.phone" maxlength="30" /></el-form-item>
          <el-form-item label="出生日期" prop="birth_date" :rules="[{ required: true, message: '请选择出生日期' }]"><el-date-picker v-model="form.birth_date" value-format="YYYY-MM-DD" :disabled-date="d => d > new Date()" /></el-form-item>
          <el-form-item label="证件类型"><el-select v-model="form.document_type"><el-option label="居民身份证" value="ID_CARD" /><el-option label="护照" value="PASSPORT" /><el-option label="其他证件" value="OTHER" /></el-select></el-form-item>
          <el-form-item label="证件号码" prop="document_no" :rules="[{ required: true, message: '请输入本人证件号码' }]"><el-input v-model="form.document_no" maxlength="80" /></el-form-item>
        </template>
        <el-button class="login-submit" type="primary" native-type="submit" :loading="busy" :disabled="!!demoBusy">{{ registering ? '注册居民账号' : '登录' }}</el-button>
        <el-button link @click="registering = !registering">{{ registering ? '已有账号，返回登录' : '居民首次使用？注册账号' }}</el-button>
      </el-form>
      <section v-if="!registering && demoAccounts.length" class="demo-login" aria-label="测试账号填入">
        <button class="demo-toggle" type="button" :aria-expanded="expanded" aria-controls="demo-account-buttons" @click="expanded = !expanded">
          <span>测试账号填入</span><span class="demo-toggle-hint">{{ expanded ? '收起 −' : '展开 ＋' }}</span>
        </button>
        <div v-show="expanded" id="demo-account-buttons" class="demo-content">
          <p>点击角色填入账号和密码，确认后点击“登录”。</p>
          <div class="demo-buttons"><el-button v-for="account in demoAccounts" :key="account.username" plain :loading="demoBusy === account.username" :disabled="busy || (!!demoBusy && demoBusy !== account.username)" @click="fillDemoAccount(account)">{{ account.label }}</el-button></div>
        </div>
      </section>
    </section>
  </main>
</template>
<style scoped>
.single-login{min-height:100vh;display:grid;grid-template-columns:1.1fr 1fr;background:var(--care-page)}.login-intro{padding:12vh 10%;background:var(--el-color-primary-dark-2);color:#fff;display:flex;flex-direction:column;justify-content:center}.eyebrow{letter-spacing:.2em;color:#b4d6be;font-size:12px}h1{font-size:clamp(44px,5vw,76px);line-height:1.3;margin:28px 0}h2{font-size:28px;margin-bottom:12px}.login-intro p{font-size:18px;color:#d0e1d8}.intro-note{margin-top:65px;line-height:1.9;max-width:330px;color:#b5cbc3}.login-panel{padding:7vh 14%;align-self:center;max-height:100vh;overflow:auto}.muted{color:#73818a;margin-bottom:26px}.login-submit{width:100%;margin:8px 0 16px}.el-date-editor{width:100%}@media(max-width:760px){.single-login{display:block}.login-intro{padding:30px}.login-intro h1{font-size:34px;margin:12px 0}.intro-note{display:none}.login-panel{padding:30px}}
</style>
<style scoped>
.single-login{position:relative;padding:20px;gap:20px;background:var(--care-cream);grid-template-columns:1.05fr 1fr;min-height:100vh}
.login-brand{position:absolute;top:48px;left:56px;z-index:1;display:flex;gap:11px;align-items:center;text-decoration:none;color:#fffdf1;font-size:21px;font-weight:500}
.login-brand>span{display:grid;place-items:center;width:39px;height:42px;border:1px solid #e6ebd780;border-radius:12px 12px 12px 3px;color:#eef3df}
.login-brand svg{width:24px}.login-brand small{display:block;font-size:8px;letter-spacing:1.8px;margin-top:5px;font-weight:400;color:#c9d7c2}
.login-intro{position:relative;isolation:isolate;overflow:hidden;border-radius:10px;padding:150px 10% 80px;min-height:calc(100vh - 40px);background:radial-gradient(ellipse at 75% 80%,#a7bd7d30,transparent 60%),linear-gradient(145deg,#2e5544,#315f4b 55%,#224c3b)}
.login-intro::after{content:'';position:absolute;z-index:-1;right:-220px;bottom:-240px;width:560px;height:560px;border:1px solid #d7e2bf26;border-radius:50%;box-shadow:0 0 0 70px #d7e2bf06,0 0 0 71px #d7e2bf1a;pointer-events:none}
.login-intro::before{content:'';position:absolute;z-index:-1;left:-150px;top:100px;width:350px;height:350px;border:1px solid #d7e2bf14;border-radius:50%;pointer-events:none}
.login-intro>a{font-size:12px;color:#e4eadb!important}.login-intro h1{font-family:var(--care-display-font);font-weight:500;letter-spacing:2px;line-height:1.55;font-size:clamp(38px,4.6vw,64px);margin:22px 0}
.login-intro .eyebrow{color:#cad9ba;font-size:10px}.login-intro>p{font-size:14px;color:#e0e8d8}.intro-note{margin-top:40px;color:#dae3ce;font-size:13px;line-height:2}
.login-panel{padding:52px 13%;max-height:calc(100vh - 40px)}.login-panel h2{font-family:var(--care-display-font);font-weight:500;font-size:32px;color:var(--care-ink)}.muted{font-size:13px;line-height:1.8;color:#6b7b62;margin-bottom:30px}
.login-panel .el-form-item{margin-bottom:22px}.login-panel :deep(.el-input__wrapper),.login-panel :deep(.el-select__wrapper){min-height:43px;background:#fffefa;box-shadow:0 0 0 1px #d9e2cf inset}.login-panel :deep(.el-input__wrapper.is-focus),.login-panel :deep(.el-select__wrapper.is-focused){box-shadow:0 0 0 1px var(--care-brand) inset}
.login-submit{min-height:44px;border-radius:5px;font-size:14px}.demo-login{border-color:#dce4d1}.demo-toggle{font-size:12px;color:#607454}
@media(max-width:900px){.login-panel{padding:46px 9%}.login-brand{left:45px}.login-intro{padding-left:8%;padding-right:8%}}
@media(max-width:760px){.single-login{display:block;padding:12px}.login-brand{top:32px;left:32px;font-size:18px}.login-intro{min-height:0;padding:100px 26px 28px;border-radius:8px;background-position:center 56%}.login-intro h1{font-size:36px;margin:14px 0}.login-intro h1 br{display:revert}.login-intro>p{font-size:12px}.login-intro>a{margin-bottom:18px!important}.intro-note{display:none}.login-panel{padding:34px 20px;max-height:none;overflow:visible}.login-panel h2{font-size:28px}.login-panel .el-form-item{margin-bottom:20px}}
</style>
<style scoped>
.demo-login{margin-top:26px;border-top:1px solid #dce5df;padding-top:18px}.demo-toggle{display:flex;justify-content:space-between;align-items:center;width:100%;padding:6px 0;border:0;background:none;color:#426457;cursor:pointer;text-align:left;font-size:13px}.demo-toggle-hint{font-size:12px;color:#7b8d84}.demo-content p{color:#7b8d84;font-size:12px;margin:12px 0 14px;line-height:1.7}.demo-buttons{display:grid;grid-template-columns:1fr 1fr;gap:10px}.demo-buttons .el-button{margin:0;min-height:40px}
</style>
