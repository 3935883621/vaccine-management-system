<script setup>
import { computed, onMounted, ref } from 'vue'
import http from '../api/http'
import { useAuthStore } from '../stores/auth'
const auth = useAuthStore(), emit = defineEmits(['create', 'book'])
const day = ref(''), rooms = ref([]), shifts = ref([]), slots = ref([]), loading = ref(false), detail = ref(null), businessNow = ref('')
const manage = computed(() => ['SUPER_ADMIN','SCHEDULER'].includes(auth.role))
const status = { DRAFT:'草稿', PUBLISHED:'已发布', ENDED:'已结束', CANCELLED:'机构取消' }
const price = value => '¥' + Number(value ?? 0).toFixed(2)
const at = (date, time) => `${date}T${time}:00`
const entries = (room, slot) => shifts.value.filter(s => s.room_id === room.room_id && s.starts_at === at(day.value, slot.start) && s.ends_at === at(day.value, slot.end))
const legacy = computed(() => shifts.value.filter(s => !slots.value.some(slot => s.starts_at === at(day.value,slot.start) && s.ends_at === at(day.value,slot.end))))
const blocked = (room, slot) => shifts.value.some(s => s.room_id === room.room_id && ['PUBLISHED','ENDED'].includes(s.status) && Date.parse(s.starts_at+'+08:00') < Date.parse(at(day.value,slot.end)+'+08:00')+15*60000 && Date.parse(s.ends_at+'+08:00') > Date.parse(at(day.value,slot.start)+'+08:00')-15*60000)
async function load() {
  if (!day.value) return
  loading.value = true
  try { shifts.value = (await http.get('/api/shifts', { params: { from:day.value,to:day.value } })).data }
  finally { loading.value = false }
}
async function move(delta) { day.value = new Date(Date.parse(day.value+'T12:00:00Z')+delta*86400000).toISOString().slice(0,10);await load() }
onMounted(async () => {
  const [r, t, b] = await Promise.all([http.get('/api/rooms'), http.get('/api/timetable-slots'),http.get('/api/business-time')])
  rooms.value = r.data; slots.value = t.data.slots; businessNow.value = b.data.business_time; day.value = b.data.business_time.slice(0,10);await load()
})
</script>
<template>
  <section v-loading="loading" class="timetable">
    <div class="timetable-toolbar"><el-button @click="move(-1)">前一天</el-button><el-date-picker v-model="day" value-format="YYYY-MM-DD" :clearable="false" @change="load" /><el-button @click="move(1)">后一天</el-button><el-button type="primary" @click="load">刷新课表</el-button></div>
    <p v-if="auth.role !== 'RESIDENT'">每日固定课表 · 每班60分钟 · 班间至少15分钟 · 推荐放号8人（以接种室上限和库存为准）。不同室、不同护士可并行。</p>
    <div class="timetable-scroll"><table><thead><tr><th>时段（北京时间）</th><th v-for="room in rooms" :key="room.room_id">{{ room.name }}<small>{{ room.location }} · 上限{{ room.max_shift_capacity }}人{{ room.enabled ? '' : ' · 停用' }}</small></th></tr></thead><tbody><tr v-for="slot in slots" :key="slot.start"><th>{{ slot.label }}</th><td v-for="room in rooms" :key="room.room_id"><article v-for="s in entries(room,slot)" :key="s.shift_id" class="timetable-shift"><strong>{{ s.vaccine_name }}</strong><span>{{ s.nurse_name }} · {{ status[s.status] || '可预约' }}</span><span>余位{{ s.remaining }} / {{ s.capacity }}人</span><span>每人服务价格：{{ price(s.service_price) }}（外部结算）</span><el-button type="primary" @click="detail=s">详情</el-button><el-button v-if="auth.role === 'RESIDENT'" type="success" :disabled="s.remaining <= 0" @click="emit('book',s)">本人预约</el-button></article><el-button v-if="manage && room.enabled && !blocked(room,slot)" :disabled="at(day,slot.start) <= businessNow" type="primary" @click="emit('create',{ room_id:room.room_id,service_date:day,slot_start:slot.start })">安排班次</el-button><span v-else-if="!entries(room,slot).length" class="empty-slot">{{ blocked(room,slot) ? '时段占用或间隔不足' : '暂无班次' }}</span></td></tr></tbody></table></div>
    <div v-if="legacy.length" class="legacy"><h3>旧版非课表时段（保留历史及既有预约办理）</h3><p v-for="s in legacy" :key="s.shift_id">{{ s.room_name }} · {{ s.vaccine_name }} · {{ s.starts_at.replace('T',' ') }}—{{ s.ends_at.slice(11,19) }} · {{ status[s.status] }}</p></div>
    <p v-if="auth.role === 'RESIDENT'" class="timetable-note">按所选日期查看班次，时间均为北京时间；请按班次显示的接种室到场。</p>
    <el-dialog :model-value="!!detail" title="班次详情" @close="detail=null"><el-descriptions v-if="detail" :column="1" border><el-descriptions-item label="疫苗">{{ detail.vaccine_name }}</el-descriptions-item><el-descriptions-item label="接种室">{{ detail.location_snapshot || detail.room_name }}</el-descriptions-item><el-descriptions-item label="护士">{{ detail.nurse_name }}</el-descriptions-item><el-descriptions-item label="开始">{{ detail.starts_at }}</el-descriptions-item><el-descriptions-item label="结束">{{ detail.ends_at }}</el-descriptions-item><el-descriptions-item label="每人服务价格">{{ price(detail.service_price) }}（系统外部结算）</el-descriptions-item><el-descriptions-item label="余位">{{ detail.remaining }} / {{ detail.capacity }}</el-descriptions-item></el-descriptions></el-dialog>
  </section>
</template>
<style scoped>
.timetable-toolbar{display:flex;align-items:center;gap:10px;flex-wrap:wrap;margin-bottom:18px}.timetable-toolbar .el-button{margin:0}.timetable-toolbar :deep(.el-date-editor){height:36px}.timetable-toolbar :deep(.el-input__wrapper){min-height:36px}.timetable p{font-size:13px;line-height:1.8;color:#607469}.timetable-scroll{overflow:auto}table{border-collapse:collapse;width:100%;background:white}th,td{border:1px solid #dce5df;padding:16px;min-width:180px;text-align:left;vertical-align:top}th{background:#edf3ee;color:#244e3f}small{display:block;font-weight:400;margin-top:6px}.timetable-shift{display:flex;flex-wrap:wrap;gap:8px;margin-bottom:12px}.timetable-shift strong,.timetable-shift span{width:100%;font-size:13px}.timetable-shift .el-button{margin:0}.empty-slot{font-size:13px;color:#74877c}.legacy{margin-top:22px}
</style>
