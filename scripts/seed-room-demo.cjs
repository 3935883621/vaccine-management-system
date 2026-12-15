// Adds fictitious parallel-room fixtures through business APIs; preserves existing records.
const fs = require('node:fs'), path = require('node:path'), crypto = require('node:crypto')
const root = path.resolve(__dirname, '..')
const config = JSON.parse(fs.readFileSync(path.join(root, 'server.config.json'), 'utf8'))
if (config.database.name !== 'vaccine_simple_v1' || !['localhost', '127.0.0.1'].includes(config.database.host)) throw Error('Only the local simplified demo is supported')
const runtime = path.join(root, '.runtime/simple'), credentialFile = path.join(runtime, 'demo-accounts.json')
const credentials = JSON.parse(fs.readFileSync(credentialFile, 'utf8'))
const base = `http://localhost:${config.backend.port}/api/`
let token
async function api(method, endpoint, data) {
  const response = await fetch(base + endpoint, { method, headers: { 'Content-Type': 'application/json', ...(token ? { Authorization: 'Bearer ' + token } : {}) }, ...(data ? { body: JSON.stringify(data) } : {}) })
  const body = await response.json()
  if (!response.ok || body.code !== 200) throw Error(endpoint + ': ' + body.message)
  return body.data
}
const civil = ms => new Date(ms + 8 * 3600000).toISOString().slice(0, 19)
;(async () => {
  const admin = credentials.find(c => c.role === 'SUPER_ADMIN')
  token = (await api('POST', 'auth/login', { username: admin.username, password: admin.password })).token
  const manifestFile = path.join(runtime, 'room-demo-manifest.json')
  if (fs.existsSync(manifestFile)) {
    const saved = JSON.parse(fs.readFileSync(manifestFile, 'utf8')), shifts = await api('GET', 'shifts')
    if (saved.shift_ids.every(id => shifts.some(s => s.shift_id === id))) { console.log('Existing multi-room fixtures retained: ' + manifestFile); return }
  }
  const now = (await api('GET', 'business-time')).business_time, today = now.slice(0, 10)
  let rooms = await api('GET', 'rooms')
  const roomA = rooms.find(r => r.code === 'ROOM-A' && r.enabled)
  if (!roomA || roomA.max_shift_capacity < 6) throw Error('ROOM-A must be enabled with capacity >=6; existing settings were preserved')
  let roomB = rooms.find(r => r.code === 'DEMO-ROOM-B')
  if (!roomB) { const result = await api('POST', 'rooms', { code: 'DEMO-ROOM-B', name: '演示第二接种室', location: '二楼B室（虚构演示）', max_shift_capacity: 4 }); roomB = { ...result, enabled: true, max_shift_capacity: 4 } }
  if (!roomB.enabled || roomB.max_shift_capacity < 4) throw Error('Demo room B is unavailable; existing settings were preserved')
  const accounts = await api('GET', 'accounts')
  for (const [suffix, name] of [['a', '甲'], ['b', '乙']]) {
    const username = 'simple_room_nurse_' + suffix
    if (!accounts.some(a => a.username === username)) {
      const password = 'Room-' + crypto.randomUUID() + '!'
      await api('POST', 'accounts', { username, password, role: 'NURSE', display_name: '虚构多室演示护士' + name, phone: '13800000000', qualification_ref: '虚构演示资格核验', training_ref: '虚构演示培训核验' })
      credentials.push({ username, password, role: 'NURSE' }); fs.writeFileSync(credentialFile, JSON.stringify(credentials, null, 2))
    }
  }
  const nurses = await api('GET', 'nurses'), nurseIds = ['a', 'b'].map(suffix => nurses.find(n => n.username === 'simple_room_nurse_' + suffix)?.nurse_id)
  if (nurseIds.some(id => !id)) throw Error('Demo nurses not found')
  let vaccine = (await api('GET', 'vaccines')).find(v => v.batch_no === 'ROOM-DEMO-001')
  if (!vaccine) vaccine = await api('POST', 'vaccines', { name: '虚构多室演示疫苗', specification: '1剂/支，仅软件演示', manufacturer: '虚构多室企业', license_holder: '虚构持有人', batch_no: 'ROOM-DEMO-001', expiry_date: `${Number(today.slice(0,4)) + 2}${today.slice(4)}`, service_category: 'NON_PROGRAM' })
  await api('POST', 'receipts', { vaccine_id: vaccine.vaccine_id, request_key: 'ROOM-DEMO-RECEIPT-001', voucher_line: 'ROOM-DEMO-RECEIPT-001', quantity: 20, packaging: '虚构20支，每支1剂', source_cdc: '虚构来源', distributor: '虚构配送', acceptance_ref: '虚构验收', temperature_ref: '虚构温度记录', received_at: now })
  const shifts = await api('GET', 'shifts')
  let starts, ends
  for (let day = 2; day < 32; day++) {
    const date = civil(Date.parse(today + 'T00:00:00+08:00') + day * 86400000).slice(0,10)
    starts = date + 'T09:00:00'; ends = date + 'T10:00:00'
    if (!shifts.some(s => ['PUBLISHED','ENDED'].includes(s.status) && s.starts_at < ends && s.ends_at > starts && ([roomA.room_id,roomB.room_id].includes(s.room_id) || nurseIds.includes(s.nurse_id)))) break
    if (day === 31) throw Error('No free demo period found')
  }
  const ids = []
  for (const [index, room, capacity] of [[0, roomA, 6], [1, roomB, 4]]) {
    let shift = shifts.find(s => s.vaccine_id === vaccine.vaccine_id && s.room_id === room.room_id && s.status === 'DRAFT' && s.starts_at === starts)
    shift ||= await api('POST', 'shifts', { room_id: room.room_id, nurse_id: nurseIds[index], vaccine_id: vaccine.vaccine_id, starts_at: starts, ends_at: ends, capacity })
    await api('POST', `shifts/${shift.shift_id}/publish`); ids.push(shift.shift_id)
  }
  const balance = (await api('GET', 'inventory-check')).find(v => v.vaccine_id === vaccine.vaccine_id)
  if (Number(balance.physical_difference) || Number(balance.reserved_difference)) throw Error('Stock reconciliation failed')
  fs.writeFileSync(manifestFile, JSON.stringify({ version: 'ROOMS_SINGLE_POSITION', starts_at: starts, ends_at: ends, room_ids: [roomA.room_id, roomB.room_id], nurse_ids: nurseIds, vaccine_id: vaccine.vaccine_id, batch_no: 'ROOM-DEMO-001', shift_ids: ids, physical: balance.physical_quantity, reserved: balance.reserved_quantity, available: balance.available_quantity, fictitious: true }, null, 2))
  console.log(JSON.stringify({ result: 'PASS', batch: 'ROOM-DEMO-001', rooms: 2, parallel_shifts: ids, starts_at: starts, physical: balance.physical_quantity, reserved: balance.reserved_quantity, available: balance.available_quantity, existing_data_preserved: true }))
})().catch(e => { console.error(e.message); process.exitCode = 1 })
