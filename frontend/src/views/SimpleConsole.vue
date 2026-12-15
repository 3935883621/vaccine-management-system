<script setup>
import { computed, nextTick, onMounted, onUnmounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import http from '../api/http'
import { useAuthStore } from '../stores/auth'
import { roleHome } from '../router'
import AppIcon from '../components/AppIcon.vue'
import BrandMark from '../components/BrandMark.vue'
import DemoTimeConsole from './DemoTimeConsole.vue'
import ShiftTimetable from './ShiftTimetable.vue'
import '../styles/resident.css'
import '../styles/staff.css'
import '../styles/patient-polish.css'
import '../styles/filter-layout.css'
const auth = useAuthStore(), route = useRoute(), router = useRouter()
const menus = {
  SUPER_ADMIN: [['accounts', '内部账号'], ['nurses', '护士资料'], ['rooms', '接种室管理'], ['vaccines', '疫苗与库存'], ['receipts', '入库登记'], ['timetable', '接种课表'], ['shifts', '班次与排班'], ['appointments', '预约与接种管理'], ['inventory-check', '库存对账'], ['summary', '业务概览'], ['clock', '模拟时间管理器']],
  WAREHOUSE_ADMIN: [['vaccines', '疫苗与库存'], ['receipts', '入库登记'], ['inventory-check', '库存对账']],
  SCHEDULER: [['nurses', '可用护士'], ['vaccines', '库存资源'], ['timetable', '接种课表'], ['shifts', '班次与排班'], ['appointments', '预约名单']],
  NURSE: [['nurse-profile', '我的护士主页'], ['timetable', '本人课表'], ['shifts', '本人班次'], ['appointments', '接种工作台']],
  RESIDENT: [['timetable', '接种课表'], ['shifts', '可约班次'], ['catalogue', '疫苗查询'], ['appointments', '我的预约与结果'], ['profile', '本人资料']],
}
const section = computed(() => route.params.section), menu = computed(() => menus[auth.role] || [])
const isResident = computed(() => auth.role === 'RESIDENT')
const residentIcons = { timetable: 'shifts', shifts: 'appointments', catalogue: 'query', appointments: 'records', profile: 'nurses' }
const menuIcons = { ...residentIcons, accounts: 'nurses', nurses: 'nurses', summary: 'batches', rooms: 'institutions', receipts: 'supplies', vaccines: 'vaccine', 'inventory-check': 'records', 'nurse-profile': 'nurses', shifts: 'shifts' }
const staffIntro = { timetable: '按固定时段查看接种室排班与余位', rooms: '维护接种室、位置与每班服务人数上限', accounts: '管理内部账号及启用状态', nurses: '查看护士资料与服务资格', summary: '查看机构业务汇总', receipts: '登记批次到货与入库凭据', vaccines: '查看疫苗批次与库存余额', 'inventory-check': '核对实物、预留与账面差异', shifts: '查看班次安排与服务状态', appointments: '查看预约名单与接种办理状态', 'nurse-profile': '查看本人资料与资格信息' }
const numericColumns = ['service_price', 'service_price_snapshot', 'used_quantity', 'quantity', 'capacity', 'remaining', 'physical_quantity', 'reserved_quantity', 'available_quantity', 'expected_physical', 'expected_reserved', 'physical_difference', 'reserved_difference']
const tagType = value => ['COMPLETED','PASS','PUBLISHED'].includes(value) ? 'success' : ['DRAFT','BOOKED'].includes(value) ? 'primary' : ['FAIL','UNHANDLED','NO_SHOW','NOT_VACCINATED'].includes(value) ? 'warning' : 'info'
const residentIntro = { timetable: '按日期和接种室查看可约课表。', shifts: '选择适合您的接种时间，让健康安排从容有序。', catalogue: '了解疫苗信息，查找适合您的可约班次。', appointments: '每一次预约与接种结果，都在这里清晰可查。', profile: '完善您的个人信息，让预约与到场核验更顺畅。' }
const slotDate = value => value ? String(value).slice(5, 10).replace('-', ' / ') : '待安排'
const slotTime = value => value ? String(value).slice(11, 16) : '—'
const slotWeek = value => value ? new Intl.DateTimeFormat('zh-CN', { weekday: 'long', timeZone: 'Asia/Shanghai' }).format(new Date(String(value).includes('+') || String(value).endsWith('Z') ? value : value + '+08:00')) : ''
const availableSeats = computed(() => rows.value.reduce((sum, row) => sum + Math.max(0, Number(row.remaining) || 0), 0))
function resetFilters() { Object.assign(filters, { q: '', from: '', to: '', status: '', service_category: '', room_id: '' }); load() }
const title = computed(() => menu.value.find(m => m[0] === section.value)?.[1] || '')
const rows = ref([]), institution = ref({}), vaccines = ref([]), nurses = ref([]), rooms = ref([]), busy = ref(false), saving = ref(false)
const filters = reactive({ q: '', from: '', to: '', status: '', service_category: '', room_id: '' })
const dialog = ref(false), dialogTitle = ref(''), operation = ref(''), editing = ref(null), detail = ref(null), formRef = ref()
const form = reactive({}), fields = ref([]), timetable = ref({ slots: [], recommended_capacity: 8 })
const recentAppointmentId = ref(null), bookingAnnouncement = ref('')
const appointmentCards = new Map()
const motionPreference = window.matchMedia('(prefers-reduced-motion: reduce)')
let pendingBookingId = null, bookingHintTimer, bookingPulse
function clearBookingHint() {
  clearTimeout(bookingHintTimer)
  bookingPulse?.cancel()
  pendingBookingId = null
  recentAppointmentId.value = null
  bookingAnnouncement.value = ''
}
function reduceBookingMotion(event) { if (event.matches) bookingPulse?.cancel() }
motionPreference.addEventListener('change', reduceBookingMotion)
function setAppointmentCard(id, element) {
  if (element) appointmentCards.set(String(id), element)
  else appointmentCards.delete(String(id))
}
async function revealBookedAppointment(version) {
  const id = pendingBookingId
  if (!id || !isResident.value || section.value !== 'appointments') return
  const booked = rows.value.find(row => String(row.appointment_id) === id)
  if (!booked) return
  recentAppointmentId.value = id
  await nextTick()
  if (version !== loadVersion || pendingBookingId !== id || section.value !== 'appointments') return
  const card = appointmentCards.get(id)
  if (!card) return
  pendingBookingId = null
  bookingAnnouncement.value = '预约成功，已定位到' + booked.vaccine_name + '，' + show(booked.starts_at) + '，预约号' + booked.appointment_no
  card.focus({ preventScroll: true })
  card.scrollIntoView({ block: 'nearest', behavior: motionPreference.matches ? 'instant' : 'smooth' })
  if (!motionPreference.matches && card.animate) {
    bookingPulse = card.animate([
      { boxShadow: '0 0 0 0 rgba(74,127,83,.26)' },
      { boxShadow: '0 0 0 7px rgba(74,127,83,.08)', offset: .55 },
      { boxShadow: '0 0 0 0 rgba(74,127,83,0)' },
    ], { duration: 1000, iterations: 2, easing: 'ease-in-out' })
  }
  bookingHintTimer = setTimeout(clearBookingHint, 8000)
}
const appointmentRefresh = setInterval(() => {
  if (section.value === 'appointments' && document.visibilityState === 'visible' && !busy.value && !saving.value && !dialog.value && !detail.value) load().catch(() => {})
}, 5000)
onUnmounted(() => { clearInterval(appointmentRefresh); clearBookingHint(); motionPreference.removeEventListener('change', reduceBookingMotion); loadVersion++ })
const states = { SUPER_ADMIN: '超级管理员', WAREHOUSE_ADMIN: '仓库管理员', SCHEDULER: '排班员', NURSE: '护士', RESIDENT: '居民', DRAFT: '草稿', PUBLISHED: '已发布', ENDED: '已结束', CANCELLED: '机构取消', BOOKED: '已预约', COMPLETED: '已接种', RESIDENT_CANCELLED: '居民取消', INSTITUTION_CANCELLED: '机构取消', NOT_VACCINATED: '未接种', UNHANDLED: '超时未处理', NO_SHOW: '护士确认爽约', PASS: '通过', FAIL: '未通过', PROGRAM: '免疫规划', NON_PROGRAM: '非免疫规划' }
const labels = { service_price: '每人服务价格（元）', service_price_snapshot: '预约费用快照（元）', settlement_reference: '模拟结算单编号（非付款凭证）', used_quantity: '已使用数量', room_id: '接种室编号', code: '接种室代码', location: '室内位置', max_shift_capacity: '每班人数上限', room_name: '接种室', room_name_snapshot: '接种室', room_location_snapshot: '接种室位置', user_id: '账号编号', username: '账号', display_name: '姓名', phone: '电话', role: '身份', enabled: '启用', created_at: '创建时间', created_by_user_id: '创建人', nurse_id: '护士编号', name: '名称', qualification_ref: '资格核验', training_ref: '培训核验', vaccine_id: '疫苗编号', specification: '规格', manufacturer: '生产企业', license_holder: '许可持有人', batch_no: '批号', expiry_date: '失效日期', service_category: '类别', physical_quantity: '实物', reserved_quantity: '预留', available_quantity: '可用', receipt_id: '入库编号', vaccine_name: '疫苗', quantity: '剂数', voucher_line: '凭据行', warehouse_name: '登记仓管', packaging: '包装换算', source_cdc: '来源', distributor: '配送单位', acceptance_ref: '验收引用', temperature_ref: '温度引用', received_at: '到货时间', shift_id: '班次编号', starts_at: '开始时间', ends_at: '结束时间', capacity: '容量', remaining: '余位', status: '状态', nurse_name: '护士', location_snapshot: '接种地点', scheduler_user_id: '创建排班员', closed_by_user_id: '关闭排班员', close_reason: '关闭原因', appointment_id: '预约编号', appointment_no: '预约号', resident_name: '居民', resident_phone: '联系电话', scheduled_nurse: '所属护士', precheck_result: '核查结果', precheck_ref: '核查引用', consent_ref: '告知引用', actual_time: '接种时间', vaccination_site: '接种部位', administration_route: '接种途径', dose_description: '剂量说明', trace_code: '追溯信息', vaccination_notes: '接种备注', termination_reason: '终止原因', result_at: '结果时间', expected_physical: '重算实物', expected_reserved: '重算预留', physical_difference: '实物差异', reserved_difference: '预留差异', birth_date: '出生日期', document_type: '证件类型', resident_id: '居民编号', nurse_name_snapshot: '登记人员', prechecked_at: '核查登记时间', precheck_actual_time: '实际核查时间', timeout_at: '超时标记时间', recorded_at: '真实登记时间', late_registration_reason: '晚登记原因', registration_history: '登记审计记录' }
const columns = computed(() => ({
  rooms: ['code', 'name', 'location', 'max_shift_capacity', 'enabled'],
  accounts: ['username', 'display_name', 'role', 'phone', 'enabled', 'created_by_user_id'],
  nurses: auth.role === 'SUPER_ADMIN' ? ['name', 'username', 'phone', 'qualification_ref', 'training_ref', 'enabled'] : ['nurse_id', 'name', 'enabled'],
  vaccines: ['name', 'specification', 'batch_no', 'expiry_date', 'service_category', 'physical_quantity', 'reserved_quantity', 'available_quantity', 'enabled'],
  receipts: ['receipt_id', 'vaccine_name', 'batch_no', 'quantity', 'voucher_line', 'received_at', 'warehouse_name'],
  shifts: ['room_name', 'vaccine_name', 'service_price', 'starts_at', 'ends_at', 'nurse_name', 'remaining', 'status', 'batch_no', 'capacity', 'location_snapshot'],
  appointments: ['room_name_snapshot', 'appointment_no', 'service_price_snapshot', 'settlement_reference', 'resident_name', 'vaccine_name', 'starts_at', 'status', 'precheck_result', 'scheduled_nurse', 'batch_no', 'actual_time'],
  'inventory-check': ['name', 'batch_no', 'used_quantity', 'physical_quantity', 'expected_physical', 'reserved_quantity', 'expected_reserved', 'available_quantity', 'physical_difference', 'reserved_difference'],
}[section.value] || []))
const capacityLimit = computed(() => {
  const v = vaccines.value.find(v => v.vaccine_id === form.vaccine_id)
  return Math.min(Number(rooms.value.find(r => r.room_id === form.room_id)?.max_shift_capacity || 0), Number(v?.available_quantity || 0))
})
const canCreate = computed(() => (['accounts', 'rooms'].includes(section.value) && auth.role === 'SUPER_ADMIN') || (['vaccines', 'receipts'].includes(section.value) && ['WAREHOUSE_ADMIN','SUPER_ADMIN'].includes(auth.role)) || (section.value === 'shifts' && ['SCHEDULER','SUPER_ADMIN'].includes(auth.role)))
const price = value => '¥' + Number(value ?? 0).toFixed(2)
function show(value, key = '') { if (['service_price', 'service_price_snapshot'].includes(key)) return price(value); if (value == null || value === '') return '—'; if (typeof value === 'boolean') return value ? '是' : '否'; const text = String(value); return states[value] || (/^\d{4}-\d{2}-\d{2}T/.test(text) ? text.replace('T', ' ') : text) }
const businessTime = ref(null); let sampledAt = 0
function beijingNow() { if (!businessTime.value) return new Date().toLocaleString('sv-SE', { timeZone: 'Asia/Shanghai' }).replace(' ', 'T'); const elapsed = businessTime.value.mode === 'FROZEN' ? 0 : performance.now() - sampledAt; return new Date(Date.parse(businessTime.value.business_time + '+08:00') + elapsed + 8 * 3600000).toISOString().slice(0,19) }
let loadVersion = 0
async function load() {
  if (!menu.value.some(m => m[0] === section.value)) { await router.replace(roleHome[auth.role]); return }
  const version = ++loadVersion
  busy.value = true
  try {
    if (['clock','timetable'].includes(section.value)) return
    businessTime.value = (await http.get('/api/business-time')).data; sampledAt = performance.now()
    const endpoint = { catalogue: 'resident/vaccines', profile: 'auth/me' }[section.value] || section.value
    const { data } = await http.get('/api/' + endpoint, { params: filters })
    if (version !== loadVersion) return
    rows.value = Array.isArray(data) ? data : [section.value === 'profile' ? data.profile : data]
    if (section.value === 'shifts' && ['SCHEDULER','SUPER_ADMIN'].includes(auth.role)) {
      const results = await Promise.all([http.get('/api/vaccines'), http.get('/api/nurses'), http.get('/api/rooms')]); vaccines.value = results[0].data; nurses.value = results[1].data; rooms.value = results[2].data
    }
    if (section.value === 'receipts') vaccines.value = (await http.get('/api/vaccines')).data
  } finally { if (version === loadVersion) { busy.value = false; await revealBookedAppointment(version) } }
}
async function open(op, row = null) {
  if (['shifts', 'receipts', 'complete', 'precheck', 'not-vaccinated', 'no-show'].includes(op)) { businessTime.value = (await http.get('/api/business-time')).data; sampledAt = performance.now() }
  operation.value = op; editing.value = row; for (const key of Object.keys(form)) delete form[key]
  fields.value = []; dialogTitle.value = ''
  const f = (key, label, kind = 'text', options = null, required = true) => ({ key, label, kind, options, required })
  if (op === 'rooms') {
    dialogTitle.value = row ? '编辑接种室' : '新增接种室'; Object.assign(form, row || { max_shift_capacity: 10 }); fields.value = [f('code', '接种室代码（字母数字或_-，创建后不变）'), f('name', '接种室名称'), f('location', '室内位置'), f('max_shift_capacity', '每班人数上限', 'number')]
  } else if (op === 'accounts') {
    dialogTitle.value = '创建内部账号'; Object.assign(form, { role: 'SCHEDULER' })
    fields.value = [f('username', '账号'), f('password', '初始密码（至少10位）', 'password'), f('display_name', '姓名'), f('phone', '手机号'), f('role', '身份', 'select', ['SCHEDULER', 'WAREHOUSE_ADMIN', 'NURSE'].map(value => ({ value, label: states[value] }))), f('qualification_ref', '资格核验'), f('training_ref', '培训核验')]
  } else if (op === 'vaccines') {
    dialogTitle.value = row ? '编辑疫苗批次' : '新增疫苗批次'; Object.assign(form, row || { service_category: 'NON_PROGRAM' })
    fields.value = [f('name', '疫苗名称'), f('specification', '规格'), f('manufacturer', '生产企业'), f('license_holder', '许可持有人'), f('batch_no', '批号'), f('expiry_date', '失效日期', 'date'), f('service_category', '类别', 'select', [{ value: 'PROGRAM', label: '免疫规划' }, { value: 'NON_PROGRAM', label: '非免疫规划' }])]
  } else if (op === 'receipts') {
    dialogTitle.value = '确认入库'; Object.assign(form, { request_key: crypto.randomUUID(), quantity: 1, received_at: beijingNow() })
    fields.value = [f('vaccine_id', '疫苗批次', 'select', vaccines.value.filter(v => v.enabled).map(v => ({ value: v.vaccine_id, label: `${v.name} · ${v.batch_no}` }))), f('quantity', '剂数', 'number'), f('voucher_line', '凭据行'), f('packaging', '包装换算'), f('source_cdc', '来源机构'), f('distributor', '配送单位'), f('acceptance_ref', '验收引用'), f('temperature_ref', '温度引用'), f('received_at', '到货时间（北京时间）', 'datetime')]
  } else if (op === 'shifts') {
    dialogTitle.value = row ? '编辑班次草稿' : '创建班次'; Object.assign(form, row || { capacity: timetable.value.recommended_capacity, service_price: 0, service_date: beijingNow().slice(0,10) }); if (row) { form.service_date = row.starts_at.slice(0,10); form.slot_start = timetable.value.slots.some(s => s.start === row.starts_at.slice(11,16)) ? row.starts_at.slice(11,16) : '' }
    fields.value = [f('room_id', '接种室', 'select', rooms.value.filter(r => r.enabled).map(r => ({ value: r.room_id, label: `${r.name} · ${r.location} · 每班上限${r.max_shift_capacity}` }))), f('nurse_id', '接种护士', 'select', nurses.value.filter(n => n.enabled).map(n => ({ value: n.nurse_id, label: n.name }))), f('vaccine_id', '疫苗批次', 'select', vaccines.value.filter(v => v.enabled).map(v => ({ value: v.vaccine_id, label: `${v.name} · ${v.batch_no} · 可用${v.available_quantity}` }))), f('service_date', '服务日期（北京时间）', 'date'), f('slot_start', '课表时段', 'select', timetable.value.slots.map(s => ({ value: s.start, label: s.label }))), f('capacity', '容量', 'number'), f('service_price', '每人服务价格（元）', 'money')]
  } else if (op === 'service-price') {
    dialogTitle.value = '调整每人服务价格'; Object.assign(form, { service_price: row.service_price }); fields.value = [f('service_price', '每人服务价格（元）', 'money')]
  } else if (op === 'settlement-reference') {
    dialogTitle.value = '维护模拟结算单关联'; form.settlement_reference = row.settlement_reference || ''; fields.value = [f('settlement_reference', '模拟结算单编号（最多80位；留空解除关联）', 'text', null, false)]
  } else if (op === 'nurses') {
    dialogTitle.value = '编辑护士资料'; Object.assign(form, row); fields.value = [f('name', '姓名'), f('phone', '手机号'), f('qualification_ref', '资格核验'), f('training_ref', '培训核验')]
  } else if (op === 'precheck') {
    dialogTitle.value = '登记核查'; form.result = 'PASS'; form.precheck_actual_time = row.status === 'UNHANDLED' || row.shift_status === 'ENDED' || String(row.ends_at) <= beijingNow() ? '' : beijingNow(); fields.value = [f('precheck_actual_time', '实际核查时间（北京时间）', 'datetime'), f('result', '核查结果', 'select', [{ value: 'PASS', label: '通过' }, { value: 'FAIL', label: '未通过' }]), f('precheck_ref', '核查引用'), f('consent_ref', '告知引用'), f('reason', '未通过原因')]
  } else if (op === 'complete') {
    dialogTitle.value = '登记完成接种'; form.actual_time = row.status === 'UNHANDLED' || row.shift_status === 'ENDED' || String(row.ends_at) <= beijingNow() ? '' : beijingNow(); fields.value = [f('actual_time', '接种时间（北京时间）', 'datetime'), f('vaccination_site', '接种部位'), f('administration_route', '接种途径'), f('dose_description', '剂量说明'), f('trace_code', '追溯信息'), f('vaccination_notes', '接种备注', 'text', null, false)]
  } else if (op === 'not-vaccinated') {
    dialogTitle.value = '登记未种'; fields.value = [f('reason', '未种原因')]
  } else if (op === 'no-show') {
    dialogTitle.value = '护士确认爽约'; fields.value = [f('reason', '爽约原因'), f('evidence_ref', '现场核实依据')]
  } else if (op === 'profile') {
    dialogTitle.value = '编辑本人资料'; Object.assign(form, rows.value[0]); fields.value = [f('name', '姓名'), f('phone', '手机号'), f('birth_date', '出生日期', 'date'), f('document_type', '证件类型', 'select', ['ID_CARD', 'PASSPORT', 'OTHER'].map(value => ({ value, label: value }))), f('document_no', '新证件号码（留空保留；已有预约不可变更）', 'text', null, false)]
  } else if (op === 'password') {
    dialogTitle.value = '修改密码'; fields.value = [f('old_password', '原密码', 'password'), f('new_password', '新密码（至少10位）', 'password')]
  }
  if (['precheck','complete','not-vaccinated'].includes(op) && row && (row.status === 'UNHANDLED' || row.shift_status === 'ENDED' || String(row.ends_at) <= beijingNow())) fields.value.push(f('late_reason', '晚登记原因（必填）'))
  dialog.value = true
}
const visibleFields = computed(() => fields.value.filter(f => {
  if (operation.value === 'accounts' && ['qualification_ref', 'training_ref'].includes(f.key)) return form.role === 'NURSE'
  if (operation.value === 'precheck' && f.key === 'consent_ref') return form.result === 'PASS'
  if (operation.value === 'precheck' && f.key === 'reason') return form.result === 'FAIL'
  return true
}))
async function save() {
  if (saving.value || !await formRef.value.validate().catch(() => false)) return
  saving.value = true
  try {
    const op = operation.value, id = editing.value
    // Only send editable fields. Audit fields and stock balances never come from the browser.
    const data = Object.fromEntries(visibleFields.value.map(f => [f.key, form[f.key] ?? '']))
    if (op === 'receipts') data.request_key = form.request_key
    if (op === 'shifts') { const slot = timetable.value.slots.find(s => s.start === data.slot_start); data.starts_at = `${data.service_date}T${slot.start}:00`; data.ends_at = `${data.service_date}T${slot.end}:00`; delete data.service_date; delete data.slot_start }
    if (op === 'password') { await http.put('/api/auth/password', data); dialog.value = false; auth.logout(); await router.push('/login'); return }
    if (op === 'profile') await http.put('/api/resident/profile', data)
    else if (['precheck', 'complete', 'not-vaccinated', 'no-show'].includes(op)) await http.post(`/api/appointments/${id.appointment_id}/${op}`, data)
    else if (op === 'service-price') await http.put(`/api/shifts/${id.shift_id}/service-price`, data)
    else if (op === 'settlement-reference') await http.put(`/api/appointments/${id.appointment_id}/settlement-reference`, data)
    else if (op === 'nurses') await http.put(`/api/nurses/${id.nurse_id}`, data)
    else if (id) await http.put(`/api/${op}/${id[op === 'vaccines' ? 'vaccine_id' : op === 'rooms' ? 'room_id' : 'shift_id']}`, data)
    else await http.post('/api/' + op, data)
    dialog.value = false; ElMessage.success('已保存'); await load()
  } finally { saving.value = false }
}
async function action(op, row) {
  try {
    if (op === 'book') {
      await ElMessageBox.confirm(`确认预约${row.vaccine_name}，${show(row.starts_at)}，${row.location_snapshot}，每人服务价格${price(row.service_price)}（费用由系统外部结算）？`, '本人预约')
      const { data } = await http.post('/api/appointments', { shift_id: row.shift_id, request_key: crypto.randomUUID() })
      clearBookingHint()
      pendingBookingId = data?.appointment_id == null ? null : String(data.appointment_id)
      await router.push('/console/appointments')
      return
    }
    if (op === 'enabled') { await ElMessageBox.confirm(`确认${row.enabled ? '停用' : '启用'}？`); await http.put(`/api/${section.value}/${row.user_id || row.vaccine_id || row.room_id}/enabled`, { enabled: !row.enabled }) }
    if (op === 'publish') { await ElMessageBox.confirm('发布后将冻结班次并预留库存，确认发布？'); await http.post(`/api/shifts/${row.shift_id}/publish`) }
    if (op === 'delete') { await ElMessageBox.confirm('确认删除本人草稿？'); await http.delete(`/api/shifts/${row.shift_id}`) }
    if (['cancelShift', 'cancel', 'not-vaccinated'].includes(op)) {
      const { value } = await ElMessageBox.prompt('请填写原因', '确认办理', { inputValidator: value => !!value?.trim() || '原因不能为空' })
      await http.post(op === 'cancelShift' ? `/api/shifts/${row.shift_id}/cancel` : `/api/appointments/${row.appointment_id}/${op}`, { reason: value })
    }
    if (op === 'end') { await ElMessageBox.confirm('确认已核对实际服务？未登记结果的预约保留为超时未处理，未使用预留将释放；护士可后续补录。'); await http.post(`/api/shifts/${row.shift_id}/end`, { service_checked: true }) }
    await load()
  } catch (error) { if (error === 'cancel' || error === 'close') return; /* API errors are displayed by http. */ }
}
async function createFromTimetable(data) { await router.push('/console/shifts'); await load(); await open('shifts'); Object.assign(form, data) }
watch(capacityLimit, limit => { if (operation.value === 'shifts' && limit > 0 && form.capacity > limit) form.capacity = limit })
function logout() { auth.logout(); router.push('/login') }
watch(section, () => { if (section.value !== 'appointments') clearBookingHint(); rows.value = []; detail.value = null; Object.assign(filters, { q: '', from: '', to: '', status: '', service_category: '', room_id: '' }); load() })
onMounted(async () => { institution.value = (await http.get('/api/institution')).data; timetable.value = (await http.get('/api/timetable-slots')).data; if (auth.role !== 'WAREHOUSE_ADMIN') rooms.value = (await http.get('/api/rooms')).data; await load() })
</script>
<template>
  <div class="simple-shell" :class="{ 'resident-shell': isResident, 'staff-shell': !isResident }">
    <aside><router-link to="/" class="console-brand"><span class="console-brand-mark"><BrandMark /></span><span><h2>疫苗服务</h2><small>VACCINATION CARE</small></span></router-link><p class="account-caption">{{ states[auth.role] }} · {{ auth.realName || auth.username }}</p><div class="nav-caption">{{ isResident ? '我的服务' : '业务工作台' }}</div><nav aria-label="服务导航"><router-link v-for="m in menu" :key="m[0]" :to="'/console/' + m[0]"><AppIcon :name="isResident ? residentIcons[m[0]] : menuIcons[m[0]]" />{{ m[1] }}<span v-if="isResident" class="nav-arrow" aria-hidden="true">›</span></router-link></nav><router-link v-if="isResident" to="/" class="resident-home-link">返回服务主页 ↗</router-link><div class="account-actions"><el-button type="primary" @click="open('password')">修改密码</el-button><el-button type="info" @click="logout">退出</el-button></div></aside>
    <main v-loading="busy"><span v-if="isResident" class="booking-announcement" role="status" aria-live="polite" aria-atomic="true">{{ bookingAnnouncement }}</span><div v-if="isResident" class="resident-topline"><span>居民服务中心 <b>/</b> {{ title }}</span><span class="resident-greeting">您好，{{ auth.realName || auth.username }}</span></div><div v-else class="staff-topline"><span>{{ institution.name || '疫苗服务' }}<b>/</b>{{ title }}</span><span class="staff-identity"><el-tag size="small" type="primary" effect="plain">{{ states[auth.role] }}</el-tag>{{ auth.realName || auth.username }}</span></div><header :key="section"><h1>{{ title }}</h1><p>{{ isResident ? residentIntro[section] : staffIntro[section] }}</p></header>
      <div v-if="!isResident || section === 'profile'" class="toolbar"><el-button v-if="canCreate" type="primary" @click="open(section)">{{ { rooms: '新增接种室', accounts: '创建内部账号', vaccines: '新增疫苗批次', receipts: '确认入库', shifts: '创建班次' }[section] }}</el-button><el-button v-if="section === 'profile'" type="primary" @click="open('profile')">编辑本人资料</el-button><el-button :type="isResident ? 'primary' : 'default'" @click="load">刷新</el-button><span v-if="!isResident && !['summary','nurse-profile'].includes(section)" class="staff-record-count">当前 {{ rows.length }} 条记录</span></div>
      <p v-if="section === 'appointments' && !isResident" class="hint">请及时登记现场结果。超时未处理不等于爽约；所属护士应核实后确认爽约。晚登记须填写实际时间与原因，即使班次已关闭也可补录；结果终态不能直接覆盖。</p>
      <el-form v-if="['shifts','appointments','catalogue'].includes(section)" inline class="filters" @submit.prevent="load"><div class="filter-fields" :class="{ 'with-status': section !== 'catalogue' && !(section === 'shifts' && isResident) }"><el-form-item label="关键词" class="filter-keyword"><el-input v-model="filters.q" placeholder="搜索疫苗名称 / 批次" clearable maxlength="100" /></el-form-item><el-form-item label="接种室" class="filter-room"><el-select v-model="filters.room_id" clearable placeholder="全部接种室" ><el-option v-for="r in rooms" :key="r.room_id" :value="r.room_id" :label="r.name" /></el-select></el-form-item><el-form-item label="服务起日"><el-date-picker v-model="filters.from" placeholder="开始日期" value-format="YYYY-MM-DD" /></el-form-item><el-form-item label="服务止日"><el-date-picker v-model="filters.to" placeholder="结束日期" value-format="YYYY-MM-DD" /></el-form-item><el-form-item v-if="section !== 'catalogue' && !(section === 'shifts' && auth.role === 'RESIDENT')" label="状态" class="filter-status"><el-select v-model="filters.status" clearable placeholder="全部状态" ><el-option v-for="s in section === 'shifts' ? ['DRAFT','PUBLISHED','CANCELLED','ENDED'] : ['BOOKED','COMPLETED','RESIDENT_CANCELLED','INSTITUTION_CANCELLED','NOT_VACCINATED','UNHANDLED','NO_SHOW']" :key="s" :value="s" :label="states[s]" /></el-select></el-form-item></div><div class="filter-actions"><el-button type="primary" native-type="submit">查询</el-button><el-button v-if="isResident" @click="resetFilters">重置</el-button><el-button v-if="isResident" @click="load">刷新</el-button></div></el-form>
      <p v-if="section === 'shifts' && !isResident" class="hint">每室一个服务位置：每班60分钟，同室班间至少15分钟，推荐放号8人；不同室可并行；同一护士不可跨室同时排班。班次人数指该时段依次服务总人数，库存由全机构共享。</p>
      <p v-if="section === 'inventory-check'" class="hint">已使用数量按本批次已完成接种的预约统计，每次完成计1剂；取消、未接种、爽约及超时未处理不计入。</p>
      <p v-if="section === 'appointments'" class="hint">预约费用为预约时快照；模拟结算单编号仅作关联，不代表已付款，实际收退款在系统外完成。</p>
      <ShiftTimetable v-if="section === 'timetable'" @create="createFromTimetable" @book="row => action('book', row)" /><DemoTimeConsole v-else-if="section === 'clock'" /><template v-else-if="isResident && section === 'shifts'"><div class="results-heading"><h2>选择接种班次 <span>{{ rows.length }} 个班次</span></h2><span>当前查询共 {{ availableSeats }} 个余位 · 北京时间</span></div><div class="resident-slots"><article v-for="row in rows" :key="row.shift_id" class="booking-card"><div class="booking-card-top"><span class="category-label">疫苗接种</span><span class="availability" :class="{ full: row.remaining <= 0 }"><i></i>{{ row.remaining > 0 ? '可预约 · 剩余 ' + row.remaining + ' 位' : '名额已满' }}</span></div><h3>{{ row.vaccine_name }}</h3><p class="batch-label">批次 {{ row.batch_no }}</p><div class="slot-schedule"><div class="slot-date"><strong>{{ slotDate(row.starts_at) }}</strong><span>{{ slotWeek(row.starts_at) }}</span></div><div class="slot-hours"><AppIcon name="shifts" /><strong>{{ slotTime(row.starts_at) }} – {{ slotTime(row.ends_at) }}</strong><span>{{ String(row.starts_at || '').slice(0,4) }} 年 · 北京时间</span></div></div><div class="slot-meta"><p><AppIcon name="institutions" />{{ row.location_snapshot }}</p><p><AppIcon name="nurses" />接种护士：{{ row.nurse_name }}</p><p>每人服务价格：{{ price(row.service_price) }}（系统外部结算）</p></div><div class="booking-card-bottom"><el-button text @click="detail = row">班次详情</el-button><el-button type="primary" :disabled="row.remaining <= 0" @click="action('book', row)">{{ row.remaining > 0 ? '本人预约' : '名额已满' }}<span class="button-arrow" aria-hidden="true">→</span></el-button></div></article></div><el-empty v-if="!busy && !rows.length" description="当前条件下暂无可约班次，试试其他日期吧"><el-button @click="resetFilters">清除筛选</el-button></el-empty></template>
      <template v-else-if="isResident && section === 'appointments'"><div class="results-heading"><h2>我的预约 <span>{{ rows.length }} 条记录</span></h2><span>查看预约详情与接种结果</span></div><div class="resident-appointments"><article v-for="row in rows" :key="row.appointment_id" :ref="element => setAppointmentCard(row.appointment_id, element)" class="appointment-card" :class="{ 'is-recent-booking': recentAppointmentId === String(row.appointment_id) }" tabindex="-1"><div class="appointment-head"><div class="appointment-reference"><span>预约号 {{ row.appointment_no }}</span><span v-if="recentAppointmentId === String(row.appointment_id)" class="recent-booking-label"><span aria-hidden="true">✓</span> 刚刚预约成功</span></div><el-tag :type="row.status === 'BOOKED' ? 'primary' : row.status === 'COMPLETED' ? 'success' : 'info'">{{ states[row.status] || row.status }}</el-tag></div><div class="appointment-body"><span class="appointment-symbol"><AppIcon name="appointments" /></span><div><h3>{{ row.vaccine_name }}</h3><p>{{ show(row.starts_at) }} · {{ row.scheduled_nurse }}</p><p v-if="row.location_snapshot">{{ row.location_snapshot }}</p><p>预约费用：{{ price(row.service_price_snapshot) }}（预约时快照）</p><p>模拟结算单：{{ row.settlement_reference || '未关联' }}（不代表已付款）</p><p v-if="row.actual_time">接种时间：{{ show(row.actual_time) }}</p></div><div class="appointment-actions"><el-button @click="detail = row">查看详情</el-button><el-button v-if="row.status === 'BOOKED'" type="danger" plain @click="action('cancel', row)">取消预约</el-button></div></div></article></div><el-empty v-if="!busy && !rows.length" description="暂无匹配的预约记录"><el-button type="primary" @click="router.push('/console/shifts')">去预约接种</el-button></el-empty></template>
      <div v-else-if="section === 'catalogue'" class="catalogue"><el-card v-for="v in rows" :key="v.vaccine_id"><span class="category-label">{{ states[v.service_category] }}</span><h3>{{ v.name }}</h3><p>{{ v.specification }} · 批次 {{ v.batch_no }}</p><p>效期 {{ show(v.expiry_date) }} · 余位 {{ v.remaining }}</p><p v-if="!v.available_shifts.length">暂无可约班次</p><div v-for="s in v.available_shifts" :key="s.shift_id" class="slot"><p>{{ show(s.starts_at) }} · {{ s.nurse_name }} · 余位{{ s.remaining }}</p><p>{{ s.location_snapshot }}</p><p>每人服务价格：{{ price(s.service_price) }}（系统外部结算）</p><el-button type="primary" :disabled="s.remaining <= 0" @click="action('book', { ...s, vaccine_name: v.name })">本人预约</el-button></div></el-card><el-empty v-if="!rows.length" description="暂无匹配疫苗" /></div>
      <el-descriptions v-else-if="['profile','nurse-profile','summary'].includes(section)" border :column="1"><el-descriptions-item v-for="(value,key) in rows[0] || {}" :key="key" :label="labels[key] || ({ accounts:'账号数',nurses:'护士数',vaccines:'疫苗批次数',receipts:'入库数',shifts:'班次数',appointments:'预约数',completed:'已完成数' }[key]) || key">{{ show(value, key) }}</el-descriptions-item></el-descriptions>
      <el-table v-else :data="rows" :size="isResident ? 'default' : 'small'" :border="isResident" empty-text="暂无记录"><el-table-column v-for="key in columns" :key="key" :label="labels[key]" :align="numericColumns.includes(key) ? 'right' : 'left'" :min-width="['starts_at','ends_at','actual_time','received_at','appointment_no','location_snapshot'].includes(key) ? 170 : numericColumns.includes(key) ? (['used_quantity','service_price','service_price_snapshot'].includes(key) ? 150 : 80) : key === 'vaccine_name' ? 160 : 110"><template #default="{ row }"><el-tag v-if="['status','precheck_result','enabled','role'].includes(key) && row[key] != null && row[key] !== ''" size="small" effect="light" :type="key === 'enabled' ? (row.enabled ? 'success' : 'info') : tagType(row[key])">{{ key === 'enabled' ? (row.enabled ? '启用' : '停用') : show(row[key]) }}</el-tag><span v-else :class="{ 'stock-discrepancy': ['physical_difference','reserved_difference'].includes(key) && Number(row[key]) !== 0 }">{{ show(row[key], key) }}</span></template></el-table-column><el-table-column label="操作" :min-width="isResident ? 260 : 210" fixed="right"><template #default="{ row }"><div class="row-actions">
        <el-button :text="!isResident" type="primary" @click="detail = row">详情</el-button>
        <template v-if="section === 'rooms' && auth.role === 'SUPER_ADMIN'"><el-button type="primary" @click="open('rooms', row)">编辑接种室</el-button><el-button :type="row.enabled ? 'danger' : 'success'" @click="action('enabled', row)">{{ row.enabled ? '停用' : '启用' }}</el-button></template>
        <template v-if="section === 'accounts' && ['NURSE','SCHEDULER','WAREHOUSE_ADMIN'].includes(row.role)"><el-button :text="!isResident" :type="row.enabled ? 'danger' : 'success'" @click="action('enabled', row)">{{ row.enabled ? '停用' : '启用' }}</el-button></template>
        <el-button :text="!isResident" v-if="section === 'nurses' && auth.role === 'SUPER_ADMIN'" type="primary" @click="open('nurses', row)">编辑资料</el-button>
        <template v-if="section === 'vaccines' && ['WAREHOUSE_ADMIN','SUPER_ADMIN'].includes(auth.role)"><el-button :text="!isResident" type="primary" @click="open('vaccines', row)">编辑批次</el-button><el-button :text="!isResident" :type="row.enabled ? 'danger' : 'success'" @click="action('enabled', row)">{{ row.enabled ? '停用' : '启用' }}</el-button></template>
        <el-button v-if="section === 'shifts' && ['SCHEDULER','SUPER_ADMIN'].includes(auth.role) && ['DRAFT','PUBLISHED'].includes(row.status) && String(row.starts_at) > beijingNow() && (auth.role === 'SUPER_ADMIN' || row.scheduler_user_id === auth.user_id)" type="primary" @click="open('service-price', row)">调整价格</el-button>
        <el-button v-if="section === 'appointments' && ['SCHEDULER','SUPER_ADMIN'].includes(auth.role)" type="primary" @click="open('settlement-reference', row)">结算单关联</el-button>
        <template v-if="section === 'shifts' && ['SCHEDULER','SUPER_ADMIN'].includes(auth.role)"><template v-if="row.status === 'DRAFT' && (auth.role === 'SUPER_ADMIN' || row.scheduler_user_id === auth.user_id)"><el-button :text="!isResident" type="primary" @click="open('shifts', row)">编辑</el-button><el-button :text="!isResident" type="success" @click="action('publish', row)">发布</el-button><el-button :text="!isResident" type="danger" @click="action('delete', row)">删除</el-button></template><template v-if="row.status === 'PUBLISHED'"><el-button :text="!isResident" type="danger" @click="action('cancelShift', row)">机构取消</el-button><el-button :text="!isResident" type="primary" @click="action('end', row)">核对结束</el-button></template></template>
        <el-button :text="!isResident" v-if="section === 'shifts' && auth.role === 'RESIDENT'" type="success" :disabled="row.remaining <= 0" @click="action('book', row)">本人预约</el-button>
        <el-button :text="!isResident" v-if="section === 'appointments' && ['RESIDENT','SUPER_ADMIN'].includes(auth.role) && row.status === 'BOOKED'" type="danger" @click="action('cancel', row)">取消预约</el-button>
        <template v-if="section === 'appointments' && ['NURSE','SUPER_ADMIN'].includes(auth.role) && ['BOOKED','UNHANDLED'].includes(row.status)"><el-button :text="!isResident" v-if="!row.precheck_result" type="primary" @click="open('precheck', row)">核查</el-button><el-button :text="!isResident" v-if="row.precheck_result === 'PASS'" type="success" @click="open('complete', row)">完成接种</el-button><el-button :text="!isResident" type="danger" @click="open('not-vaccinated', row)">登记未种</el-button><el-button v-if="auth.role === 'NURSE' && !row.precheck_result" type="warning" @click="open('no-show', row)">确认爽约</el-button></template>
      </div></template></el-table-column></el-table>
      <details v-if="isResident" class="resident-help">
        <summary>接种机构与预约说明</summary>
        <div class="resident-help-body">
          <p><strong>{{ institution.name || '接种服务机构' }}</strong><span v-if="institution.address"> · {{ institution.address }}</span></p>
          <p v-if="institution.phone">咨询电话：<a :href="'tel:' + institution.phone">{{ institution.phone }}</a></p>
          <p>请核对疫苗、时间和接种室后预约，按预约时间携带本人有效证件到场。如行程有变，请及时在「我的预约与结果」中办理取消。</p>
        </div>
      </details>
    </main>
    <el-dialog v-model="dialog" :title="dialogTitle" width="min(680px,95vw)" destroy-on-close><el-form ref="formRef" :model="form" label-position="top" @submit.prevent="save"><el-form-item v-for="f in visibleFields" :key="f.key" :label="f.label" :prop="f.key" :rules="f.required ? [{ required:true, message:'请填写' + f.label }] : []"><el-select v-if="f.kind === 'select'" v-model="form[f.key]" style="width:100%"><el-option v-for="o in f.options" :key="o.value" :value="o.value" :label="o.label" /></el-select><el-date-picker v-else-if="['date','datetime'].includes(f.kind)" v-model="form[f.key]" :type="f.kind" :value-format="f.kind === 'date' ? 'YYYY-MM-DD' : 'YYYY-MM-DDTHH:mm:ss'" style="width:100%" /><el-input-number v-else-if="f.kind === 'money'" v-model="form[f.key]" :min="0" :max="99999999.99" :precision="2" :step="0.01" /><el-input-number v-else-if="f.kind === 'number'" v-model="form[f.key]" :min="1" :max="operation === 'shifts' && form.room_id && form.vaccine_id ? Math.max(capacityLimit,1) : 10000000" /><el-input v-else v-model="form[f.key]" :type="f.kind === 'password' ? 'password' : 'text'" :show-password="f.kind === 'password'" :maxlength="f.kind === 'password' ? 72 : 300" /></el-form-item><p v-if="operation === 'shifts'" class="hint">选定接种室和疫苗后可见容量上限：{{ form.vaccine_id && form.room_id ? capacityLimit : '请先选接种室与疫苗批次' }}（接种室每班上限与可用库存的较小值）。推荐放号8人，可按上限调整。只选服务日期和课表时段，每班60分钟；同室、同护士及居民已有预约之间至少间隔15分钟，开始须晚于系统业务时间。</p><p v-if="['shifts','service-price','settlement-reference'].includes(operation)" class="hint">价格单位为人民币元。已有预约保留预约时费用；模拟结算单编号仅作外部关联，不表示已付款。实际收退款、采购成本及经营费用核算均在系统外完成。</p><p v-if="operation === 'vaccines'" class="hint">一条记录对应一个具体批次，入库后不能覆盖名称、规格、批号、生产企业、持有人、效期或类别。库存只能由入库、发布、接种和班次关闭变化。</p><el-button type="primary" native-type="submit" :loading="saving">保存</el-button><el-button type="info" @click="dialog = false">返回</el-button></el-form></el-dialog>
    <el-dialog :model-value="!!detail" title="业务详情" width="min(900px,95vw)" @close="detail = null"><el-descriptions v-if="detail" border :column="1"><el-descriptions-item v-for="(value,key) in detail" :key="key" :label="labels[key] || key">{{ show(value, key) }}</el-descriptions-item></el-descriptions></el-dialog>
  </div>
</template>
<style scoped>
.simple-shell{display:grid;grid-template-columns:230px minmax(0,1fr);min-height:100vh;background:#f4f7f5}aside{padding:32px 22px;background:#153e35;color:white}aside p{font-size:13px;line-height:1.8;color:#c6dbd3}nav{display:grid;gap:10px;margin:30px 0}nav a{padding:13px 16px;color:#dbeae1;text-decoration:none;border-radius:8px}nav a.router-link-active{background:#2f6552;color:white}aside .el-button{margin:6px 6px 6px 0}main{padding:32px;min-width:0}h1{font-size:27px}header p,.hint{color:#647970;line-height:1.8;font-size:13px}.toolbar{display:flex;gap:10px;margin:24px 0}.filters{padding:18px;background:white;margin-bottom:20px}.filters .el-date-editor{width:155px}.row-actions{display:flex;flex-wrap:wrap;gap:8px}.row-actions .el-button{margin:0;border:0;font-weight:600}.catalogue{display:grid;grid-template-columns:repeat(auto-fit,minmax(310px,1fr));gap:20px}.slot{border-top:1px solid #dbe5de;padding:12px 0}.catalogue p{font-size:13px;color:#526b61}@media(max-width:850px){.simple-shell{grid-template-columns:1fr}aside{padding:18px}nav{display:flex;flex-wrap:wrap;margin:12px 0}main{padding:18px}}
</style>
