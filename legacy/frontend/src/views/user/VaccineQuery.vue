<template>
  <el-card shadow="never" style="margin-bottom:18px">
    <span style="margin-right:16px">本次受种者</span>
    <el-select v-model="recipientId" placeholder="请选择受种者" style="min-width:240px"><el-option v-for="r in recipients" :key="r.id" :value="r.id" :label="r.name" /></el-select>
    <router-link to="/user/workflows" style="margin-left:16px">管理监护与代办关系</router-link>
  </el-card>
  <section ref="wizardStart" class="booking-wizard" aria-label="疫苗预约">
    <ol class="booking-guide" aria-label="预约步骤">
      <li v-for="(title, index) in stepTitles" :key="title" :class="{ active: step === index + 1, complete: step > index + 1 }" :aria-current="step === index + 1 ? 'step' : undefined">
        <b>{{ step > index + 1 ? '✓' : index + 1 }}</b><span>{{ title }}</span>
      </li>
    </ol>

    <div v-if="step > 1" class="selection-summary">
      <span><small>已选疫苗</small>{{ selectedVaccine?.name }}</span>
      <span v-if="step === 3"><small>接种机构</small>{{ selectedInstitution?.name }}</span>
    </div>

    <el-card shadow="never" class="step-card">
      <template #header>
        <div class="step-heading">
          <h2 ref="stepHeading" tabindex="-1">{{ stepTitles[step - 1] }}</h2>
          <span>第 {{ step }} / 3 步</span>
        </div>
        <p class="step-description">{{ stepDescriptions[step - 1] }}</p>
      </template>

      <div v-show="step === 1" v-loading="loadingVaccines">
        <el-table ref="vaccineTable" :data="vaccines" row-key="vaccineId" highlight-current-row @current-change="onVaccineChange" max-height="420" empty-text="暂无可预约疫苗">
          <el-table-column label="选择" width="65" align="center">
            <template #default="{ row }"><el-radio :model-value="selectedVaccine?.vaccineId" :value="row.vaccineId" :aria-label="'选择疫苗：' + row.name" @change="vaccineTable.setCurrentRow(row)" /></template>
          </el-table-column>
          <el-table-column prop="name" label="疫苗名称" min-width="200" />
          <el-table-column prop="type" label="类型" min-width="110" />
          <el-table-column label="剂次" width="90"><template #default="{ row }">{{ row.dosesRequired }} 剂</template></el-table-column>
        </el-table>
        <el-descriptions v-if="selectedVaccine" :column="1" border class="details">
          <el-descriptions-item label="预防疾病">{{ selectedVaccine.disease || '暂无' }}</el-descriptions-item>
          <el-descriptions-item label="储存温度">{{ selectedVaccine.storageTempMin ?? '—' }} ～ {{ selectedVaccine.storageTempMax ?? '—' }} ℃</el-descriptions-item>
          <el-descriptions-item label="说明">{{ selectedVaccine.description || '暂无' }}</el-descriptions-item>
        </el-descriptions>
      </div>

      <div v-show="step === 2" v-loading="loadingInst">
        <el-input v-model="institutionFilter" placeholder="按机构名称或地区筛选" aria-label="筛选接种机构" clearable class="filter" @input="clearInstitution" />
        <el-table ref="institutionTable" :data="filteredInstitutions" row-key="institutionId" highlight-current-row @current-change="onInstitutionChange" max-height="420" :empty-text="institutionFilter ? '没有匹配的机构，请调整筛选条件' : '该疫苗暂无可预约机构，可返回选择其他疫苗'">
          <el-table-column label="选择" width="65" align="center">
            <template #default="{ row }"><el-radio :model-value="selectedInstitution?.institutionId" :value="row.institutionId" :aria-label="'选择机构：' + row.name" @change="institutionTable.setCurrentRow(row)" /></template>
          </el-table-column>
          <el-table-column prop="name" label="机构名称" min-width="200" />
          <el-table-column prop="region" label="区域" width="100" />
          <el-table-column prop="address" label="地址" min-width="180" show-overflow-tooltip />
          <el-table-column prop="contactPhone" label="联系电话" width="140" />
          <el-table-column label="可约余量" width="100"><template #default="{ row }"><el-tag size="small" type="success">{{ row.totalQuantity }} 支</el-tag></template></el-table-column>
        </el-table>
      </div>

      <div v-show="step === 3">
        <h3 class="section-title">选择可约班次</h3>
        <el-table ref="shiftTable" :data="shifts" row-key="shiftId" highlight-current-row @current-change="onShiftChange" max-height="420" v-loading="loadingShift" empty-text="暂无可约班次，可返回选择其他接种机构">
          <el-table-column label="选择" width="65" align="center">
            <template #default="{ row }"><el-radio :model-value="selectedShift?.shiftId" :value="row.shiftId" :aria-label="'选择班次：' + row.shiftDate + ' ' + row.startTime + ' ' + row.nurseName" @change="shiftTable.setCurrentRow(row)" /></template>
          </el-table-column>
          <el-table-column prop="shiftDate" label="日期" min-width="120" />
          <el-table-column label="时段" min-width="180"><template #default="{ row }">{{ row.startTime }} - {{ row.endTime }}</template></el-table-column>
          <el-table-column prop="nurseName" label="护士" min-width="120" />
          <el-table-column label="剩余名额" width="100"><template #default="{ row }">{{ row.maxAppointments - row.currentCount }}</template></el-table-column>
        </el-table>
        <div v-if="selectedShift" class="booking-selection">已选班次：{{ selectedShift.shiftDate }} {{ selectedShift.startTime }}–{{ selectedShift.endTime }} · {{ selectedShift.nurseName }}</div>
        <el-collapse class="batch-details">
          <el-collapse-item title="查看批次余量（按有效期先后出库）" name="stocks">
            <el-table :data="batchStocks" size="small" max-height="220" v-loading="loadingBatch">
              <el-table-column prop="batchNo" label="批次号" min-width="180" />
              <el-table-column prop="expiryDate" label="有效期至" width="120" />
              <el-table-column prop="quantity" label="余量" width="90" />
            </el-table>
          </el-collapse-item>
        </el-collapse>
      </div>

      <div class="step-actions">
        <el-button v-if="step > 1" :disabled="booking" @click="goStep(step - 1)">上一步</el-button>
        <p class="step-hint" role="status">{{ selectionHint }}</p>
        <el-button v-if="step === 1" type="primary" :disabled="!selectedVaccine || loadingVaccines" :loading="loadingInst" @click="goStep(2)">下一步：选择机构</el-button>
        <el-button v-else-if="step === 2" type="primary" :disabled="!selectedInstitution || loadingInst" :loading="loadingShift || loadingBatch" @click="goStep(3)">下一步：选择班次</el-button>
        <el-button v-else type="primary" :disabled="!selectedShift || loadingShift || loadingBatch" :loading="booking" @click="onBook">确认预约</el-button>
      </div>
    </el-card>
  </section>
</template>

<script setup>
import { computed, nextTick, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import http from '../../api/http'

const step = ref(1)
const wizardStart = ref(null)
const stepHeading = ref(null)
const vaccineTable = ref(null)
const institutionTable = ref(null)
const shiftTable = ref(null)
const stepTitles = ['选择疫苗', '选择机构', '选择班次并预约']
const stepDescriptions = ['选择您需要预约的疫苗，查看信息后继续。', '选择接种机构，可按名称或地区筛选。', '选择合适的接种班次，核对信息后确认预约。']
const selectionHint = computed(() => {
  if (step.value === 1) return selectedVaccine.value ? '已选：' + selectedVaccine.value.name : '请先选择一种疫苗'
  if (step.value === 2) return selectedInstitution.value ? '已选：' + selectedInstitution.value.name : '请先选择接种机构'
  return selectedShift.value ? '请核对上方疫苗、机构与班次信息' : '请先选择接种班次'
})

async function goStep(target) {
  if (target < 1 || target > 3 || booking.value) return
  if (target >= 2 && (!selectedVaccine.value || loadingInst.value)) return
  if (target === 3 && (!selectedInstitution.value || loadingShift.value || loadingBatch.value)) return
  step.value = target
  await nextTick()
  stepHeading.value?.focus({ preventScroll: true })
  wizardStart.value?.scrollIntoView({ block: 'start', behavior: 'instant' })
}

const vaccines = ref([])
const institutions = ref([])
const institutionFilter = ref('')
const filteredInstitutions = computed(() => {
  const keyword = institutionFilter.value.trim().toLowerCase()
  return institutions.value.filter(i => `${i.name} ${i.region || ''}`.toLowerCase().includes(keyword))
})

function clearInstitution() {
  institutionTable.value?.setCurrentRow()
  shiftTable.value?.setCurrentRow()
  selectedInstitution.value = null
  selectedShift.value = null
  batchStocks.value = []
  shifts.value = []
}
const batchStocks = ref([])
const shifts = ref([])
const selectedVaccine = ref(null)
const selectedInstitution = ref(null)
const selectedShift = ref(null)
const loadingVaccines = ref(false)
const loadingInst = ref(false)
const loadingBatch = ref(false)
const loadingShift = ref(false)
const booking = ref(false)

const recipients = ref([])
const recipientId = ref(null)
onMounted(async () => {
  const r = await http.get('/api/workflow/recipients')
  recipients.value = r.data.filter(x => x.status === 'ACTIVE')
  recipientId.value = recipients.value[0]?.id
  await loadVaccines()
})

async function loadVaccines() {
  loadingVaccines.value = true
  try {
    const res = await http.get('/api/user/vaccines')
    vaccines.value = res.data
  } finally {
    loadingVaccines.value = false
  }
}

async function onVaccineChange(row) {
  if (row?.vaccineId === selectedVaccine.value?.vaccineId) return
  institutionFilter.value = ''
  institutions.value = []
  clearInstitution()
  selectedVaccine.value = row
  selectedInstitution.value = null
  selectedShift.value = null
  batchStocks.value = []
  shifts.value = []
  if (!row) return
  loadingInst.value = true
  try {
    const res = await http.get('/api/user/institutions')
    // 组合隐藏：仅展示该疫苗有可出库库存的机构
    institutions.value = res.data
      .filter((i) => i.availableVaccines?.some((v) => v.vaccineId === row.vaccineId))
      .map((i) => ({
        ...i,
        totalQuantity: i.availableVaccines.find((v) => v.vaccineId === row.vaccineId)?.totalQuantity || 0,
      }))
  } finally {
    loadingInst.value = false
  }
}

async function onInstitutionChange(row) {
  shiftTable.value?.setCurrentRow()
  selectedInstitution.value = row
  selectedShift.value = null
  batchStocks.value = []
  shifts.value = []
  if (!row) return
  loadingBatch.value = true
  loadingShift.value = true
  try {
    const [batchRes, shiftRes] = await Promise.all([
      http.get(`/api/user/institutions/${row.institutionId}/vaccines/${selectedVaccine.value.vaccineId}/batches`),
      http.get('/api/user/shifts', { params: { institutionId: row.institutionId, vaccineId: selectedVaccine.value.vaccineId } }),
    ])
    batchStocks.value = batchRes.data
    shifts.value = shiftRes.data
  } finally {
    loadingBatch.value = false
    loadingShift.value = false
  }
}

function onShiftChange(row) {
  selectedShift.value = row
}

async function onBook() {
  if (!selectedShift.value || !recipientId.value) return
  booking.value = true
  try {
    const res = await http.post('/api/user/appointments', {
      recipientId: recipientId.value,
      vaccineId: selectedVaccine.value.vaccineId,
      shiftId: selectedShift.value.shiftId,
    })
    ElMessage.success(`预约成功，锁定批次：${res.data.batchNo}（第 ${res.data.doseNumber} 剂）`)
    // 刷新班次与余量
    await onInstitutionChange(selectedInstitution.value)
    selectedShift.value = null
  } finally {
    booking.value = false
  }
}
</script>

<style scoped>
.booking-guide { display: flex; align-items: center; list-style: none; padding: 20px 24px; background: #fff; border: 1px solid var(--el-border-color-light); border-radius: 10px; margin-bottom: 20px; }
.booking-guide li { display: flex; align-items: center; gap: 10px; color: #82918e; font-size: 13px; }
.booking-guide li + li::before { content: '›'; color: #b8c7c1; margin: 0 20px; }
.booking-guide b { display: grid; place-items: center; background: #f1f5f3; width: 28px; height: 28px; border-radius: 50%; font-weight: 500; font-size: 12px; flex-shrink: 0; }
.booking-guide .active { color: #16776b; font-weight: 600; }
.booking-guide .active b { background: #16776b; color: #fff; }
.booking-guide .complete b { background: #edf5f2; color: #16776b; }
.selection-summary { display: flex; flex-wrap: wrap; gap: 12px 28px; padding: 0 4px 18px; font-size: 13px; line-height: 1.8; }
.selection-summary small { font-size: 12px; color: #7a8991; margin-right: 10px; }
.step-heading { display: flex; align-items: center; justify-content: space-between; gap: 16px; }
.step-heading h2 { font-size: 17px; font-weight: 600; }
.step-heading > span { font-size: 12px; color: #82918e; font-weight: 400; white-space: nowrap; }
.step-description { color: #7a8991; font-size: 13px; font-weight: 400; margin-top: 7px; }
.section-title { font-size: 14px; font-weight: 600; margin-bottom: 14px; }
.details { margin-top: 20px; }
.filter { max-width: 400px; margin-bottom: 18px; }
.step-actions { display: flex; align-items: center; gap: 16px; border-top: 1px solid var(--el-border-color-lighter); margin-top: 24px; padding-top: 20px; }
.step-hint { flex: 1; color: #7a8991; font-size: 13px; line-height: 1.7; }
.booking-selection { margin-top: 16px; padding: 12px 16px; background: #edf5f2; color: #16776b; border-radius: 7px; font-size: 13px; line-height: 1.8; }
.batch-details { margin-top: 22px; }
.batch-details :deep(.el-collapse-item__title) { color: #6f8179; font-size: 13px; }
.step-card :deep(.el-radio) { margin-right: 0; }
@media (max-width: 600px) {
  .booking-guide { padding: 16px 10px; }
  .booking-guide li { font-size: 11px; gap: 5px; }
  .booking-guide b { width: 22px; height: 22px; }
  .booking-guide li + li::before { margin: 0 5px; }
  .step-actions { flex-wrap: wrap; gap: 12px; }
  .step-hint { flex-basis: 100%; order: -1; }
  .step-actions > .el-button:last-child { margin-left: auto; }
}
</style>
