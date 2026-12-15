<script setup>
import { onMounted, onUnmounted, ref } from 'vue'
import http from '../api/http'
const state = ref({}), target = ref(''), mode = ref('FROZEN'), busy = ref(false)
let timer, disposed = false
async function refresh() { const { data } = await http.get('/api/demo-clock'); if (!disposed) state.value = data }
async function control(action, seconds) { busy.value = true; try { const { data } = await http.put('/api/demo-clock/control', { action, seconds, time: target.value, mode: mode.value }); state.value = data } finally { busy.value = false } }
onMounted(async () => { await refresh(); if (disposed) return; target.value = state.value.business_time; timer = setInterval(() => refresh().catch(() => {}), 1000) })
onUnmounted(() => { disposed = true; clearInterval(timer) })
</script>
<template>
  <section v-loading="busy">
    <el-descriptions border :column="1"><el-descriptions-item label="系统业务时间"><strong data-testid="business-time">{{ state.business_time?.replace('T', ' ') }}</strong></el-descriptions-item><el-descriptions-item label="真实时间"><strong data-testid="real-time">{{ state.real_time?.replace('T', ' ') }}</strong></el-descriptions-item><el-descriptions-item label="模式">{{ ({ REAL:'真实时间', FROZEN:'已暂停', RUNNING:'模拟走时' })[state.mode] }} · 北京时间</el-descriptions-item></el-descriptions>
    <el-form label-position="top" style="margin-top:24px"><el-form-item label="指定模拟时间（北京时间）"><el-date-picker v-model="target" type="datetime" value-format="YYYY-MM-DDTHH:mm:ss" /></el-form-item><el-form-item label="设置后的模式"><el-select v-model="mode" style="width:200px"><el-option label="暂停在指定时间" value="FROZEN" /><el-option label="从指定时间继续走时" value="RUNNING" /></el-select></el-form-item>
    <div class="time-actions"><el-button type="primary" :disabled="!target" @click="control('SET')">应用指定时间</el-button><el-button type="primary" @click="control('PAUSE')">暂停</el-button><el-button type="success" @click="control('RESUME')">继续走时</el-button><el-button type="primary" @click="control('SHIFT', -3600)">后退1小时</el-button><el-button type="primary" @click="control('SHIFT', 3600)">前进1小时</el-button><el-button type="warning" @click="control('RESET')">恢复真实时间</el-button></div></el-form>
    <p style="line-height:1.9;color:#65766a">调时统一影响入库时间、班次发布、居民预约、接种和班次结束的时间校验。仅本控制台显示当前时钟。回拨不会撤销业务记录或恢复终态；重启后恢复真实时间，JWT有效期仍按真实时间计算。演示完成后请恢复真实时间。</p>
  </section>
</template>
<style scoped>.time-actions{display:flex;flex-wrap:wrap;gap:10px}.time-actions .el-button{margin:0}</style>
