<script setup>
import { computed, onMounted, onUnmounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import http from '../api/http'
import RoomManagement from './RoomManagement.vue'
import VaccineCatalogue from './VaccineCatalogue.vue'
import { useAuthStore } from '../stores/auth'
import { roleHome } from '../router'
import { useDemoClockStore, businessMillis } from '../stores/demoClock'
const clock = useDemoClockStore()
const route = useRoute(), router = useRouter(), auth = useAuthStore()
const roleNames = { SUPER_ADMIN: '超级管理员', SCHEDULER: '机构排班人员', PURCHASER: '机构采购人员', RESIDENT: '居民', STAFF_MANAGER: '护士信息管理员', NURSE: '接种护士' }
const menus = {
  SUPER_ADMIN: [['finance', '金额与结算'], ['accounts', '内部账号'], ['resources', '基础资料'], ['batches', '批次与收费标准'], ['receipts', '采购入库明细'], ['appointments', '服务记录'], ['institution', '机构信息'], ['rooms', '接种室管理'], ['clock', '演示时间控制台']],
  SCHEDULER: [['shifts', '班次与排班'], ['appointments', '现场服务'], ['batches', '批次库存']],
  PURCHASER: [['receipts', '采购入库'], ['batches', '批次库存']],
  STAFF_MANAGER: [['nurses', '护士资料与账号']],
  NURSE: [['nurse-profile', '我的护士主页'], ['shifts', '我的排班'], ['appointments', '接种工作台']],
  RESIDENT: [['vaccine-catalogue', '疫苗查询'], ['shifts', '可约班次'], ['appointments', '我的预约与费用'], ['profile', '本人资料']],
}
const nav = computed(() => menus[auth.role] || []), section = computed(() => route.params.section)
const title = computed(() => nav.value.find(x => x[0] === section.value)?.[1] || '')
const institution = ref({}), rows = ref([]), vaccines = ref([]), staff = ref([]), batches = ref([]), profile = reactive({}), finance = ref({}), loading = ref(false), saving = ref(false)
const roomPage = ref(), cataloguePage = ref(), roomChoices = ref([]), listFilters = reactive({ q: '', room_id: '', from: '', to: '', status: '' })
const today = clock.today
const filters = reactive({ from: today.slice(0, 7) + '-01', to: today, vaccine_id: '', batch_id: '' })
const labels = {
  DRAFT: '草稿', PUBLISHED: '已发布', CANCELLED: '已取消', ENDED: '已结束', BOOKED: '已预约', COMPLETED: '已接种', RESIDENT_CANCELLED: '居民取消', INSTITUTION_CANCELLED: '机构取消', NOT_VACCINATED: '现场未接种', NO_SHOW: '爽约', PAYMENT_EXPIRED: '支付超时已失效',
  PREPAY_PENDING: '待模拟预付', PREPAID: '已预付，待尾款', RETAINED: '预付款已留存', PREPAYMENT: '模拟预付款', PREPAY_REFUND: '模拟预付款退款', PENDING: '待收款', PAID: '已收款', FREE: '免费', VOID: '已作废', REFUND_PENDING: '待退款', REFUNDED: '已退款', PROGRAM: '免疫规划', NON_PROGRAM: '非免疫规划', PURCHASE: '有偿采购', ALLOCATION: '免费调拨', PURCHASE_PAYMENT: '采购付款', COLLECTION: '接种收款', REFUND: '接种退款', SUPER_ADMIN: '超级管理员', SCHEDULER: '排班人员', PURCHASER: '采购人员', RESIDENT: '居民', PASS: '通过', FAIL: '未通过',
}
const show = value => value == null || value === '' ? '—' : (labels[value] ?? value)
const money = value => value == null ? '待配置' : '¥' + Number(value).toFixed(2)
const time = value => value ? String(value).replace('T', ' ').slice(0, 19) : '—'
const localNow = () => clock.nowText
const isFuture = value => businessMillis(value) > clock.nowMillis
const isSuper = computed(() => auth.role === 'SUPER_ADMIN'), isScheduler = computed(() => auth.role === 'SCHEDULER'), isResident = computed(() => auth.role === 'RESIDENT')
const isNurse = computed(() => auth.role === 'NURSE'), isStaffManager = computed(() => auth.role === 'STAFF_MANAGER')
const nurseSummary = computed(() => ({ booked: rows.value.filter(a => a.status === 'BOOKED').length, completed: rows.value.filter(a => a.status === 'COMPLETED').length, observing: rows.value.filter(a => a.record_id && !a.observation_end).length }))
const prepaymentPolicy = 'SIMULATED_20PCT_24H_V1'
const paymentTerms = '模拟付款：预约须在所示截止时间内支付20%预付款，最长15分钟，超时自动失效并归还名额；核查通过后付80%尾款。提前至少24小时取消全退；不足24小时取消或爽约不退预付款。机构取消或现场未接种全退，免费预约不收款。'
async function get(path) { return (await http.get('/api/' + path)).data }
let loadVersion = 0
let hasLoaded = false
async function load() {
  if (!nav.value.some(x => x[0] === section.value)) { router.replace(roleHome[auth.role]); return }
  if (!clock.ready) await clock.sync()
  if (!hasLoaded) { filters.from = clock.today.slice(0, 7) + '-01'; filters.to = clock.today }
  const version = ++loadVersion
  loading.value = true
  try {
    institution.value = await get('institution')
    if (version !== loadVersion) return
    if (section.value === 'rooms') await roomPage.value?.reload()
    else if (section.value === 'vaccine-catalogue') await cataloguePage.value?.reload()
    else if (section.value === 'profile') Object.assign(profile, await get('profile'), { document_no: '' })
    else if (section.value === 'nurses') staff.value = await get('staff')
    else if (section.value === 'nurse-profile') { Object.assign(profile, await get('nurse-profile')); rows.value = await get('appointments') }
    else if (section.value === 'clock') {
      clockShifts.value = await get('shifts'); clockAppointments.value = await get('appointments')
      clockForm.time = clock.nowText; clockForm.mode = clock.mode === 'RUNNING' ? 'RUNNING' : 'FROZEN'
      if (!selectedClockShift.value && clockShifts.value.length) selectedClockShift.value = (clockShifts.value.find(s => s.status === 'PUBLISHED') || clockShifts.value[0]).shift_id
    }
    else if (section.value === 'finance') { const [report, catalog, stock] = await Promise.all([http.get('/api/finance', { params: filters }), get('vaccines'), get('batches')]); finance.value = report.data; vaccines.value = catalog; batches.value = stock }
    else if (section.value === 'resources') { vaccines.value = await get('vaccines'); staff.value = await get('staff') }
    else if (section.value !== 'institution') {
      const data = (await http.get('/api/' + section.value, { params: ['shifts', 'appointments'].includes(section.value) ? listFilters : {} })).data
      if (['shifts', 'appointments'].includes(section.value)) {
        if (isSuper.value || isScheduler.value) roomChoices.value = await get('rooms')
        else if (isResident.value) roomChoices.value = (await http.get('/api/resident/vaccines', { params: { page_size: 1 } })).data.rooms
        else roomChoices.value = [...new Map((await get('shifts')).map(s => [s.room_id, { room_id: s.room_id, name: s.room_name }])).values()]
      }
      if (version === loadVersion) rows.value = data
    }
  } finally { if (version === loadVersion) loading.value = false; hasLoaded = true }
}
watch(() => route.params.section, () => { rows.value = []; Object.assign(listFilters, { q: '', room_id: '', from: '', to: '', status: '' }); load() }, { immediate: true })
watch(() => [clock.instance_id, clock.revision], () => {
  if (hasLoaded) { filters.from = clock.today.slice(0, 7) + '-01'; filters.to = clock.today; load() }
})
const clockBusy = ref(false), clockForm = reactive({ time: '', mode: 'FROZEN' }), clockShifts = ref([]), clockAppointments = ref([]), selectedClockShift = ref('')
const clockModeName = computed(() => ({ REAL: '真实时间', FROZEN: '演示时间 · 已暂停', RUNNING: '演示时间 · 运行中' })[clock.mode])
const targetClockShift = computed(() => clockShifts.value.find(s => s.shift_id === selectedClockShift.value))
const lastObservationStart = computed(() => clockAppointments.value.filter(a => a.shift_id === selectedClockShift.value && a.actual_time).map(a => a.observation_start || a.actual_time).sort((a, b) => businessMillis(b) - businessMillis(a))[0])
async function changeClock(action, values = {}) {
  if (clockBusy.value) return
  if (action === 'SET' && !values.time) return ElMessage.warning('请选择要跳转的时间')
  if (action === 'RESET') { try { await ElMessageBox.confirm('恢复服务器真实时间？已保存的预约、付款及库存记录会保留。', '恢复真实时间', { type: 'warning' }) } catch { return } }
  clockBusy.value = true
  try { const { data } = await http.put('/api/demo-clock/control', { action, ...values }); clock.apply(data); if (data.expiry_pending) ElMessage.warning('时间已更新，部分过期预约待后台重试'); else ElMessage.success('业务时间已更新') }
  finally { clockBusy.value = false }
}
function jumpClock(value, seconds = 0) { return changeClock('SET', { mode: 'FROZEN', time: new Date(businessMillis(value) + seconds * 1000).toISOString().slice(0, 19) }) }
const dialog = ref(false), dialogTitle = ref(''), fields = ref([]), form = reactive({}), formRef = ref(), note = ref('')
const isShiftForm = computed(() => fields.value.some(item => item.key === 'capacity') && fields.value.some(item => item.key === 'batch_id'))
const selectedShiftBatch = computed(() => isShiftForm.value ? batches.value.find(batch => String(batch.batch_id) === String(form.batch_id)) : null)
const selectedShiftRoom = computed(() => isShiftForm.value ? roomChoices.value.find(room => String(room.room_id) === String(form.room_id)) : null)
const shiftCapacityLimit = computed(() => selectedShiftBatch.value && selectedShiftRoom.value?.max_shift_capacity ? Math.min(Math.max(0, Number(selectedShiftBatch.value.available_quantity)), Number(selectedShiftRoom.value.max_shift_capacity)) : undefined)
async function roomAvailability() {
  if (!isShiftForm.value || !form.starts_at || !form.ends_at || businessMillis(form.starts_at) <= clock.nowMillis || businessMillis(form.ends_at) <= businessMillis(form.starts_at)) return
  roomChoices.value = (await http.get('/api/rooms/availability', { params: { starts_at: form.starts_at, ends_at: form.ends_at, ...(form.shift_id ? { exclude_shift_id: form.shift_id } : {}) } })).data
}
function fieldRules(item) {
  const rules = [{ required: item.required, message: '请填写' + item.label, trigger: 'blur' }]
  if (isShiftForm.value && item.key === 'capacity') rules.push({
    validator: (_rule, value, callback) => {
      if (!selectedShiftRoom.value?.max_shift_capacity) return callback(new Error('请先选择已核实容量的接种室'))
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
let refreshTimer
onMounted(() => { refreshTimer = setInterval(() => { if (['shifts', 'appointments'].includes(section.value) && !loading.value && !dialog.value && !saving.value && document.visibilityState === 'visible') load() }, 5000) })
onUnmounted(() => clearInterval(refreshTimer))
const post = (url, data = {}) => http.post('/api/' + url, data)
const put = (url, data) => http.put('/api/' + url, data)
async function confirmed(message, action) { try { await ElMessageBox.confirm(message, '确认操作', { type: 'warning' }) } catch { return } await action(); ElMessage.success('操作成功'); await load() }
function options(list, id, name) { return list.map(r => ({ value: r[id], label: r[name] })) }
function enabled(row, resource) { return confirmed(`确认${row.enabled ? '停用' : '启用'}此记录？`, () => put(`${resource}/${row[resource === 'accounts' ? 'user_id' : resource === 'vaccines' ? 'vaccine_id' : 'staff_id']}/enabled`, { enabled: !row.enabled })) }
function createAccount() { open('创建内部账号', [field('username', '登录账号'), field('display_name', '姓名'), field('password', '初始密码（至少10位）', 'password'), field('role', '角色', 'select', { options: ['SCHEDULER', 'PURCHASER', 'STAFF_MANAGER'].map(v => ({ value: v, label: roleNames[v] })) })], { role: 'SCHEDULER' }, data => post('accounts', data), '护士信息管理员负责录入护士资料并注册护士账号。') }
function createVaccine() { open('新增疫苗', [field('name', '疫苗名称'), field('specification', '规格（以剂计量）')], {}, data => post('vaccines', data)) }
function createStaff(row) {
  const edit = !!row?.staff_id
  open(edit ? '编辑护士资料' : '录入护士并注册账号', [field('name', '护士姓名'), field('phone', '联系电话（11位手机号）'), field('qualification_ref', '专业资格核验记录'), field('training_ref', '培训核验记录'), ...(!edit ? [field('username', '护士登录账号'), field('password', '初始密码（至少10位）', 'password')] : [])], edit ? { ...row } : {}, data => edit ? put(`staff/${row.staff_id}`, data) : post('staff', data), '资料与护士账号关联保存。资格、培训由信息管理员核验维护；护士仅处理本人排班。')
}
function bindNurseAccount(row) { open('为已有护士注册账号', [field('username', '护士登录账号'), field('password', '初始密码（至少10位）', 'password'), field('phone', '联系电话（11位手机号）')], { phone: row.phone || '' }, data => post(`staff/${row.staff_id}/account`, data), `${row.name}：绑定原人员档案，保留班次和历史接种引用。`) }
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
  const [people, stock, rooms] = await Promise.all([get('staff'), get('batches'), get('rooms')]); staff.value = people; batches.value = stock; roomChoices.value = rooms
  open(row?.shift_id ? '编辑班次草稿' : '创建班次草稿', [field('room_id', '接种室', 'select', { options: [] }), field('staff_id', '实际接种护士', 'select', { options: options(people.filter(x => x.enabled && x.user_id && x.account_enabled), 'staff_id', 'name') }), field('batch_id', '疫苗批次', 'select', { options: stock.map(r => ({ value: r.batch_id, label: `${r.vaccine_name} · ${r.batch_no} · 可用${r.available_quantity}剂` })) }), field('starts_at', '开始时间', 'datetime', { hint: '按北京时间填写，开始时间必须晚于系统当前时间。' }), field('ends_at', '结束时间', 'datetime', { hint: '结束时间须晚于开始时间，起止日期须相同，不支持跨午夜。' }), field('capacity', '预约容量', 'number')], row?.shift_id ? { ...row, starts_at: time(row.starts_at).replace(' ', 'T'), ends_at: time(row.ends_at).replace(' ', 'T') } : { capacity: 20 }, data => row?.shift_id ? put('shifts/' + row.shift_id, data) : post('shifts', data), '仅可选择已注册并启用账号的护士；发布时分别检查同室、同护士冲突、收费依据和共享库存，并按班次容量预留。')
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
function complete(row) { open('登记实际接种', [field('actual_time', '实际接种时间', 'datetime'), field('vaccination_site', '实际接种部位'), field('administration_route', '实际接种途径'), field('dose_description', '实际剂量及单位'), field('trace_code', '最小包装识别/追溯信息'), field('vaccination_notes', '接种过程记录及备注', 'text', { required: false })], { actual_time: localNow(), staff_id: row.staff_id }, data => post(`appointments/${row.appointment_id}/complete`, data), `${row.resident_name} · ${row.vaccine_name} · ${row.batch_no}。护士身份取自本人登录账号；按实际情况填写部位、途径和剂量，系统不提供医学推荐。登记同时扣减1剂实物和1剂预留，保存后不可重复扣减或覆盖。`) }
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
  shifts: [['shift_id', '班次'], ['vaccine_name', '疫苗'], ['staff_name', '接种人员'], ['batch_no', '批号'], ['room_name', '接种室'], ['room_location', '院内位置'], ['starts_at', '开始时间'], ['ends_at', '结束时间'], ['capacity', '容量'], ['remaining', '剩余名额'], ['status', '状态'], ['vaccine_fee', '疫苗费'], ['service_fee', '服务费'], ['price_basis', '收费/免费依据']],
  appointments: [['appointment_no', '预约编号'], ['resident_name', '居民'], ['vaccine_name', '疫苗'], ['starts_at', '班次开始'], ['room_name', '接种室'], ['room_location', '院内位置'], ['payment_deadline', '预付款截止'], ['staff_name', '接种人员'], ['status', '预约状态'], ['precheck_result', '核查'], ['charge_status', '费用状态'], ['receivable', '原接种费用'], ['final_receivable', '结算应收'], ['prepayment_amount', '20%预付款'], ['balance_due', '剩余待付'], ['collected', '累计收款'], ['refunded', '累计退款'], ['retained_amount', '留存费用'], ['retained_reason', '留存原因'], ['policy_snapshot', '预约付款规则'], ['cancel_reason', '原因']],
  accounts: [['username', '账号'], ['display_name', '姓名'], ['role', '角色'], ['enabled', '启用'], ['created_at', '创建时间']],
}
const displayCell = (row, key) => {
  if (key === 'final_receivable') return row[key] == null ? '未结算' : money(row[key])
  if (['prepayment_amount', 'balance_due', 'retained_amount'].includes(key)) return money(row[key] ?? 0)
  if (['vaccine_fee', 'service_fee', 'payable', 'paid', 'receivable', 'collected', 'refunded', 'vaccine_amount', 'other_amount', 'prepayment_amount', 'balance_due', 'retained_amount'].includes(key)) return money(row[key])
  if (key === 'payment_deadline' || key.endsWith('_at') || ['actual_time', 'observation_start', 'observation_end'].includes(key)) return time(row[key])
  if (key === 'role') return roleNames[row[key]] || show(row[key])
  if (key === 'enabled') return row[key] ? '启用' : '停用'
  return show(row[key])
}
const clinicalColumns = [['actual_time', '实际接种时间'], ['vaccination_site', '接种部位'], ['administration_route', '接种途径'], ['dose_description', '实际剂量'], ['trace_code', '追溯信息'], ['vaccination_notes', '接种备注'], ['observation_start', '留观开始'], ['observation_end', '留观结束'], ['observation_result', '留观结果'], ['abnormal_ref', '异常处理引用']]
const visibleColumns = computed(() => section.value === 'appointments' ? [...(isNurse.value ? tableColumns.appointments.filter(([key]) => ['appointment_no', 'resident_name', 'vaccine_name', 'starts_at', 'room_name', 'room_location', 'status', 'precheck_result', 'charge_status'].includes(key)) : tableColumns.appointments), ...clinicalColumns] : (tableColumns[section.value] || []))
const recordDetail = ref(null)
</script>

<template>
  <div class="clinic-shell">
    <aside class="clinic-sidebar"><div class="clinic-brand"><b>＋</b><div>接种服务台<small>单机构服务管理</small></div></div><div class="role-label">{{ roleNames[auth.role] }}</div><nav><router-link v-for="item in nav" :key="item[0]" :to="'/console/' + item[0]" :class="{ active: section === item[0] }">{{ item[1] }}</router-link></nav><div class="sidebar-foot">预约 · 接种 · 库存</div></aside>
    <div class="clinic-body"><header class="clinic-header"><div><strong>{{ institution.name }}</strong><small>{{ institution.address }} · {{ institution.phone }}</small></div><div class="user-actions"><span>{{ auth.realName || auth.username }}</span><el-button text @click="password">修改密码</el-button><el-button text @click="auth.logout(); router.push('/login')">退出</el-button></div></header>
      <main class="clinic-main" v-loading="loading"><div class="page-heading"><div><p class="eyebrow">接种机构服务管理</p><h1>{{ title }}</h1></div><el-button @click="load">刷新数据</el-button></div>
        <template v-if="section === 'clock'">
          <div class="clock-panel">
            <el-alert v-if="clock.expiry_pending" :title="clock.expiry_warning" type="warning" :closable="false" /><h2>移动业务时间</h2><p>所有角色共用此时间。预约、取消退款、接种、留观、班次结束及库存有效期按此时间判断。</p>
            <div class="dual-clock"><div><span>系统业务时间 · {{ clockModeName }}</span><strong data-testid="business-time">{{ clock.ready ? time(clock.nowText) : '同步中' }}</strong></div><div><span>服务器真实时间 · 北京时间（Asia/Shanghai）</span><strong data-testid="real-time">{{ time(clock.realNowText) }}</strong></div></div><el-alert v-if="clock.syncError" title="时间同步失败，当前为最后同步后的推算值，请刷新后操作" type="warning" :closable="false" />
            <el-alert v-if="!clock.enabled" title="服务端已关闭演示时间控制" type="info" :closable="false" />
            <el-form label-position="top" class="clock-form">
              <el-form-item label="目标日期和时间（北京时间）"><el-date-picker v-model="clockForm.time" type="datetime" format="YYYY-MM-DD HH:mm:ss" value-format="YYYY-MM-DDTHH:mm:ss" placeholder="选择任意演示时间" /></el-form-item>
              <el-form-item label="到达后"><el-select v-model="clockForm.mode"><el-option label="暂停在目标时间" value="FROZEN" /><el-option label="从目标时间继续走时" value="RUNNING" /></el-select></el-form-item>
            </el-form>
            <div class="clock-actions"><el-button type="primary" :disabled="clockBusy || !clock.enabled || !clock.ready" @click="changeClock('SET', { time: clockForm.time, mode: clockForm.mode })">跳转到目标时间</el-button><el-button type="primary" :disabled="clockBusy || !clock.enabled" @click="changeClock(clock.mode === 'FROZEN' ? 'RESUME' : 'PAUSE')">{{ clock.mode === 'FROZEN' ? '继续走时' : '暂停时间' }}</el-button><el-button type="warning" :disabled="clockBusy || !clock.enabled" @click="changeClock('RESET')">恢复真实时间</el-button></div>
            <h3>快速移动</h3><div class="clock-actions"><el-button v-for="step in [[-86400, '回拨1天'], [-3600, '回拨1小时'], [-1800, '回拨30分钟'], [300, '前进5分钟'], [1800, '前进30分钟'], [3600, '前进1小时'], [86400, '前进1天']]" :key="step[0]" type="primary" :disabled="clockBusy || !clock.enabled" @click="changeClock('SHIFT', { seconds: step[0] })">{{ step[1] }}</el-button></div>
            <h3>按班次定位</h3><el-select v-model="selectedClockShift" filterable placeholder="选择演示班次" class="clock-shift"><el-option v-for="s in clockShifts" :key="s.shift_id" :value="s.shift_id" :label="`${s.vaccine_name} · ${s.room_name} · ${time(s.starts_at)} · ${show(s.status)}`" /></el-select>
            <div v-if="targetClockShift" class="clock-actions"><el-button type="primary" :disabled="clockBusy || !clock.enabled" @click="jumpClock(targetClockShift.starts_at, -86400)">开始前24小时（全退边界）</el-button><el-button type="primary" :disabled="clockBusy || !clock.enabled" @click="jumpClock(targetClockShift.starts_at, -86399)">不足24小时（不退预付）</el-button><el-button type="primary" :disabled="clockBusy || !clock.enabled" @click="jumpClock(targetClockShift.starts_at)">班次开始</el-button><el-button type="primary" :disabled="clockBusy || !clock.enabled" @click="jumpClock(targetClockShift.ends_at)">班次结束</el-button><el-button v-if="lastObservationStart" type="primary" :disabled="clockBusy || !clock.enabled" @click="jumpClock(lastObservationStart, 1800)">最近一人留观满30分钟</el-button></div>
            <el-alert class="clock-note" title="回拨或恢复时间不会撤销已保存的数据。请先建立好演示班次和预约，再前进到业务节点；回拨到付款记录之前时，系统会阻止倒序收退款。服务端重启后恢复真实时间。" type="warning" :closable="false" />
          </div>
        </template>
        <template v-else-if="section === 'rooms'"><RoomManagement ref="roomPage" /></template>
        <template v-else-if="section === 'vaccine-catalogue'"><VaccineCatalogue ref="cataloguePage" @book="book" /></template>
        <template v-else-if="section === 'finance'">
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
        <template v-else-if="section === 'nurse-profile'">
          <div class="summary-grid"><div v-for="(name, key) in { booked: '本人待服务预约', completed: '本人累计完成接种', observing: '待登记留观结果' }" :key="key" class="summary-card"><span>{{ name }}</span><strong>{{ nurseSummary[key] }}</strong></div></div>
          <el-card class="spaced"><template #header><div class="card-heading"><h3>{{ profile.name }} · 接种护士</h3><el-button type="primary" @click="router.push('/console/appointments')">进入接种工作台</el-button></div></template><el-descriptions :column="2" border><el-descriptions-item label="登录账号">{{ profile.username }}</el-descriptions-item><el-descriptions-item label="联系电话">{{ profile.phone }}</el-descriptions-item><el-descriptions-item label="专业资格核验">{{ profile.qualification_ref }}</el-descriptions-item><el-descriptions-item label="培训核验">{{ profile.training_ref }}</el-descriptions-item></el-descriptions><p class="explanation">资料由护士信息管理员核验维护。请在本人班次中依次登记核查、实际接种和留观结果；修改本人密码可使用右上角入口。</p></el-card>
        </template>
        <template v-else-if="section === 'nurses'">
          <el-card><template #header><div class="card-heading"><h3>护士资料与账号</h3><el-button type="primary" @click="createStaff()">录入护士并注册账号</el-button></div></template><p class="explanation">注册、资料维护和账号启停由护士信息管理员负责。原有未绑定人员使用“注册护士账号”保留历史业务引用。</p><el-table :data="staff" stripe border><el-table-column prop="name" label="护士姓名" /><el-table-column prop="username" label="登录账号"><template #default="{ row }">{{ row.username || '待注册账号' }}</template></el-table-column><el-table-column prop="phone" label="联系电话" min-width="130" /><el-table-column prop="qualification_ref" label="资格核验记录" min-width="150" /><el-table-column prop="training_ref" label="培训核验记录" min-width="150" /><el-table-column label="状态"><template #default="{ row }">{{ !row.user_id ? '待绑定' : row.enabled && row.account_enabled ? '启用' : '停用' }}</template></el-table-column><el-table-column label="操作" width="270" fixed="right"><template #default="{ row }"><div class="row-actions"><el-button type="primary" @click="createStaff(row)">编辑资料</el-button><el-button v-if="!row.user_id" type="primary" @click="bindNurseAccount(row)">注册护士账号</el-button><el-button v-else :type="row.enabled ? 'danger' : 'success'" @click="enabled(row, 'staff')">{{ row.enabled ? '停用' : '启用' }}</el-button></div></template></el-table-column></el-table></el-card>
        </template>
        <template v-else-if="section === 'institution'"><el-card class="settings-card"><el-form ref="institutionFormRef" :model="institution" :rules="institutionRules" label-position="top" @submit.prevent="saveInstitution"><el-form-item label="机构名称" prop="name"><el-input v-model="institution.name" maxlength="200" /></el-form-item><el-form-item label="固定接种地址" prop="address"><el-input v-model="institution.address" maxlength="200" /></el-form-item><el-form-item label="联系电话" prop="phone"><el-input v-model="institution.phone" type="tel" maxlength="25" placeholder="如13800000000或010-12345678" autocomplete="tel" /><p class="phone-hint">支持11位手机号、带区号的座机号；分机示例：010-12345678-123。</p></el-form-item><el-button type="primary" native-type="submit" :loading="saving">保存机构信息</el-button></el-form></el-card></template>
        <template v-else-if="section === 'resources'">
          <el-card><template #header><div class="card-heading"><h3>疫苗目录</h3><el-button type="primary" @click="createVaccine">新增疫苗</el-button></div></template><el-table :data="vaccines"><el-table-column prop="name" label="疫苗名称" /><el-table-column prop="specification" label="规格" /><el-table-column label="状态"><template #default="{ row }">{{ row.enabled ? '启用' : '停用' }}</template></el-table-column><el-table-column label="操作"><template #default="{ row }"><el-button class="state-toggle" :type="row.enabled ? 'danger' : 'success'" size="small" @click="enabled(row, 'vaccines')">{{ row.enabled ? '停用' : '启用' }}</el-button></template></el-table-column></el-table></el-card>
          <el-card class="spaced"><template #header><div class="card-heading"><h3>接种护士资料（只读）</h3></div></template><el-table :data="staff"><el-table-column prop="name" label="姓名" /><el-table-column prop="qualification_ref" label="资格核验引用" /><el-table-column prop="training_ref" label="培训核验引用" /><el-table-column label="状态"><template #default="{ row }">{{ row.enabled ? '启用' : '停用' }}</template></el-table-column></el-table></el-card>
        </template>
        <template v-else>
          <el-form v-if="['shifts', 'appointments'].includes(section)" inline class="filter-bar"><el-form-item label="疫苗关键词"><el-input v-model="listFilters.q" maxlength="100" clearable @keyup.enter="load" /></el-form-item><el-form-item label="接种室"><el-select v-model="listFilters.room_id" clearable style="width:180px"><el-option v-for="r in roomChoices" :key="r.room_id" :value="r.room_id" :label="r.name" /></el-select></el-form-item><el-form-item label="服务起日"><el-date-picker v-model="listFilters.from" value-format="YYYY-MM-DD" /></el-form-item><el-form-item label="服务止日"><el-date-picker v-model="listFilters.to" value-format="YYYY-MM-DD" /></el-form-item><el-form-item label="状态"><el-select v-model="listFilters.status" clearable style="width:175px"><el-option v-for="state in section === 'appointments' ? ['BOOKED', 'COMPLETED', 'RESIDENT_CANCELLED', 'INSTITUTION_CANCELLED', 'NOT_VACCINATED', 'NO_SHOW', 'PAYMENT_EXPIRED'] : ['DRAFT', 'PUBLISHED', 'CANCELLED', 'ENDED']" :key="state" :value="state" :label="show(state)" /></el-select></el-form-item><el-button type="primary" @click="load">查询记录</el-button></el-form>
          <div class="table-toolbar"><p class="explanation">{{ isNurse && section === 'appointments' ? '仅展示本人班次居民：先登记核查，付清或合法免费后登记实际接种，再完成至少30分钟留观；已保存记录可查看详情。' : section === 'batches' ? '实物与预留分别展示；失效批次可用量为0。' : section === 'shifts' ? '发布时预留，预约时占名额，实际接种才消耗库存。' : section === 'receipts' ? '入库确认与采购付款分别登记，历史单据保留。' : section === 'appointments' ? '新预约先模拟预付20%；提前不足24小时取消或爽约不退预付款。旧预约保留原规则，付款不代表已接种。' : '每个账号仅配置一个角色。' }}</p><el-button v-if="section === 'receipts' && auth.role === 'PURCHASER'" type="primary" @click="createReceipt">登记到货</el-button><el-button v-if="section === 'shifts' && isScheduler" type="primary" @click="createShift">创建班次</el-button><el-button v-if="section === 'accounts'" type="primary" @click="createAccount">创建内部账号</el-button></div>
          <el-table :data="rows" stripe border :empty-text="loading ? '加载中' : '暂无记录'">
            <el-table-column v-for="[key, name] in visibleColumns" :key="key" :label="name" :min-width="key.endsWith('_at') || key.endsWith('_no') || key === 'actual_time' ? 175 : 110" show-overflow-tooltip><template #default="{ row }"><el-tag v-if="['status', 'charge_status'].includes(key)" :type="['COMPLETED', 'PAID', 'FREE', 'PREPAID'].includes(row[key]) ? 'success' : ['REFUND_PENDING', 'NOT_VACCINATED', 'RETAINED'].includes(row[key]) ? 'warning' : 'info'">{{ show(row[key]) }}</el-tag><span v-else>{{ displayCell(row, key) }}</span></template></el-table-column>
            <el-table-column label="操作" fixed="right" :width="section === 'appointments' && isScheduler ? 265 : 220"><template #default="{ row }"><div class="row-actions">
              <span v-if="section === 'accounts' && row.role === 'SUPER_ADMIN'" class="muted">系统唯一账号</span><el-button v-if="section === 'accounts' && !['SUPER_ADMIN', 'NURSE'].includes(row.role)" class="state-toggle" :type="row.enabled ? 'danger' : 'success'" size="small" @click="enabled(row, 'accounts')">{{ row.enabled ? '停用' : '启用' }}</el-button>
              <el-button v-if="section === 'batches' && isSuper" type="primary" @click="configurePrice(row)">配置收费依据</el-button>
              <el-button v-if="section === 'receipts' && isSuper && Number(row.paid) === 0 && Number(row.payable) > 0" type="primary" @click="funds(row, 'payment')">登记付款</el-button>
              <template v-if="section === 'shifts'">
                <el-button v-if="isResident" type="primary" :disabled="row.remaining <= 0" @click="book(row)">{{ row.remaining > 0 ? '本人预约' : '已约满' }}</el-button>
                <template v-if="isScheduler"><el-button v-if="row.status === 'DRAFT'" type="primary" @click="createShift(row)">编辑草稿</el-button><el-button v-if="row.status === 'DRAFT'" type="primary" @click="confirmed('确认发布并按容量预留库存？', () => post(`shifts/${row.shift_id}/publish`))">发布</el-button><el-button v-if="row.status === 'DRAFT'" type="danger" @click="confirmed('确认删除此草稿？', () => http.delete(`/api/shifts/${row.shift_id}`))">删除草稿</el-button><el-button v-if="row.status === 'PUBLISHED' && isFuture(row.starts_at)" type="danger" @click="reasonAction('取消班次', `shifts/${row.shift_id}/cancel`)">取消班次</el-button><el-button v-if="row.status === 'PUBLISHED' && !isFuture(row.ends_at)" type="primary" @click="confirmed('已核对全部实际服务与留观登记？确认后未到场记录转为爽约，并释放剩余预留。', () => post(`shifts/${row.shift_id}/end`, { service_checked: true }))">确认结束</el-button></template>
              </template>
              <template v-if="section === 'appointments'">
                <el-button v-if="isResident && row.status === 'BOOKED' && row.charge_status === 'PREPAY_PENDING' && isFuture(row.starts_at) && isFuture(row.payment_deadline)" type="primary" @click="simulatedPay(row, true)">模拟支付预付款</el-button>
                <el-button v-if="(isResident || isScheduler) && row.status === 'BOOKED' && row.charge_status === 'PREPAID' && row.precheck_result === 'PASS'" type="primary" @click="simulatedPay(row, false)">模拟支付尾款</el-button>
                <el-button v-if="isResident && row.status === 'PAYMENT_EXPIRED'" type="primary" @click="router.push('/console/vaccine-catalogue')">重新查找班次</el-button>
                <el-button v-if="isResident && row.status === 'BOOKED' && isFuture(row.starts_at)" type="danger" @click="cancelAppointment(row)">取消预约</el-button>
                <template v-if="(isScheduler || isNurse) && row.status === 'BOOKED' && !isFuture(row.starts_at) && row.shift_status === 'PUBLISHED'">
                  <el-button v-if="!row.precheck_result && row.charge_status !== 'PREPAY_PENDING'" type="primary" @click="precheck(row)">专业核查</el-button><el-button v-if="isScheduler && row.precheck_result === 'PASS' && !row.charge_id" type="primary" @click="confirmed('按班次价格快照生成收费单？', () => post(`appointments/${row.appointment_id}/charge`))">生成收费单</el-button><el-button v-if="isScheduler && row.charge_status === 'PENDING'" type="primary" @click="funds(row, 'collection')">登记实收</el-button><el-button v-if="isNurse && ['PAID', 'FREE'].includes(row.charge_status)" type="primary" @click="complete(row)">登记实际接种</el-button><el-button type="warning" @click="reasonAction('登记现场未接种', `appointments/${row.appointment_id}/not-vaccinated`)">现场未接种</el-button>
                </template><el-button v-if="isNurse && row.record_id && !row.observation_end" type="primary" @click="observation(row)">留观结果</el-button><el-button v-if="row.record_id" type="primary" @click="recordDetail = row">接种详情</el-button><el-button v-if="isSuper && row.charge_status === 'REFUND_PENDING'" type="primary" @click="funds(row, 'refund')">登记退款</el-button>
              </template>
            </div></template></el-table-column>
          </el-table>
        </template>
      </main><footer class="clinic-footer">{{ institution.name }} · {{ roleNames[auth.role] }}</footer>
    </div>
    <el-dialog :model-value="!!recordDetail" title="接种与留观详情" width="min(780px, 94vw)" @close="recordDetail = null"><el-descriptions v-if="recordDetail" :column="1" border><el-descriptions-item v-for="[key, name] in [['appointment_no', '预约编号'], ['resident_name', '居民'], ['vaccine_name', '疫苗'], ['batch_no', '批号'], ['staff_name', '接种护士'], ['room_name', '接种室'], ['room_location', '院内位置'], ...clinicalColumns]" :key="key" :label="name">{{ displayCell(recordDetail, key) }}</el-descriptions-item></el-descriptions></el-dialog>
    <el-dialog v-model="dialog" :title="dialogTitle" width="min(780px, 94vw)" destroy-on-close :close-on-click-modal="!saving"><p v-if="note" class="dialog-note">{{ note }}</p><el-form ref="formRef" :model="form" label-position="top" class="dialog-grid" @submit.prevent="save"><el-form-item v-for="item in fields" :key="item.key" :label="item.label" :prop="item.key" :rules="fieldRules(item)">
      <el-select v-if="item.type === 'select'" v-model="form[item.key]" filterable><el-option v-for="opt in (isShiftForm && item.key === 'room_id' ? roomChoices.map(r => ({ value: r.room_id, label: `${r.name} · ${r.location} · 每班${r.max_shift_capacity ?? '待核实'}人${r.available === undefined ? '' : r.available ? ' · 时段空闲' : ' · ' + r.unavailable_reason}`, disabled: !r.enabled || !r.max_shift_capacity })) : item.options)" :key="opt.value" :label="opt.label" :value="opt.value" :disabled="opt.disabled" /></el-select>
      <el-date-picker v-else-if="['date', 'datetime'].includes(item.type)" v-model="form[item.key]" :type="item.type" :format="item.type === 'date' ? 'YYYY-MM-DD' : 'YYYY-MM-DD HH:mm:ss'" :value-format="item.type === 'date' ? 'YYYY-MM-DD' : 'YYYY-MM-DDTHH:mm:ss'" @change="roomAvailability" />
      <el-input-number v-else-if="['number', 'decimal'].includes(item.type)" v-model="form[item.key]" :precision="item.type === 'number' ? 0 : (item.precision || 2)" :min="isShiftForm && item.key === 'capacity' && shiftCapacityLimit === 0 ? 0 : item.type === 'number' ? 1 : 0" :max="isShiftForm && item.key === 'capacity' ? (shiftCapacityLimit ?? 10000000) : item.type === 'number' ? 10000000 : 9999999999" :disabled="isShiftForm && item.key === 'capacity' && (!selectedShiftBatch || !selectedShiftRoom || shiftCapacityLimit === 0)" :controls="false" />
      <el-input v-else v-model="form[item.key]" :type="item.type === 'password' ? 'password' : 'text'" :show-password="item.type === 'password'" :maxlength="item.type === 'password' ? 72 : 500" />
      <div v-if="isShiftForm && item.key === 'batch_id' && selectedShiftBatch" class="batch-availability" role="status"><span>批次可用 <strong>{{ selectedShiftBatch.available_quantity }}</strong> 剂</span><span>接种室每班上限 <strong>{{ selectedShiftRoom?.max_shift_capacity ?? '请先选室' }}</strong> 人</span><span>本班次容量上限 <strong>{{ shiftCapacityLimit ?? '请先选择接种室' }}</strong> 人</span><small>实物 {{ selectedShiftBatch.physical_quantity }} 剂 · 已预留 {{ selectedShiftBatch.reserved_quantity }} 剂</small></div>
      <p v-if="isShiftForm && item.key === 'capacity'" class="field-hint">{{ selectedShiftBatch ? (shiftCapacityLimit > 0 ? `最多${shiftCapacityLimit}人，每人1剂；库存以发布时校验为准。` : '该批次暂无可用库存，请更换批次。') : '请先选择疫苗批次，容量上限将随可用库存显示。' }}</p>
      <p v-if="item.hint" class="field-hint">{{ item.hint }}</p>
    </el-form-item></el-form><template #footer><el-button :disabled="saving" @click="dialog = false">返回</el-button><el-button type="primary" :loading="saving" @click="save">确认保存</el-button></template></el-dialog>
  </div>
</template>
<style scoped>
.dual-clock{display:grid;grid-template-columns:repeat(auto-fit,minmax(260px,1fr));gap:18px;margin:20px 0}.dual-clock>div{padding:20px;background:#edf4f0;border-radius:9px}.dual-clock>div:first-child{background:#fff0cd}.dual-clock span{display:block;color:#536a60;font-size:13px}.dual-clock strong{display:block;margin-top:10px;font-size:24px;font-variant-numeric:tabular-nums}
.business-clock{display:flex;align-items:center;gap:16px;flex-wrap:wrap;padding:14px 18px;margin-bottom:20px;background:#edf4f8;border-radius:8px;color:#294658;font-variant-numeric:tabular-nums}.business-clock.demo-active{background:#fff0cd;color:#694400}.business-clock .el-button{margin-left:auto}.clock-panel{background:white;padding:24px;border-radius:12px}.clock-panel p{color:#596773;line-height:1.7}.clock-form{display:flex;gap:24px;flex-wrap:wrap;margin-top:24px}.clock-form :deep(.el-input),.clock-form :deep(.el-select){width:260px}.clock-actions{display:flex;gap:10px;flex-wrap:wrap;margin:16px 0 26px}.clock-actions .el-button{margin-left:0;border:0}.clock-shift{width:min(100%,650px)}.clock-note{margin-top:24px}
.clinic-shell{display:flex;min-height:100vh;background:#f4f7f7}.clinic-sidebar{width:224px;background:#163f39;color:white;flex-shrink:0;position:fixed;inset:0 auto 0 0;display:flex;flex-direction:column;padding:30px 18px}.clinic-brand{display:flex;gap:12px;font-size:19px;align-items:center;padding:0 9px 25px}.clinic-brand b{font-size:34px;color:#b7d4a8}.clinic-brand small{display:block;font-size:11px;letter-spacing:.14em;color:#b1c9bf;margin-top:7px}.role-label{padding:15px 14px;font-size:12px;color:#a7c2b5;border-top:1px solid #ffffff20}nav{display:grid;gap:6px}nav a{padding:13px 15px;border-radius:7px;color:#cee0d7;text-decoration:none}nav a.active{background:#e5efdf;color:#173f39;font-weight:600}nav a:hover{background:#ffffff15}nav a.active:hover{background:#e5efdf}.sidebar-foot{margin-top:auto;padding:15px;color:#99b3a8;font-size:12px}.clinic-body{margin-left:224px;min-width:0;flex:1}.clinic-header{background:#fff;border-bottom:1px solid #e0e7e3;min-height:80px;padding:20px 34px;display:flex;justify-content:space-between;align-items:center;gap:15px}.clinic-header small{display:block;color:#73818a;font-size:12px;margin-top:7px}.user-actions{display:flex;align-items:center;gap:5px;white-space:nowrap}.clinic-main{padding:32px;min-height:calc(100vh - 130px)}.page-heading{display:flex;justify-content:space-between;align-items:center;margin-bottom:26px}h1{font-size:28px;font-weight:600;line-height:1.5}.eyebrow{font-size:11px;color:#7a8b80;letter-spacing:.12em;margin-bottom:6px}.filter-bar{background:white;padding:20px 20px 0;border:1px solid #e2e8e4;border-radius:9px;margin-bottom:20px}.filter-bar .el-input{width:110px}.filter-bar :deep(.el-date-editor){width:150px}.summary-grid{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:14px}.summary-card{border:1px solid #dfe7e2;background:white;border-radius:8px;padding:20px}.summary-card span{font-size:12px;color:#6e7d76}.summary-card strong{display:block;font-size:27px;font-weight:600;margin-top:10px;font-variant-numeric:tabular-nums;color:#235847}.explanation{color:#708077;font-size:13px;line-height:1.8;margin:14px 0 20px}.table-toolbar,.card-heading{display:flex;justify-content:space-between;gap:18px;align-items:center}.settings-card{max-width:620px}.phone-hint{font-size:12px;color:#73818a;line-height:1.7;margin-top:7px}.spaced{margin-top:24px}.dialog-grid{display:grid;grid-template-columns:1fr 1fr;gap:0 22px}.dialog-grid :deep(.el-select),.dialog-grid :deep(.el-input-number),.dialog-grid :deep(.el-date-editor){width:100%}.dialog-note{margin-bottom:22px;padding:14px;background:#f3f7f3;color:#536d5b;line-height:1.8}.row-actions{display:flex;flex-wrap:wrap;gap:6px}.row-actions .el-button{margin:0}.clinic-footer{text-align:center;color:#849087;padding:18px;font-size:12px}.el-tabs{margin-top:20px;background:white;padding:0 18px 18px;border-radius:8px}@media(max-width:950px){.clinic-sidebar{width:180px}.clinic-body{margin-left:180px}.clinic-main{padding:20px}.clinic-header{padding:16px}.clinic-header small{max-width:260px}.summary-grid{grid-template-columns:repeat(2,minmax(0,1fr))}}@media(max-width:640px){.clinic-shell{display:block}.clinic-sidebar{position:static;width:100%;padding:16px}.clinic-brand{padding-bottom:12px}.role-label,.sidebar-foot{display:none}nav{display:flex;overflow:auto}nav a{white-space:nowrap;padding:9px}.clinic-body{margin-left:0}.clinic-header{flex-wrap:wrap}.clinic-main{padding:16px}.dialog-grid{grid-template-columns:1fr}.summary-card{padding:14px}.summary-card strong{font-size:22px}.table-toolbar{flex-wrap:wrap}}
.state-toggle.el-button{border:0;box-shadow:none;min-width:64px;font-weight:600}
.field-hint{width:100%;margin-top:7px;font-size:12px;line-height:1.7;color:#73818a}.batch-availability{display:flex;flex-wrap:wrap;gap:4px 16px;width:100%;margin-top:9px;padding:10px 12px;border-radius:6px;background:#edf5f0;color:#32664e;font-size:12px;line-height:1.7}.batch-availability strong{font-size:16px}.batch-availability small{width:100%;color:#6b8173}
.clinic-main :deep(.el-table .el-button){border:0;box-shadow:none;min-width:64px;font-weight:600}.clinic-main :deep(.el-table .el-button--warning){--el-button-bg-color:#946313;--el-button-border-color:#946313;--el-button-hover-bg-color:#7b5210;--el-button-hover-border-color:#7b5210;--el-button-active-bg-color:#68450d}
</style>
