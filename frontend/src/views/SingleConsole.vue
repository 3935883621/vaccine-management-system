<script setup>
import { computed, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import http from '../api/http'
import { useAuthStore } from '../stores/auth'
import { roleHome } from '../router'
const route = useRoute(), router = useRouter(), auth = useAuthStore()
const roleNames = { SUPER_ADMIN: '超级管理员', SCHEDULER: '机构排班人员', PURCHASER: '机构采购人员', RESIDENT: '居民' }
const menus = {
  SUPER_ADMIN: [['finance', '金额与结算'], ['accounts', '内部账号'], ['resources', '基础资料'], ['batches', '批次与收费标准'], ['receipts', '采购入库明细'], ['appointments', '服务记录'], ['institution', '机构信息']],
  SCHEDULER: [['shifts', '班次与排班'], ['appointments', '现场服务'], ['batches', '批次库存']],
  PURCHASER: [['receipts', '采购入库'], ['batches', '批次库存']],
  RESIDENT: [['shifts', '可约班次'], ['appointments', '我的预约与费用'], ['profile', '本人资料']],
}
const nav = computed(() => menus[auth.role] || []), section = computed(() => route.params.section)
const title = computed(() => nav.value.find(x => x[0] === section.value)?.[1] || '')
const institution = ref({}), rows = ref([]), vaccines = ref([]), staff = ref([]), batches = ref([]), profile = reactive({}), finance = ref({}), loading = ref(false), saving = ref(false)
const today = new Date().toLocaleDateString('sv-SE', { timeZone: 'Asia/Shanghai' })
const filters = reactive({ from: today.slice(0, 7) + '-01', to: today, vaccine_id: '', batch_id: '' })
const labels = {
  DRAFT: '草稿', PUBLISHED: '已发布', CANCELLED: '已取消', ENDED: '已结束', BOOKED: '已预约', COMPLETED: '已接种', RESIDENT_CANCELLED: '居民取消', INSTITUTION_CANCELLED: '机构取消', NOT_VACCINATED: '现场未接种', NO_SHOW: '爽约',
  PREPAY_PENDING: '待模拟预付', PREPAID: '已预付，待尾款', RETAINED: '预付款已留存', PREPAYMENT: '模拟预付款', PREPAY_REFUND: '模拟预付款退款', PENDING: '待收款', PAID: '已收款', FREE: '免费', VOID: '已作废', REFUND_PENDING: '待退款', REFUNDED: '已退款', PROGRAM: '免疫规划', NON_PROGRAM: '非免疫规划', PURCHASE: '有偿采购', ALLOCATION: '免费调拨', PURCHASE_PAYMENT: '采购付款', COLLECTION: '接种收款', REFUND: '接种退款', SUPER_ADMIN: '超级管理员', SCHEDULER: '排班人员', PURCHASER: '采购人员', RESIDENT: '居民', PASS: '通过', FAIL: '未通过',
}
const show = value => value == null || value === '' ? '—' : (labels[value] ?? value)
const money = value => value == null ? '待配置' : '¥' + Number(value).toFixed(2)
const time = value => value ? String(value).replace('T', ' ').slice(0, 19) : '—'
const localNow = () => { const d = new Date(); return new Date(d.getTime() - d.getTimezoneOffset() * 60000).toISOString().slice(0, 19) }
const isSuper = computed(() => auth.role === 'SUPER_ADMIN'), isScheduler = computed(() => auth.role === 'SCHEDULER'), isResident = computed(() => auth.role === 'RESIDENT')
const prepaymentPolicy = 'SIMULATED_20PCT_24H_V1'
const paymentTerms = '模拟付款：先付总费用20%，核查通过后付80%尾款。提前至少24小时取消全退；不足24小时取消或爽约不退预付款。机构取消或现场未接种全退，免费预约不收款。'
async function get(path) { return (await http.get('/api/' + path)).data }
let loadVersion = 0
async function load() {
  if (!nav.value.some(x => x[0] === section.value)) { router.replace(roleHome[auth.role]); return }
  const version = ++loadVersion
  loading.value = true
  try {
    institution.value = await get('institution')
    if (version !== loadVersion) return
    if (section.value === 'profile') Object.assign(profile, await get('profile'), { document_no: '' })
    else if (section.value === 'finance') { const [report, catalog, stock] = await Promise.all([http.get('/api/finance', { params: filters }), get('vaccines'), get('batches')]); finance.value = report.data; vaccines.value = catalog; batches.value = stock }
    else if (section.value === 'resources') { vaccines.value = await get('vaccines'); staff.value = await get('staff') }
    else if (section.value !== 'institution') {
      const data = await get(section.value)
      if (version === loadVersion) rows.value = data
    }
  } finally { if (version === loadVersion) loading.value = false }
}
watch(() => route.params.section, () => { rows.value = []; load() }, { immediate: true })
const dialog = ref(false), dialogTitle = ref(''), fields = ref([]), form = reactive({}), formRef = ref(), note = ref('')
const isShiftForm = computed(() => fields.value.some(item => item.key === 'capacity') && fields.value.some(item => item.key === 'batch_id'))
const selectedShiftBatch = computed(() => isShiftForm.value ? batches.value.find(batch => String(batch.batch_id) === String(form.batch_id)) : null)
const shiftCapacityLimit = computed(() => selectedShiftBatch.value ? Math.max(0, Number(selectedShiftBatch.value.available_quantity)) : undefined)
function fieldRules(item) {
  const rules = [{ required: item.required, message: '请填写' + item.label, trigger: 'blur' }]
  if (isShiftForm.value && item.key === 'capacity') rules.push({
    validator: (_rule, value, callback) => {
      if (!selectedShiftBatch.value) return callback(new Error('请先选择疫苗批次'))
      if (!shiftCapacityLimit.value) return callback(new Error('该批次暂无可用库存，请更换批次'))
      if (!Number.isInteger(value) || value < 1 || value > shiftCapacityLimit.value) return callback(new Error(`预约容量须为1至${shiftCapacityLimit.value}人`))
      callback()
    }, trigger: ['blur', 'change'],
  })
  return rules
}
const institutionFormRef = ref()
const institutionRules = {
  name: [{ required: true, whitespace: true, message: '请输入机构名称', trigger: 'blur' }],
  address: [{ required: true, whitespace: true, message: '请输入固定接种地址', trigger: 'blur' }],
  phone: [
    { required: true, message: '请输入机构联系电话', trigger: 'blur' },
    { validator: (_rule, value, callback) => /^(?:1[3-9][0-9]{9}|0[1-9][0-9]{1,2}-?[1-9][0-9]{6,7}(?:-[0-9]{1,6})?)$/.test(String(value || '').trim()) ? callback() : callback(new Error('请输入11位手机号或带区号的座机号，分机用“-”连接')), trigger: 'blur' },
  ],
}
async function saveInstitution() {
  if (saving.value || !await institutionFormRef.value.validate().catch(() => false)) return
  saving.value = true
  try {
    await put('institution', { ...institution.value, phone: institution.value.phone.trim() })
    ElMessage.success('机构信息已更新')
    await load()
  } finally { saving.value = false }
}
let saveAction = null
// Forms describe user-facing fields; business actions remain explicit server commands.
const field = (key, label, type = 'text', extra = {}) => ({ key, label, type, required: true, ...extra })
async function open(title, schema, initial, action, message = '') {
  Object.keys(form).forEach(k => delete form[k]); Object.assign(form, initial)
  fields.value = schema; dialogTitle.value = title; saveAction = action; note.value = message; dialog.value = true
}
async function save() {
  if (!await formRef.value.validate().catch(() => false)) return
  saving.value = true
  try { await saveAction({ ...form }); dialog.value = false; ElMessage.success('已保存'); await load() } finally { saving.value = false }
}
const post = (url, data = {}) => http.post('/api/' + url, data)
const put = (url, data) => http.put('/api/' + url, data)
async function confirmed(message, action) { try { await ElMessageBox.confirm(message, '确认操作', { type: 'warning' }) } catch { return } await action(); ElMessage.success('操作成功'); await load() }
function options(list, id, name) { return list.map(r => ({ value: r[id], label: r[name] })) }
function enabled(row, resource) { return confirmed(`确认${row.enabled ? '停用' : '启用'}此记录？`, () => put(`${resource}/${row[resource === 'accounts' ? 'user_id' : resource === 'vaccines' ? 'vaccine_id' : 'staff_id']}/enabled`, { enabled: !row.enabled })) }
function createAccount() { open('创建内部账号', [field('username', '登录账号'), field('display_name', '姓名'), field('password', '初始密码（至少10位）', 'password'), field('role', '角色', 'select', { options: ['SCHEDULER', 'PURCHASER'].map(v => ({ value: v, label: labels[v] })) })], { role: 'SCHEDULER' }, data => post('accounts', data)) }
function createVaccine() { open('新增疫苗', [field('name', '疫苗名称'), field('specification', '规格（以剂计量）')], {}, data => post('vaccines', data)) }
function createStaff() { open('新增接种人员', [field('name', '姓名'), field('qualification_ref', '专业资格核验记录'), field('training_ref', '培训核验记录')], {}, data => post('staff', data)) }
async function createReceipt() {
  vaccines.value = await get('vaccines')
  open('确认到货入库', [
    field('vaccine_id', '疫苗', 'select', { options: options(vaccines.value.filter(x => x.enabled), 'vaccine_id', 'name') }),
    field('manufacturer', '生产企业'), field('license_holder', '上市许可持有人'), field('batch_no', '生产批号'), field('expiry_date', '失效日期', 'date'),
    field('service_category', '服务类别', 'select', { options: ['PROGRAM', 'NON_PROGRAM'].map(v => ({ value: v, label: labels[v] })) }),
    field('mode', '入库方式', 'select', { options: ['PURCHASE', 'ALLOCATION'].map(v => ({ value: v, label: labels[v] })) }),
    field('voucher_line', '收货凭据号＋明细行号'), field('quantity', '到货剂数', 'number'), field('packaging', '原包装数量与换算说明'),
    field('unit_price', '采购单价（元/剂）', 'decimal', { precision: 4 }), field('other_amount', '其他应付费用（元）', 'decimal'), field('other_basis', '其他费用依据', 'text', { required: false }),
    field('source_cdc', '合规供货疾控机构'), field('distributor', '配送单位'), field('acceptance_ref', '验收记录引用'), field('temperature_ref', '温度记录引用'), field('settlement_ref', '结算单/发票/调拨依据'), field('received_at', '实际到货时间', 'datetime'),
  ], { mode: 'PURCHASE', service_category: 'NON_PROGRAM', quantity: 1, unit_price: 0, other_amount: 0, received_at: localNow() }, data => post('receipts', data), '确认后同时生成库存和应付记录，不自动确认付款。相同收货凭据明细不重复入库。')
}
function configurePrice(row) { open('核实收费标准与依据', [field('vaccine_fee', '疫苗费（元）', 'decimal'), field('service_fee', '接种服务费（元）', 'decimal'), field('price_region', '适用地区'), field('price_basis', '收费或免费依据'), field('price_valid_from', '依据生效日期', 'date'), field('price_valid_to', '依据截止日期', 'date')], { ...row, vaccine_fee: row.vaccine_fee || 0, service_fee: row.service_fee || 0 }, data => put(`batches/${row.batch_id}/price`, data), '免疫规划两项费用均须为0。更新不会覆盖已发布班次的历史快照。') }
async function createShift(row) {
  const [people, stock] = await Promise.all([get('staff'), get('batches')]); staff.value = people; batches.value = stock
  open(row?.shift_id ? '编辑班次草稿' : '创建班次草稿', [field('staff_id', '实际接种人员', 'select', { options: options(people.filter(x => x.enabled), 'staff_id', 'name') }), field('batch_id', '疫苗批次', 'select', { options: stock.map(r => ({ value: r.batch_id, label: `${r.vaccine_name} · ${r.batch_no} · 可用${r.available_quantity}剂` })) }), field('starts_at', '开始时间', 'datetime', { hint: '按北京时间填写，开始时间必须晚于当前时间。' }), field('ends_at', '结束时间', 'datetime', { hint: '结束时间须晚于开始时间，起止日期须相同，不支持跨午夜。' }), field('capacity', '预约容量', 'number')], row?.shift_id ? { ...row, starts_at: time(row.starts_at).replace(' ', 'T'), ends_at: time(row.ends_at).replace(' ', 'T') } : { capacity: 20 }, data => row?.shift_id ? put('shifts/' + row.shift_id, data) : post('shifts', data), '发布时检查全场所时段冲突、收费依据和库存，并按班次容量预留。')
}
async function book(row) {
  const total = Number(row.vaccine_fee) + Number(row.service_fee), deposit = Math.round(total * 20) / 100
  await confirmed(`${row.vaccine_name}，${time(row.starts_at)}。疫苗费${money(row.vaccine_fee)}，服务费${money(row.service_fee)}，模拟预付款${money(deposit)}。依据：${row.price_basis}。${paymentTerms} 确认同意规则并预约？`, async () => {
    await post('appointments', { shift_id: row.shift_id, request_key: crypto.randomUUID(), accept_payment_policy: true, payment_policy: prepaymentPolicy })
    await router.push('/console/appointments')
  })
}
async function simulatedPay(row, deposit) {
  const amount = deposit ? row.prepayment_amount : row.balance_due
  await confirmed(`确认模拟支付${deposit ? '20%预付款' : '80%尾款'} ${money(amount)}？仅生成模拟流水，不会扣除真实资金。${deposit ? paymentTerms : ''}`, () => post(`appointments/${row.appointment_id}/${deposit ? 'prepay' : 'simulate-balance'}`, { request_key: crypto.randomUUID() }))
}
async function cancelAppointment(row) {
  const quote = await get(`appointments/${row.appointment_id}/cancellation-quote`)
  if (!quote.can_cancel) return ElMessage.warning('当前预约不能自助取消，请刷新状态')
  open('确认取消预约及退款结果', [field('reason', '取消原因')], { expected_retained: quote.retained }, data => post(`appointments/${row.appointment_id}/cancel`, data), `已付${money(quote.paid)}；本次退款${money(quote.refund)}，留存取消费${money(quote.retained)}。${quote.policy} 费用以服务器最终校验为准，跨过24小时分界后须重新确认。`)
}
function reasonAction(title, url) { open(title, [field('reason', '原因')], {}, data => post(url, data)) }
async function precheck(row) {
  staff.value = await get('staff')
  open('登记专业核查与知情告知', [field('professional_id', '确认专业人员', 'select', { options: options(staff.value.filter(x => x.enabled), 'staff_id', 'name') }), field('result', '专业核查结果', 'select', { options: [{ value: 'PASS', label: '通过' }, { value: 'FAIL', label: '未通过' }] }), field('precheck_ref', '核查记录引用'), field('consent_ref', '告知及同意书引用（通过时必填）', 'text', { required: false }), field('reason', '未通过原因', 'text', { required: false })], { professional_id: row.staff_id, result: 'PASS' }, data => post(`appointments/${row.appointment_id}/precheck`, data), '依据专业人员记录录入，系统不判断医学适宜性。已登记结果不能覆盖。')
}
function complete(row) { open('登记实际接种', [field('actual_time', '实际接种时间', 'datetime'), field('trace_code', '最小包装识别/追溯信息')], { actual_time: localNow(), staff_id: row.staff_id }, data => post(`appointments/${row.appointment_id}/complete`, data), '仅在已真实接种、收费单已收款或合法免费时登记。登记同时扣减1剂实物和1剂预留。') }
function observation(row) { open('登记留观结果', [field('observation_start', '留观开始时间', 'datetime'), field('observation_end', '留观结束时间', 'datetime'), field('observation_result', '留观结果记录'), field('abnormal_ref', '异常处理记录引用（如有）', 'text', { required: false })], { observation_start: time(row.actual_time).replace(' ', 'T'), observation_end: localNow() }, data => post(`records/${row.record_id}/observation`, data)) }
function funds(row, kind) {
  const refund = kind === 'refund', payment = kind === 'payment'
  const amount = payment ? row.payable : refund ? row.receivable : row.receivable
  open(payment ? '核实采购付款' : refund ? '核实未接种全额退款' : '核实线下全额收款', [field('amount', '实际金额（元）', 'decimal'), field('channel', '线下渠道'), field('source_system', '凭据来源系统/收银渠道'), field('voucher', '唯一凭据号＋明细行号'), field('occurred_at', '资金实际发生时间', 'datetime'), field('reason', refund ? '退款原因' : '备注', 'text', { required: refund })], { amount: Number(amount), occurred_at: localNow(), request_key: crypto.randomUUID() }, data => post(payment ? `receipts/${row.receipt_id}/payment` : `charges/${row.charge_id}/${refund ? 'refund' : 'collection'}`, data), '仅登记已核实的真实线下结果，本期只支持一次全额登记，不代替正式票据。')
}
function password() { open('修改本人密码', [field('old_password', '原密码', 'password'), field('password', '新密码（至少10位）', 'password')], {}, async data => { await post('auth/password', data); auth.logout(); router.push('/login') }) }
const summaryNames = { payable: '期间入库应付合计', purchase_payable: '期间有偿采购应付', allocation_other_payable: '期间调拨其他应付', paid: '期间采购实付', receivable: '期间最终应收', collected: '期间收款（含模拟）', refunded: '期间退款（含模拟）', net_collected: '期间净收（含模拟）', cancellation_fee: '期间留存取消费', no_show_fee: '期间留存爽约费', unpaid: '截至期末采购未付', allocation_quantity: '期间免费调拨（剂）', free_count: '期间免费单（张）' }
const tableColumns = {
  receipts: [['receipt_id', '入库单'], ['vaccine_name', '疫苗'], ['batch_no', '批号'], ['voucher_line', '收货凭据'], ['quantity', '剂数'], ['unit_price', '单价（元/剂）'], ['vaccine_amount', '疫苗金额'], ['other_amount', '其他费用'], ['payable', '应付合计'], ['paid', '已付'], ['source_cdc', '供货疾控机构'], ['settlement_ref', '结算依据'], ['received_at', '到货时间']],
  batches: [['batch_id', '批次'], ['vaccine_name', '疫苗'], ['batch_no', '生产批号'], ['manufacturer', '生产企业'], ['expiry_date', '失效日期'], ['service_category', '类别'], ['physical_quantity', '实物'], ['reserved_quantity', '预留'], ['available_quantity', '可用'], ['vaccine_fee', '疫苗费'], ['service_fee', '服务费'], ['price_basis', '收费/免费依据']],
  shifts: [['shift_id', '班次'], ['vaccine_name', '疫苗'], ['staff_name', '接种人员'], ['batch_no', '批号'], ['starts_at', '开始时间'], ['ends_at', '结束时间'], ['capacity', '容量'], ['remaining', '剩余名额'], ['status', '状态'], ['vaccine_fee', '疫苗费'], ['service_fee', '服务费'], ['price_basis', '收费/免费依据']],
  appointments: [['appointment_no', '预约编号'], ['resident_name', '居民'], ['vaccine_name', '疫苗'], ['starts_at', '班次开始'], ['staff_name', '接种人员'], ['status', '预约状态'], ['precheck_result', '核查'], ['charge_status', '费用状态'], ['receivable', '原接种费用'], ['final_receivable', '结算应收'], ['prepayment_amount', '20%预付款'], ['balance_due', '剩余待付'], ['collected', '累计收款'], ['refunded', '累计退款'], ['retained_amount', '留存费用'], ['retained_reason', '留存原因'], ['policy_snapshot', '预约付款规则'], ['cancel_reason', '原因'], ['observation_result', '留观结果']],
  accounts: [['username', '账号'], ['display_name', '姓名'], ['role', '角色'], ['enabled', '启用'], ['created_at', '创建时间']],
}
const displayCell = (row, key) => {
  if (key === 'final_receivable') return row[key] == null ? '未结算' : money(row[key])
  if (['prepayment_amount', 'balance_due', 'retained_amount'].includes(key)) return money(row[key] ?? 0)
  if (['vaccine_fee', 'service_fee', 'payable', 'paid', 'receivable', 'collected', 'refunded', 'vaccine_amount', 'other_amount', 'prepayment_amount', 'balance_due', 'retained_amount'].includes(key)) return money(row[key])
  if (key.endsWith('_at')) return time(row[key])
  if (key === 'enabled') return row[key] ? '启用' : '停用'
  return show(row[key])
}
</script>

<template>
  <div class="clinic-shell">
    <aside class="clinic-sidebar"><div class="clinic-brand"><b>＋</b><div>接种服务台<small>单机构服务管理</small></div></div><div class="role-label">{{ roleNames[auth.role] }}</div><nav><router-link v-for="item in nav" :key="item[0]" :to="'/console/' + item[0]" :class="{ active: section === item[0] }">{{ item[1] }}</router-link></nav><div class="sidebar-foot">预约 · 接种 · 库存</div></aside>
    <div class="clinic-body"><header class="clinic-header"><div><strong>{{ institution.name }}</strong><small>{{ institution.address }} · {{ institution.phone }}</small></div><div class="user-actions"><span>{{ auth.realName || auth.username }}</span><el-button text @click="password">修改密码</el-button><el-button text @click="auth.logout(); router.push('/login')">退出</el-button></div></header>
      <main class="clinic-main" v-loading="loading"><div class="page-heading"><div><p class="eyebrow">接种机构服务管理</p><h1>{{ title }}</h1></div><el-button @click="load">刷新数据</el-button></div>
        <template v-if="section === 'finance'">
          <el-form inline class="filter-bar"><el-form-item label="起始日期"><el-date-picker v-model="filters.from" value-format="YYYY-MM-DD" /></el-form-item><el-form-item label="截止日期"><el-date-picker v-model="filters.to" value-format="YYYY-MM-DD" /></el-form-item><el-form-item label="疫苗"><el-select v-model="filters.vaccine_id" placeholder="全部疫苗" clearable filterable style="width:170px" @change="filters.batch_id = ''"><el-option v-for="v in vaccines" :key="v.vaccine_id" :label="v.name" :value="v.vaccine_id" /></el-select></el-form-item><el-form-item label="批次"><el-select v-model="filters.batch_id" placeholder="全部批次" clearable filterable style="width:170px"><el-option v-for="b in batches.filter(x => !filters.vaccine_id || x.vaccine_id === filters.vaccine_id)" :key="b.batch_id" :label="b.batch_no" :value="b.batch_id" /></el-select></el-form-item><el-button type="primary" @click="load">查询</el-button></el-form>
          <div class="summary-grid"><div v-for="(name, key) in summaryNames" :key="key" class="summary-card"><span>{{ name }}</span><strong>{{ ['allocation_quantity', 'free_count'].includes(key) ? (finance.summary?.[key] || 0) : money(finance.summary?.[key] || 0) }}</strong></div></div>
          <p class="explanation">新预约采用模拟预付20%及模拟尾款80%，不会扣除真实资金；按发生日期统计收退款，留存费用不重复计入收款。历史线下登记保留原口径，未结事项显示当前待办。</p>
          <el-tabs>
            <el-tab-pane label="采购未付"><el-table :data="finance.unpaid || []"><el-table-column prop="receipt_id" label="入库单" /><el-table-column prop="vaccine_name" label="疫苗" /><el-table-column prop="voucher_line" label="收货凭据" /><el-table-column label="未付金额"><template #default="{ row }">{{ money(row.payable) }}</template></el-table-column><el-table-column label="操作"><template #default="{ row }"><el-button type="primary" @click="funds(row, 'payment')">登记全额付款</el-button></template></el-table-column></el-table></el-tab-pane>
            <el-tab-pane label="居民待收 / 待退"><el-table :data="finance.open_charges || []"><el-table-column prop="appointment_no" label="预约编号" /><el-table-column prop="charge_no" label="收费单" /><el-table-column label="状态"><template #default="{ row }">{{ show(row.status) }}</template></el-table-column><el-table-column label="金额"><template #default="{ row }">{{ money(row.receivable) }}</template></el-table-column><el-table-column prop="refund_reason" label="原因" /><el-table-column label="操作"><template #default="{ row }"><el-button v-if="row.status === 'REFUND_PENDING'" type="primary" @click="funds(row, 'refund')">登记全额退款</el-button></template></el-table-column></el-table></el-tab-pane>
            <el-tab-pane label="收付款明细"><el-table :data="finance.transactions || []"><el-table-column prop="money_id" label="流水号" /><el-table-column label="类型"><template #default="{ row }">{{ show(row.type) }}</template></el-table-column><el-table-column prop="vaccine_name" label="疫苗" /><el-table-column prop="batch_no" label="批号" /><el-table-column label="金额"><template #default="{ row }">{{ money(row.amount) }}</template></el-table-column><el-table-column label="支付性质"><template #default="{ row }">{{ row.simulated ? '模拟付款' : '原线下登记' }}</template></el-table-column><el-table-column prop="source_system" label="来源" /><el-table-column prop="voucher" label="凭据" /><el-table-column prop="original_money_id" label="原收款" /><el-table-column prop="actor_id" label="操作人ID" /><el-table-column label="发生时间" min-width="170"><template #default="{ row }">{{ time(row.occurred_at) }}</template></el-table-column></el-table></el-tab-pane>
            <el-tab-pane label="期间采购应付"><el-table :data="finance.receipts || []"><el-table-column prop="receipt_id" label="入库单" /><el-table-column prop="vaccine_name" label="疫苗" /><el-table-column prop="quantity" label="剂数" /><el-table-column prop="unit_price" label="单价" /><el-table-column prop="payable" label="应付" /><el-table-column prop="settlement_ref" label="结算凭据" /></el-table></el-tab-pane>
            <el-tab-pane label="期间接种应收"><el-table :data="finance.charges || []"><el-table-column prop="charge_no" label="收费单" /><el-table-column prop="appointment_no" label="预约" /><el-table-column prop="vaccine_fee" label="疫苗费" /><el-table-column prop="service_fee" label="服务费" /><el-table-column prop="receivable" label="原接种金额" /><el-table-column label="最终应收"><template #default="{ row }">{{ money(row.final_receivable ?? row.receivable) }}</template></el-table-column><el-table-column prop="retained_amount" label="留存费用" /><el-table-column label="收费状态"><template #default="{ row }">{{ show(row.status) }}</template></el-table-column><el-table-column label="接种状态"><template #default="{ row }">{{ show(row.vaccination_status) }}</template></el-table-column></el-table></el-tab-pane>
          </el-tabs>
        </template>
        <template v-else-if="section === 'profile'">
          <el-card class="settings-card"><p class="explanation">本人身份资料受保护保存。已有预约历史后，证件身份不可自助变更；保留原证件时号码留空。</p><el-form label-position="top" :model="profile"><el-form-item label="姓名"><el-input v-model="profile.name" maxlength="80" /></el-form-item><el-form-item label="联系电话"><el-input v-model="profile.phone" maxlength="30" /></el-form-item><el-form-item label="出生日期"><el-date-picker v-model="profile.birth_date" value-format="YYYY-MM-DD" /></el-form-item><el-form-item label="证件类型"><el-select v-model="profile.document_type"><el-option label="身份证" value="ID_CARD" /><el-option label="护照" value="PASSPORT" /><el-option label="其他证件" value="OTHER" /></el-select></el-form-item><el-form-item label="证件号码（留空则保留）"><el-input v-model="profile.document_no" placeholder="已保护保存" maxlength="80" /></el-form-item><el-button type="primary" :loading="saving" @click="saving = true; put('profile', profile).then(() => { ElMessage.success('资料已更新'); load() }).finally(() => saving = false)">保存本人资料</el-button></el-form></el-card>
        </template>
        <template v-else-if="section === 'institution'"><el-card class="settings-card"><el-form ref="institutionFormRef" :model="institution" :rules="institutionRules" label-position="top" @submit.prevent="saveInstitution"><el-form-item label="机构名称" prop="name"><el-input v-model="institution.name" maxlength="200" /></el-form-item><el-form-item label="固定接种地址" prop="address"><el-input v-model="institution.address" maxlength="200" /></el-form-item><el-form-item label="联系电话" prop="phone"><el-input v-model="institution.phone" type="tel" maxlength="25" placeholder="如13800000000或010-12345678" autocomplete="tel" /><p class="phone-hint">支持11位手机号、带区号的座机号；分机示例：010-12345678-123。</p></el-form-item><el-button type="primary" native-type="submit" :loading="saving">保存机构信息</el-button></el-form></el-card></template>
        <template v-else-if="section === 'resources'">
          <el-card><template #header><div class="card-heading"><h3>疫苗目录</h3><el-button type="primary" @click="createVaccine">新增疫苗</el-button></div></template><el-table :data="vaccines"><el-table-column prop="name" label="疫苗名称" /><el-table-column prop="specification" label="规格" /><el-table-column label="状态"><template #default="{ row }">{{ row.enabled ? '启用' : '停用' }}</template></el-table-column><el-table-column label="操作"><template #default="{ row }"><el-button class="state-toggle" :type="row.enabled ? 'danger' : 'success'" size="small" @click="enabled(row, 'vaccines')">{{ row.enabled ? '停用' : '启用' }}</el-button></template></el-table-column></el-table></el-card>
          <el-card class="spaced"><template #header><div class="card-heading"><h3>接种人员资源</h3><el-button type="primary" @click="createStaff">新增人员</el-button></div></template><el-table :data="staff"><el-table-column prop="name" label="姓名" /><el-table-column prop="qualification_ref" label="资格核验引用" /><el-table-column prop="training_ref" label="培训核验引用" /><el-table-column label="状态"><template #default="{ row }">{{ row.enabled ? '启用' : '停用' }}</template></el-table-column><el-table-column label="操作"><template #default="{ row }"><el-button class="state-toggle" :type="row.enabled ? 'danger' : 'success'" size="small" @click="enabled(row, 'staff')">{{ row.enabled ? '停用' : '启用' }}</el-button></template></el-table-column></el-table></el-card>
        </template>
        <template v-else>
          <div class="table-toolbar"><p class="explanation">{{ section === 'batches' ? '实物与预留分别展示；失效批次可用量为0。' : section === 'shifts' ? '发布时预留，预约时占名额，实际接种才消耗库存。' : section === 'receipts' ? '入库确认与采购付款分别登记，历史单据保留。' : section === 'appointments' ? '新预约先模拟预付20%；提前不足24小时取消或爽约不退预付款。旧预约保留原规则，付款不代表已接种。' : '每个账号仅配置一个角色。' }}</p><el-button v-if="section === 'receipts' && auth.role === 'PURCHASER'" type="primary" @click="createReceipt">登记到货</el-button><el-button v-if="section === 'shifts' && isScheduler" type="primary" @click="createShift">创建班次</el-button><el-button v-if="section === 'accounts'" type="primary" @click="createAccount">创建内部账号</el-button></div>
          <el-table :data="rows" stripe border :empty-text="loading ? '加载中' : '暂无记录'">
            <el-table-column v-for="[key, name] in (tableColumns[section] || [])" :key="key" :label="name" :min-width="key.endsWith('_at') || key.endsWith('_no') ? 175 : 110" show-overflow-tooltip><template #default="{ row }"><el-tag v-if="['status', 'charge_status'].includes(key)" :type="['COMPLETED', 'PAID', 'FREE', 'PREPAID'].includes(row[key]) ? 'success' : ['REFUND_PENDING', 'NOT_VACCINATED', 'RETAINED'].includes(row[key]) ? 'warning' : 'info'">{{ show(row[key]) }}</el-tag><span v-else>{{ displayCell(row, key) }}</span></template></el-table-column>
            <el-table-column label="操作" fixed="right" :width="section === 'appointments' && isScheduler ? 265 : 220"><template #default="{ row }"><div class="row-actions">
              <span v-if="section === 'accounts' && row.role === 'SUPER_ADMIN'" class="muted">系统唯一账号</span><el-button v-if="section === 'accounts' && row.role !== 'SUPER_ADMIN'" class="state-toggle" :type="row.enabled ? 'danger' : 'success'" size="small" @click="enabled(row, 'accounts')">{{ row.enabled ? '停用' : '启用' }}</el-button>
              <el-button v-if="section === 'batches' && isSuper" type="primary" @click="configurePrice(row)">配置收费依据</el-button>
              <el-button v-if="section === 'receipts' && isSuper && Number(row.paid) === 0 && Number(row.payable) > 0" type="primary" @click="funds(row, 'payment')">登记付款</el-button>
              <template v-if="section === 'shifts'">
                <el-button v-if="isResident" type="primary" :disabled="row.remaining <= 0" @click="book(row)">{{ row.remaining > 0 ? '本人预约' : '已约满' }}</el-button>
                <template v-if="isScheduler"><el-button v-if="row.status === 'DRAFT'" type="primary" @click="createShift(row)">编辑草稿</el-button><el-button v-if="row.status === 'DRAFT'" type="primary" @click="confirmed('确认发布并按容量预留库存？', () => post(`shifts/${row.shift_id}/publish`))">发布</el-button><el-button v-if="row.status === 'DRAFT'" type="danger" @click="confirmed('确认删除此草稿？', () => http.delete(`/api/shifts/${row.shift_id}`))">删除草稿</el-button><el-button v-if="row.status === 'PUBLISHED' && new Date(row.starts_at) > new Date()" type="danger" @click="reasonAction('取消班次', `shifts/${row.shift_id}/cancel`)">取消班次</el-button><el-button v-if="row.status === 'PUBLISHED' && new Date(row.ends_at) <= new Date()" type="primary" @click="confirmed('已核对全部实际服务与留观登记？确认后未到场记录转为爽约，并释放剩余预留。', () => post(`shifts/${row.shift_id}/end`, { service_checked: true }))">确认结束</el-button></template>
              </template>
              <template v-if="section === 'appointments'">
                <el-button v-if="isResident && row.status === 'BOOKED' && row.charge_status === 'PREPAY_PENDING' && new Date(row.starts_at) > new Date()" type="primary" @click="simulatedPay(row, true)">模拟支付预付款</el-button>
                <el-button v-if="(isResident || isScheduler) && row.status === 'BOOKED' && row.charge_status === 'PREPAID' && row.precheck_result === 'PASS'" type="primary" @click="simulatedPay(row, false)">模拟支付尾款</el-button>
                <el-button v-if="isResident && row.status === 'BOOKED' && new Date(row.starts_at) > new Date()" type="danger" @click="cancelAppointment(row)">取消预约</el-button>
                <template v-if="isScheduler && row.status === 'BOOKED' && new Date(row.starts_at) <= new Date() && row.shift_status === 'PUBLISHED'">
                  <el-button v-if="!row.precheck_result && row.charge_status !== 'PREPAY_PENDING'" type="primary" @click="precheck(row)">专业核查</el-button><el-button v-if="row.precheck_result === 'PASS' && !row.charge_id" type="primary" @click="confirmed('按班次价格快照生成收费单？', () => post(`appointments/${row.appointment_id}/charge`))">生成收费单</el-button><el-button v-if="row.charge_status === 'PENDING'" type="primary" @click="funds(row, 'collection')">登记实收</el-button><el-button v-if="['PAID', 'FREE'].includes(row.charge_status)" type="primary" @click="complete(row)">登记实际接种</el-button><el-button type="warning" @click="reasonAction('登记现场未接种', `appointments/${row.appointment_id}/not-vaccinated`)">现场未接种</el-button>
                </template><el-button v-if="isScheduler && row.record_id && !row.observation_end" type="primary" @click="observation(row)">留观结果</el-button><el-button v-if="isSuper && row.charge_status === 'REFUND_PENDING'" type="primary" @click="funds(row, 'refund')">登记退款</el-button>
              </template>
            </div></template></el-table-column>
          </el-table>
        </template>
      </main><footer class="clinic-footer">{{ institution.name }} · {{ roleNames[auth.role] }}</footer>
    </div>
    <el-dialog v-model="dialog" :title="dialogTitle" width="min(780px, 94vw)" destroy-on-close :close-on-click-modal="!saving"><p v-if="note" class="dialog-note">{{ note }}</p><el-form ref="formRef" :model="form" label-position="top" class="dialog-grid" @submit.prevent="save"><el-form-item v-for="item in fields" :key="item.key" :label="item.label" :prop="item.key" :rules="fieldRules(item)">
      <el-select v-if="item.type === 'select'" v-model="form[item.key]" filterable><el-option v-for="opt in item.options" :key="opt.value" :label="opt.label" :value="opt.value" /></el-select>
      <el-date-picker v-else-if="['date', 'datetime'].includes(item.type)" v-model="form[item.key]" :type="item.type" :format="item.type === 'date' ? 'YYYY-MM-DD' : 'YYYY-MM-DD HH:mm:ss'" :value-format="item.type === 'date' ? 'YYYY-MM-DD' : 'YYYY-MM-DDTHH:mm:ss'" />
      <el-input-number v-else-if="['number', 'decimal'].includes(item.type)" v-model="form[item.key]" :precision="item.type === 'number' ? 0 : (item.precision || 2)" :min="isShiftForm && item.key === 'capacity' && shiftCapacityLimit === 0 ? 0 : item.type === 'number' ? 1 : 0" :max="isShiftForm && item.key === 'capacity' ? (shiftCapacityLimit ?? 10000000) : item.type === 'number' ? 10000000 : 9999999999" :disabled="isShiftForm && item.key === 'capacity' && (!selectedShiftBatch || shiftCapacityLimit === 0)" :controls="false" />
      <el-input v-else v-model="form[item.key]" :type="item.type === 'password' ? 'password' : 'text'" :show-password="item.type === 'password'" :maxlength="item.type === 'password' ? 72 : 500" />
      <div v-if="isShiftForm && item.key === 'batch_id' && selectedShiftBatch" class="batch-availability" role="status"><span>当前可用 <strong>{{ shiftCapacityLimit }}</strong> 剂</span><span>本班次容量上限 <strong>{{ shiftCapacityLimit }}</strong> 人</span><small>实物 {{ selectedShiftBatch.physical_quantity }} 剂 · 已预留 {{ selectedShiftBatch.reserved_quantity }} 剂</small></div>
      <p v-if="isShiftForm && item.key === 'capacity'" class="field-hint">{{ selectedShiftBatch ? (shiftCapacityLimit > 0 ? `最多${shiftCapacityLimit}人，每人1剂；库存以发布时校验为准。` : '该批次暂无可用库存，请更换批次。') : '请先选择疫苗批次，容量上限将随可用库存显示。' }}</p>
      <p v-if="item.hint" class="field-hint">{{ item.hint }}</p>
    </el-form-item></el-form><template #footer><el-button :disabled="saving" @click="dialog = false">返回</el-button><el-button type="primary" :loading="saving" @click="save">确认保存</el-button></template></el-dialog>
  </div>
</template>
<style scoped>
.clinic-shell{display:flex;min-height:100vh;background:#f4f7f7}.clinic-sidebar{width:224px;background:#163f39;color:white;flex-shrink:0;position:fixed;inset:0 auto 0 0;display:flex;flex-direction:column;padding:30px 18px}.clinic-brand{display:flex;gap:12px;font-size:19px;align-items:center;padding:0 9px 25px}.clinic-brand b{font-size:34px;color:#b7d4a8}.clinic-brand small{display:block;font-size:11px;letter-spacing:.14em;color:#b1c9bf;margin-top:7px}.role-label{padding:15px 14px;font-size:12px;color:#a7c2b5;border-top:1px solid #ffffff20}nav{display:grid;gap:6px}nav a{padding:13px 15px;border-radius:7px;color:#cee0d7;text-decoration:none}nav a.active{background:#e5efdf;color:#173f39;font-weight:600}nav a:hover{background:#ffffff15}nav a.active:hover{background:#e5efdf}.sidebar-foot{margin-top:auto;padding:15px;color:#99b3a8;font-size:12px}.clinic-body{margin-left:224px;min-width:0;flex:1}.clinic-header{background:#fff;border-bottom:1px solid #e0e7e3;min-height:80px;padding:20px 34px;display:flex;justify-content:space-between;align-items:center;gap:15px}.clinic-header small{display:block;color:#73818a;font-size:12px;margin-top:7px}.user-actions{display:flex;align-items:center;gap:5px;white-space:nowrap}.clinic-main{padding:32px;min-height:calc(100vh - 130px)}.page-heading{display:flex;justify-content:space-between;align-items:center;margin-bottom:26px}h1{font-size:28px;font-weight:600;line-height:1.5}.eyebrow{font-size:11px;color:#7a8b80;letter-spacing:.12em;margin-bottom:6px}.filter-bar{background:white;padding:20px 20px 0;border:1px solid #e2e8e4;border-radius:9px;margin-bottom:20px}.filter-bar .el-input{width:110px}.filter-bar :deep(.el-date-editor){width:150px}.summary-grid{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:14px}.summary-card{border:1px solid #dfe7e2;background:white;border-radius:8px;padding:20px}.summary-card span{font-size:12px;color:#6e7d76}.summary-card strong{display:block;font-size:27px;font-weight:600;margin-top:10px;font-variant-numeric:tabular-nums;color:#235847}.explanation{color:#708077;font-size:13px;line-height:1.8;margin:14px 0 20px}.table-toolbar,.card-heading{display:flex;justify-content:space-between;gap:18px;align-items:center}.settings-card{max-width:620px}.phone-hint{font-size:12px;color:#73818a;line-height:1.7;margin-top:7px}.spaced{margin-top:24px}.dialog-grid{display:grid;grid-template-columns:1fr 1fr;gap:0 22px}.dialog-grid :deep(.el-select),.dialog-grid :deep(.el-input-number),.dialog-grid :deep(.el-date-editor){width:100%}.dialog-note{margin-bottom:22px;padding:14px;background:#f3f7f3;color:#536d5b;line-height:1.8}.row-actions{display:flex;flex-wrap:wrap;gap:6px}.row-actions .el-button{margin:0}.clinic-footer{text-align:center;color:#849087;padding:18px;font-size:12px}.el-tabs{margin-top:20px;background:white;padding:0 18px 18px;border-radius:8px}@media(max-width:950px){.clinic-sidebar{width:180px}.clinic-body{margin-left:180px}.clinic-main{padding:20px}.clinic-header{padding:16px}.clinic-header small{max-width:260px}.summary-grid{grid-template-columns:repeat(2,minmax(0,1fr))}}@media(max-width:640px){.clinic-shell{display:block}.clinic-sidebar{position:static;width:100%;padding:16px}.clinic-brand{padding-bottom:12px}.role-label,.sidebar-foot{display:none}nav{display:flex;overflow:auto}nav a{white-space:nowrap;padding:9px}.clinic-body{margin-left:0}.clinic-header{flex-wrap:wrap}.clinic-main{padding:16px}.dialog-grid{grid-template-columns:1fr}.summary-card{padding:14px}.summary-card strong{font-size:22px}.table-toolbar{flex-wrap:wrap}}
.state-toggle.el-button{border:0;box-shadow:none;min-width:64px;font-weight:600}
.field-hint{width:100%;margin-top:7px;font-size:12px;line-height:1.7;color:#73818a}.batch-availability{display:flex;flex-wrap:wrap;gap:4px 16px;width:100%;margin-top:9px;padding:10px 12px;border-radius:6px;background:#edf5f0;color:#32664e;font-size:12px;line-height:1.7}.batch-availability strong{font-size:16px}.batch-availability small{width:100%;color:#6b8173}
.clinic-main :deep(.el-table .el-button){border:0;box-shadow:none;min-width:64px;font-weight:600}.clinic-main :deep(.el-table .el-button--warning){--el-button-bg-color:#946313;--el-button-border-color:#946313;--el-button-hover-bg-color:#7b5210;--el-button-hover-border-color:#7b5210;--el-button-active-bg-color:#68450d}
</style>
