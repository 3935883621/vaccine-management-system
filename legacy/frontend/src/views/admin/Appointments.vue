<template>
  <el-card shadow="never" header="待接种预约处理">
    <el-table :data="appointments" v-loading="loading">
      <el-table-column prop="recipientName" label="受种者" width="110" />
      <el-table-column prop="vaccineName" label="疫苗" width="140" />
      <el-table-column prop="batchNo" label="锁定批次" width="170" />
      <el-table-column label="班次" width="170">
        <template #default="{ row }">{{ row.shiftDate }} {{ row.startTime }}-{{ row.endTime }}</template>
      </el-table-column>
      <el-table-column prop="nurseName" label="护士" width="100" />
      <el-table-column label="剂次" width="80">
        <template #default="{ row }">第 {{ row.doseNumber }} 剂</template>
      </el-table-column>
      <el-table-column label="操作" width="120" fixed="right">
        <template #default="{ row }">
          <el-button size="small" type="success" :disabled="!row.canConfirm" :title="row.canConfirm ? '' : '仅在预约班次时段内确认；迟录请到业务作业中心提交补录'" :loading="confirmingId === row.appointmentId" @click="onConfirm(row)">
            确认接种
          </el-button>
        </template>
      </el-table-column>
    </el-table>
    <el-dialog v-model="confirmDialog" title="核实实际接种信息" width="480px">
      <el-form label-position="top"><el-form-item label="实际接种护士"><el-select v-model="actualNurse" style="width:100%"><el-option v-for="n in nurses" :key="n.id" :value="n.id" :label="n.name" /></el-select></el-form-item><el-form-item label="实际包装码（逐支管理库存必填）"><el-input v-model="unitCode" maxlength="128" /></el-form-item></el-form>
      <template #footer><el-button @click="confirmDialog=false">取消</el-button><el-button type="primary" :loading="!!confirmingId" @click="saveConfirm">确认实际接种</el-button></template>
    </el-dialog>
  </el-card>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import http from '../../api/http'

const appointments = ref([])
const loading = ref(false)
const confirmingId = ref(null)

onMounted(load)

async function load() {
  loading.value = true
  try {
    const res = await http.get('/api/institution-admin/appointments')
    appointments.value = res.data
  } finally {
    loading.value = false
  }
}

const confirmDialog=ref(false), actualNurse=ref(null),unitCode=ref(''),nurses=ref([]),selected=ref(null)
async function onConfirm(row) {
  nurses.value=(await http.get('/api/workflow/catalog')).data.nurses
  selected.value=row; actualNurse.value=nurses.value.find(n=>n.name===row.nurseName)?.id || null;unitCode.value='';confirmDialog.value=true
}
async function saveConfirm(){
  if(!actualNurse.value){ElMessage.warning('请选择实际接种护士');return}
  const row=selected.value;confirmingId.value=row.appointmentId
  try{await http.post(`/api/workflow/appointments/${row.appointmentId}/confirm`,{nurseId:actualNurse.value,code:unitCode.value});ElMessage.success('已记录接种事实，请继续完成留观');confirmDialog.value=false;await load()}finally{confirmingId.value=null}
}
</script>
