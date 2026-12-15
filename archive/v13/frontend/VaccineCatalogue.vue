<script setup>
import { onMounted, reactive, ref } from 'vue'
import http from '../api/http'
const emit = defineEmits(['book'])
const filters = reactive({ q: '', service_category: '', room_id: '', from: '', to: '', only_available: false, page: 1, page_size: 12 })
const items = ref([]), total = ref(0), rooms = ref([]), busy = ref(false), selected = ref(null), detail = ref(false)
const money = value => value == null ? '暂无已发布价格' : '¥' + Number(value).toFixed(2)
const time = value => String(value || '').replace('T', ' ').slice(0, 19)
async function load(reset = false) {
  if (reset) filters.page = 1
  busy.value = true
  try { const { data } = await http.get('/api/resident/vaccines', { params: filters }); items.value = data.items; total.value = data.total; rooms.value = data.rooms }
  finally { busy.value = false }
}
async function show(item) {
  selected.value = (await http.get(`/api/resident/vaccines/${item.vaccine_id}`, { params: filters })).data
  detail.value = true
}
function book(row) { detail.value = false; emit('book', row) }
onMounted(() => load())
defineExpose({ reload: () => load() })
</script>
<template>
  <div v-loading="busy">
    <el-form inline class="catalogue-filters"><el-form-item label="疫苗关键词"><el-input v-model="filters.q" placeholder="名称或规格" maxlength="100" clearable @keyup.enter="load(true)" /></el-form-item><el-form-item label="服务类别"><el-select v-model="filters.service_category" clearable style="width:145px"><el-option label="免疫规划" value="PROGRAM" /><el-option label="非免疫规划" value="NON_PROGRAM" /></el-select></el-form-item><el-form-item label="接种室"><el-select v-model="filters.room_id" clearable style="width:170px"><el-option v-for="room in rooms" :key="room.room_id" :value="room.room_id" :label="room.name" /></el-select></el-form-item><el-form-item label="服务起日"><el-date-picker v-model="filters.from" value-format="YYYY-MM-DD" style="width:150px" /></el-form-item><el-form-item label="服务止日"><el-date-picker v-model="filters.to" value-format="YYYY-MM-DD" style="width:150px" /></el-form-item><el-form-item><el-checkbox v-model="filters.only_available">仅看可预约</el-checkbox></el-form-item><el-button type="primary" @click="load(true)">查询疫苗</el-button></el-form>
    <p class="explanation">查询疫苗后选择具体班次，核对费用、护士和接种室。价格随已发布班次而定；有库存不代表有可约号源。</p>
    <el-empty v-if="!busy && !items.length" description="未找到匹配疫苗，请调整查询条件" />
    <div class="vaccine-grid"><el-card v-for="item in items" :key="item.vaccine_id"><h3>{{ item.name }}</h3><p>{{ item.specification }}</p><p>{{ item.service_categories.map(c => c === 'PROGRAM' ? '免疫规划' : '非免疫规划').join(' / ') || '暂无服务类别' }}</p><p>{{ item.available_shift_count ? `${item.available_shift_count}个可约班次 · 共${item.remaining}个余位` : '暂无可约班次' }}</p><strong>{{ item.price_from == null ? '暂无已发布价格' : Number(item.price_from) === Number(item.price_to) ? money(item.price_from) : `${money(item.price_from)}—${money(item.price_to)}` }}</strong><div class="card-actions"><el-button type="primary" @click="show(item)">查看疫苗与班次</el-button></div></el-card></div>
    <el-pagination v-if="total" v-model:current-page="filters.page" :page-size="filters.page_size" :total="total" layout="prev, pager, next, total" @current-change="load()" />
  </div>
  <el-dialog v-model="detail" :title="selected?.name || '疫苗与可约班次'" width="min(1200px, 96vw)"><template v-if="selected"><p class="explanation">{{ selected.specification }}。以下是符合当前筛选条件的已发布班次；预约后须在所示截止时间内支付20%预付款，默认最长15分钟。</p><el-table :data="selected.available_shifts" border empty-text="当前条件暂无可约班次"><el-table-column prop="manufacturer" label="生产企业" min-width="130" /><el-table-column prop="batch_no" label="批号" min-width="130" /><el-table-column label="开始时间" min-width="180"><template #default="{ row }">{{ time(row.starts_at) }}</template></el-table-column><el-table-column prop="staff_name" label="接种护士" min-width="130" /><el-table-column prop="room_name" label="接种室" min-width="140" /><el-table-column prop="room_location" label="院内位置" min-width="180" /><el-table-column label="总费用"><template #default="{ row }">{{ money(Number(row.vaccine_fee) + Number(row.service_fee)) }}</template></el-table-column><el-table-column prop="price_basis" label="收费/免费依据" min-width="180" /><el-table-column prop="remaining" label="余位" /><el-table-column label="操作" width="120" fixed="right"><template #default="{ row }"><el-button type="primary" :disabled="row.remaining <= 0" @click="book(row)">{{ row.remaining > 0 ? '本人预约' : '已约满' }}</el-button></template></el-table-column></el-table></template></el-dialog>
</template>
<style scoped>.catalogue-filters{padding:20px;background:white;border-radius:10px}.vaccine-grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(260px,1fr));gap:18px;margin:20px 0}.vaccine-grid p,.explanation{color:#708077;font-size:13px;line-height:1.8;margin:12px 0}.vaccine-grid strong{color:#235847}.card-actions{margin-top:18px}:deep(.el-table .el-button){border:0;font-weight:600}</style>
