<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import http from '../api/http'
const rows = ref([]), busy = ref(false), dialog = ref(false), formRef = ref(), editing = ref(null)
const form = reactive({}), range = reactive({ starts_at: '', ends_at: '' })
const rules = Object.fromEntries(['code', 'name', 'location', 'max_shift_capacity'].map(key => [key, [{ required: true, message: '请填写此项', trigger: 'blur' }]]))
async function load(availability = false) {
  busy.value = true
  try { rows.value = (await http.get('/api/rooms' + (availability ? '/availability' : ''), { params: availability ? range : {} })).data }
  finally { busy.value = false }
}
function edit(row) {
  editing.value = row?.room_id || null
  Object.assign(form, { code: '', name: '', location: '', max_shift_capacity: 20, remark: '' }, row || {})
  dialog.value = true
}
async function save() {
  if (!await formRef.value.validate().catch(() => false)) return
  busy.value = true
  try {
    if (editing.value) await http.put(`/api/rooms/${editing.value}`, form)
    else await http.post('/api/rooms', form)
    dialog.value = false; ElMessage.success('接种室资料已保存'); await load()
  } finally { busy.value = false }
}
async function toggle(row) {
  try { await ElMessageBox.confirm(`确认${row.enabled ? '停用' : '启用'}${row.name}？有未关闭已发布班次时不能停用。`, '接种室状态', { type: 'warning' }) } catch { return }
  await http.put(`/api/rooms/${row.room_id}/enabled`, { enabled: !row.enabled }); await load()
}
onMounted(() => load())
defineExpose({ reload: () => load() })
</script>
<template>
  <el-card v-loading="busy">
    <template #header><div class="toolbar"><h3>接种室资料与占用查询</h3><el-button type="primary" @click="edit()">新增接种室</el-button></div></template>
    <p class="hint">每个接种室同一时段独占使用。“每班最大预约人数”是单班接待上限，不是同时容纳人数或留观座位数。</p>
    <el-form inline class="range"><el-form-item label="开始时间"><el-date-picker v-model="range.starts_at" type="datetime" value-format="YYYY-MM-DDTHH:mm:ss" format="YYYY-MM-DD HH:mm:ss" /></el-form-item><el-form-item label="结束时间"><el-date-picker v-model="range.ends_at" type="datetime" value-format="YYYY-MM-DDTHH:mm:ss" format="YYYY-MM-DD HH:mm:ss" /></el-form-item><el-button type="primary" :disabled="!range.starts_at || !range.ends_at" @click="load(true)">查询时段空闲</el-button><el-button @click="range.starts_at = ''; range.ends_at = ''; load()">全部接种室</el-button></el-form>
    <el-table :data="rows" stripe border><el-table-column prop="code" label="编号" min-width="130" /><el-table-column prop="name" label="名称" min-width="160" /><el-table-column prop="location" label="院内位置" min-width="200" /><el-table-column label="每班人数上限" min-width="130"><template #default="{ row }">{{ row.max_shift_capacity ?? '待机构核实' }}</template></el-table-column><el-table-column prop="published_count" label="未关闭班次" min-width="110" /><el-table-column label="状态"><template #default="{ row }">{{ row.enabled ? '启用' : '停用' }}</template></el-table-column><el-table-column label="时段结果" min-width="130"><template #default="{ row }">{{ row.available === undefined ? '未查询' : row.available ? '空闲' : row.unavailable_reason }}</template></el-table-column><el-table-column label="操作" fixed="right" width="180"><template #default="{ row }"><el-button type="primary" @click="edit(row)">编辑</el-button><el-button :type="row.enabled ? 'danger' : 'success'" @click="toggle(row)">{{ row.enabled ? '停用' : '启用' }}</el-button></template></el-table-column></el-table>
  </el-card>
  <el-dialog v-model="dialog" :title="editing ? '编辑接种室' : '新增接种室'" width="min(640px, 94vw)" destroy-on-close><el-form ref="formRef" :model="form" :rules="rules" label-position="top"><el-form-item label="接种室编号" prop="code"><el-input v-model="form.code" maxlength="40" placeholder="如ROOM-A，字母、数字、下划线或连字符" /></el-form-item><el-form-item label="接种室名称" prop="name"><el-input v-model="form.name" maxlength="80" /></el-form-item><el-form-item label="院内位置" prop="location"><el-input v-model="form.location" maxlength="200" placeholder="如一层101室，东侧走廊" /></el-form-item><el-form-item label="每班最大预约人数" prop="max_shift_capacity"><el-input-number v-model="form.max_shift_capacity" :min="1" :max="10000000" :precision="0" /></el-form-item><el-form-item label="内部备注（不向居民展示）"><el-input v-model="form.remark" maxlength="500" type="textarea" /></el-form-item><p class="hint">已使用编号不可更改；有未关闭班次时不能改名称/位置或停用，上限不得低于已发布容量。迁移占位房间请先核实容量。</p></el-form><template #footer><el-button @click="dialog = false">返回</el-button><el-button type="primary" :loading="busy" @click="save">保存接种室</el-button></template></el-dialog>
</template>
<style scoped>.toolbar{display:flex;justify-content:space-between;gap:16px;align-items:center}.hint{color:#6d7c75;line-height:1.8;font-size:13px;margin:12px 0 18px}.range{margin:20px 0}:deep(.el-table .el-button){border:0;font-weight:600}</style>
