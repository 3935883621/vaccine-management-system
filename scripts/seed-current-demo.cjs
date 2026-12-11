// Reproducible, fictitious current-version dataset. Business records are created through APIs.
const fs = require('node:fs')
const path = require('node:path')
const crypto = require('node:crypto')
const assert = require('node:assert/strict')
const root = path.resolve(__dirname, '..')
const config = JSON.parse(fs.readFileSync(path.join(root, 'server.config.json'), 'utf8'))
assert.equal(config.database.name, 'vaccine_single_v13', 'Only seed the local single-institution demonstration database')
assert.ok(['localhost', '127.0.0.1'].includes(config.database.host), 'Only local MySQL is supported')
assert.equal(Number(config.database.port), 3306, 'Expected the configured local MySQL port')
assert.equal(process.env.MYSQL_DB || 'vaccine_single_v13', 'vaccine_single_v13', 'MYSQL_DB must target the demonstration database')
assert.ok(['localhost', '127.0.0.1'].includes(process.env.MYSQL_HOST || 'localhost'), 'MYSQL_HOST must remain local')
assert.equal(Number(process.env.MYSQL_PORT || 3306), 3306, 'MYSQL_PORT must match the demonstration database')
const base = `http://localhost:${config.backend.port}/api/`
const runtime = path.join(root, '.runtime')
const accountsFile = path.join(runtime, 'demo-accounts.json')
const manifestFile = path.join(runtime, 'current-demo-manifest.json')
const datasetVersion = 'CURRENT_DEMO_V2_ROOMS'
const accounts = [], residents = {}, appointments = {}, tokens = {}
const iso = value => new Date(value).toISOString().slice(0, 19)
const date = value => iso(value).slice(0, 10)
let admin, controlled = false
async function api(method, url, data, token) {
  const response = await fetch(base + url, { method, headers: { 'Content-Type': 'application/json', ...(token ? { Authorization: 'Bearer ' + token } : {}) }, ...(data === undefined ? {} : { body: JSON.stringify(data) }), signal: AbortSignal.timeout(20000) })
  const body = await response.json()
  if (!response.ok || body.code !== 200) throw new Error(`${method} ${url}: ${body.message || response.status}`)
  return body.data
}
function saveAccounts() {
  // Keep the actionable unpaid resident and primary nurse first for local shortcut selection.
  const rank = account => account.username === 'demo_resident_pending' ? -2 : account.username === 'demo_nurse_a' ? -1 : 0
  fs.writeFileSync(accountsFile, JSON.stringify([...accounts].sort((a, b) => rank(a) - rank(b)), null, 2) + '\n')
}
async function account(username, role, name) {
  const password = 'Demo-' + crypto.randomUUID() + '!'
  await api('POST', 'accounts', { username, password, display_name: name, role }, admin.token)
  accounts.push({ username, password, role });saveAccounts()
  return api('POST', 'auth/login', { username, password })
}
async function nurse(username, name, manager) {
  const password = 'Demo-' + crypto.randomUUID() + '!'
  const result = await api('POST', 'staff', { username, password, name, phone: '13800000000', qualification_ref: '虚构演示资格核验，不代表真实执业资质', training_ref: '虚构演示培训核验' }, manager.token)
  accounts.push({ username, password, role: 'NURSE' });saveAccounts()
  return { ...result, ...(await api('POST', 'auth/login', { username, password })) }
}
async function resident(key, name) {
  const username = 'demo_resident_' + key, password = 'Demo-' + crypto.randomUUID() + '!'
  const result = await api('POST', 'auth/register', { username, password, name: '虚构演示居民-' + name, birth_date: '2000-01-01', phone: '13900000000', document_type: 'PASSPORT', document_no: 'CURRENT-DEMO-' + key.toUpperCase() })
  accounts.push({ username, password, role: 'RESIDENT' });saveAccounts()
  residents[key] = { username, ...result };tokens[key] = (await api('POST', 'auth/login', { username, password })).token
}
async function setTime(value) { controlled = true;await api('PUT', 'demo-clock/control', { action: 'SET', mode: 'FROZEN', time: iso(value) }, admin.token) }
async function book(key, shift, pay) {
  appointments[key] = await api('POST', 'appointments', { shift_id: shift, request_key: crypto.randomUUID(), accept_payment_policy: true, payment_policy: 'SIMULATED_20PCT_24H_V1' }, tokens[key])
  if (pay) await api('POST', `appointments/${appointments[key].appointment_id}/prepay`, { request_key: crypto.randomUUID() }, tokens[key])
}
async function cancel(key) {
  const id = appointments[key].appointment_id, quote = await api('GET', `appointments/${id}/cancellation-quote`, undefined, tokens[key])
  await api('POST', `appointments/${id}/cancel`, { reason: '虚构演示居民取消', expected_retained: quote.retained }, tokens[key])
}
async function check(key, staff, pass = true) {
  await api('POST', `appointments/${appointments[key].appointment_id}/precheck`, { professional_id: staff.staff_id, result: pass ? 'PASS' : 'FAIL', precheck_ref: '虚构核查记录-' + key, consent_ref: pass ? '虚构知情同意-' + key : '', reason: pass ? '' : '虚构演示核查未通过' }, staff.token)
}
async function balance(key) { await api('POST', `appointments/${appointments[key].appointment_id}/simulate-balance`, { request_key: crypto.randomUUID() }, tokens[key]) }
async function complete(key, staff, at) {
  return api('POST', `appointments/${appointments[key].appointment_id}/complete`, { staff_id: staff.staff_id, actual_time: iso(at), trace_code: 'FICTIONAL-CURRENT-TRACE-' + key, vaccination_site: '虚构演示部位，非医学建议', administration_route: '虚构演示途径，非医学建议', dose_description: '虚构演示1剂', vaccination_notes: '仅用于软件流程演示，没有真实接种' }, staff.token)
}
async function observe(record, staff, at) { await api('POST', `records/${record.record_id}/observation`, { observation_start: iso(at), observation_end: iso(at + 1800000), observation_result: '虚构演示留观记录，无真实临床事实', abnormal_ref: '' }, staff.token) }
;(async () => {
  assert.ok(process.env.VACCINE_DEMO_ADMIN_PASSWORD, 'Supply the administrator password through the reset/seed PowerShell wrapper')
  admin = await api('POST', 'auth/login', { username: process.env.VACCINE_DEMO_ADMIN_USERNAME || 'admin', password: process.env.VACCINE_DEMO_ADMIN_PASSWORD })
  assert.equal(admin.role, 'SUPER_ADMIN')
  const existing = await api('GET', 'accounts', undefined, admin.token)
  assert.equal(existing.length, 1, 'Dataset already exists; use scripts/reset-single-demo.ps1 -Reset for an explicit backed-up reset')
  for (const resource of ['rooms', 'vaccines', 'staff', 'shifts', 'receipts', 'appointments']) assert.equal((await api('GET', resource, undefined, admin.token)).length, 0, `${resource} must be empty`)
  const clock = await api('GET', 'demo-clock');assert.equal(clock.enabled, true, 'Enable the demonstration clock before seeding')
  await api('PUT', 'demo-clock/control', { action: 'RESET' }, admin.token)
  const real = await api('GET', 'demo-clock'), today = Date.parse(real.business_time.slice(0, 10) + 'T00:00:00Z')
  const history = today - 2 * 86400000 + 9 * 3600000, initial = history - 3 * 86400000 - 3600000
  // Keep the 24h cancellation boundary AFTER creation/payment, so both refund tiers remain demonstrable.
  const freeHistory = today - 86400000 + 9 * 3600000, upcoming = today + 3 * 86400000 + 9 * 3600000
  fs.mkdirSync(runtime, { recursive: true })
  accounts.push({ username: admin.username, password: process.env.VACCINE_DEMO_ADMIN_PASSWORD, role: 'SUPER_ADMIN' });saveAccounts()
  fs.writeFileSync(manifestFile, JSON.stringify({ version: datasetVersion, state: 'BUILDING', business_date: date(today) }, null, 2))
  await setTime(initial)
  const scheduler = await account('demo_scheduler', 'SCHEDULER', '虚构演示排班人员')
  const purchaser = await account('demo_purchaser', 'PURCHASER', '虚构演示采购人员')
  const manager = await account('demo_staff_manager', 'STAFF_MANAGER', '虚构演示护士信息管理员')
  const nurseA = await nurse('demo_nurse_a', '虚构演示接种护士甲', manager)
  const nurseB = await nurse('demo_nurse_b', '虚构演示接种护士乙', manager)
  const disabledNurse = await nurse('demo_nurse_disabled', '虚构演示已停用护士', manager)
  await api('PUT', `staff/${disabledNurse.staff_id}/enabled`, { enabled: false }, manager.token)
  const roomA = await api('POST', 'rooms', { code: 'DEMO-A', name: '虚构演示接种室A', location: '虚构一层101室', max_shift_capacity: 20 }, admin.token)
  const roomB = await api('POST', 'rooms', { code: 'DEMO-B', name: '虚构演示接种室B', location: '虚构一层102室', max_shift_capacity: 15 }, admin.token)
  const paidVaccine = await api('POST', 'vaccines', { name: '虚构演示非免疫规划疫苗', specification: '虚构1剂/支，仅供软件演示' }, admin.token)
  const freeVaccine = await api('POST', 'vaccines', { name: '虚构演示免疫规划疫苗', specification: '虚构1剂/支，仅供软件演示' }, admin.token)
  async function receipt(vaccine, batch, quantity, free, unit) {
    return api('POST', 'receipts', { vaccine_id: vaccine.vaccine_id, manufacturer: '虚构演示生产企业', license_holder: '虚构演示许可持有人', batch_no: batch, expiry_date: date(upcoming + 730 * 86400000), service_category: free ? 'PROGRAM' : 'NON_PROGRAM', mode: free ? 'ALLOCATION' : 'PURCHASE', quantity, packaging: `虚构${quantity}支×1剂`, unit_price: unit, other_amount: '0.00', voucher_line: batch + '-RECEIPT-01', source_cdc: '虚构演示合规供货机构', distributor: '虚构演示配送单位', acceptance_ref: '虚构演示验收-' + batch, temperature_ref: '虚构演示温度-' + batch, settlement_ref: '虚构演示结算-' + batch, received_at: iso(initial - 60000) }, purchaser.token)
  }
  const paidReceipt = await receipt(paidVaccine, 'CURRENT-PAID-001', 100, false, '100.0000')
  const freeReceipt = await receipt(freeVaccine, 'CURRENT-FREE-001', 20, true, '0.0000')
  const unpricedReceipt = await receipt(paidVaccine, 'CURRENT-UNPRICED-001', 30, false, '80.0000')
  for (const [batch, free] of [[paidReceipt.batch_id, false], [freeReceipt.batch_id, true]]) await api('PUT', `batches/${batch}/price`, { vaccine_fee: free ? '0.00' : '100.00', service_fee: free ? '0.00' : '20.00', price_region: '虚构演示地区', price_basis: '虚构演示依据，不是实际收费标准', price_valid_from: date(initial - 86400000), price_valid_to: date(upcoming + 365 * 86400000) }, admin.token)
  await api('POST', `receipts/${paidReceipt.receipt_id}/payment`, { amount: '10000.00', channel: '虚构线下登记', source_system: 'FICTIONAL_DEMO', voucher: 'CURRENT-PURCHASE-PAYMENT-001', request_key: crypto.randomUUID(), occurred_at: iso(initial), reason: '虚构采购付款，无真实资金流转' }, admin.token)
  async function shift(staff, batch, at, capacity, publish = true) {
    const result = await api('POST', 'shifts', { room_id: staff.staff_id === nurseA.staff_id ? roomA.room_id : roomB.room_id, staff_id: staff.staff_id, batch_id: batch, starts_at: iso(at), ends_at: iso(at + 3600000), capacity }, scheduler.token)
    if (publish) await api('POST', `shifts/${result.shift_id}/publish`, {}, scheduler.token)
    return result.shift_id
  }
  const historicalShift = await shift(nurseA, paidReceipt.batch_id, history, 10)
  const historyNames = { completed_a: '已接种甲', completed_b: '已接种乙', early_cancel: '提前全退', late_cancel: '不足24小时取消', no_show: '爽约留存', check_failed: '核查未通过', not_vaccinated: '付清后未种全退' }
  for (const [key, name] of Object.entries(historyNames)) { await resident(key, name);await book(key, historicalShift, true) }
  await resident('expired', '15分钟未付已失效');await book('expired', historicalShift, false)
  const expiredBefore = (await api('GET', 'appointments', undefined, tokens.expired))[0]
  assert.equal(expiredBefore.charge_status, 'PREPAY_PENDING')
  assert.equal(Date.parse(expiredBefore.payment_deadline + 'Z') - initial, 15 * 60000)
  assert.equal((await api('GET', 'shifts', undefined, admin.token)).find(s => s.shift_id === historicalShift).remaining, 2)
  await setTime(initial + 15 * 60000)
  const expiredAfter = (await api('GET', 'appointments', undefined, tokens.expired))[0]
  assert.equal(expiredAfter.status, 'PAYMENT_EXPIRED');assert.equal(expiredAfter.charge_status, 'VOID')
  assert.equal(expiredAfter.termination_source, 'SYSTEM_TIMEOUT');assert.equal(expiredAfter.operator_id, null)
  for (const key of ['collected', 'refunded', 'final_receivable']) assert.equal(Number(expiredAfter[key]), 0)
  assert.equal((await api('GET', 'shifts', undefined, admin.token)).find(s => s.shift_id === historicalShift).remaining, 3)
  assert.equal((await api('GET', 'appointments', undefined, tokens.no_show))[0].charge_status, 'PREPAID')
  await setTime(history - 86400000);await cancel('early_cancel')
  await setTime(history - 86400000 + 1000);await cancel('late_cancel')
  await setTime(history)
  const records = []
  for (const key of ['completed_a', 'completed_b']) { await check(key, nurseA);await balance(key);records.push(await complete(key, nurseA, history)) }
  await check('check_failed', nurseA, false)
  await check('not_vaccinated', nurseA);await balance('not_vaccinated')
  await api('POST', `appointments/${appointments.not_vaccinated.appointment_id}/not-vaccinated`, { reason: '虚构演示现场最终未接种，全额模拟退回' }, nurseA.token)
  await setTime(history + 1800000);for (const record of records) await observe(record, nurseA, history)
  await setTime(history + 3600000);await api('POST', `shifts/${historicalShift}/end`, { service_checked: true }, scheduler.token)
  const historicalFreeShift = await shift(nurseB, freeReceipt.batch_id, freeHistory, 4)
  await resident('free_completed', '免费已完成');await book('free_completed', historicalFreeShift, false)
  await setTime(freeHistory);await check('free_completed', nurseB)
  const freeRecord = await complete('free_completed', nurseB, freeHistory)
  await setTime(freeHistory + 1800000);await observe(freeRecord, nurseB, freeHistory)
  await setTime(freeHistory + 3600000);await api('POST', `shifts/${historicalFreeShift}/end`, { service_checked: true }, scheduler.token)
  // Return to real time before creating actionable upcoming examples.
  await api('PUT', 'demo-clock/control', { action: 'RESET' }, admin.token)
  const paidShift = await shift(nurseA, paidReceipt.batch_id, upcoming, 8)
  const freeShift = await shift(nurseB, freeReceipt.batch_id, upcoming, 4)
  const draftShift = await shift(nurseA, paidReceipt.batch_id, upcoming + 86400000, 6, false)
  for (const [key, name, pay] of [['pending', '待预付，可直接操作', false], ['prepaid', '已预付待到场', true], ['prepaid_second', '已预付可演示取消', true]]) { await resident(key, name);await book(key, paidShift, pay) }
  await resident('free_pending', '免费待接种');await book('free_pending', freeShift, false)
  const report = await api('GET', `finance?from=${date(initial)}&to=${date(upcoming + 86400000)}`, undefined, admin.token)
  const expectedFinance = { purchase_payable: 12400, paid: 10000, unpaid: 2400, collected: 504, refunded: 168, net_collected: 336, cancellation_fee: 24, no_show_fee: 24, receivable: 648, free_count: 2 }
  for (const [key, value] of Object.entries(expectedFinance)) assert.equal(Number(report.summary[key]), value, `Finance ${key}`)
  const batches = await api('GET', 'batches', undefined, admin.token)
  const expectedStock = [[paidReceipt.batch_id, 98, 8], [freeReceipt.batch_id, 19, 4], [unpricedReceipt.batch_id, 30, 0]]
  for (const [id, physical, reserved] of expectedStock) { const row = batches.find(b => b.batch_id === id);assert.equal(row.physical_quantity, physical);assert.equal(row.reserved_quantity, reserved) }
  assert.equal((await api('GET', 'accounts', undefined, admin.token)).length, 20)
  assert.equal((await api('GET', 'appointments', undefined, admin.token)).length, 13)
  const published = await api('GET', 'shifts', undefined, admin.token)
  const parallelPaid = published.find(s => s.shift_id === paidShift), parallelFree = published.find(s => s.shift_id === freeShift)
  assert.ok(parallelPaid && parallelFree);assert.equal(parallelPaid.starts_at, parallelFree.starts_at);assert.equal(parallelPaid.ends_at, parallelFree.ends_at)
  assert.notEqual(parallelPaid.room_id, parallelFree.room_id);assert.notEqual(parallelPaid.staff_id, parallelFree.staff_id)
  assert.equal(parallelPaid.remaining, 5);assert.equal(parallelFree.remaining, 3)
  const roomRows = await api('GET', 'rooms', undefined, admin.token)
  assert.equal(roomRows.length, 2);assert.equal(roomRows.find(r => r.room_id === roomA.room_id).max_shift_capacity, 20);assert.equal(roomRows.find(r => r.room_id === roomB.room_id).max_shift_capacity, 15)
  const pendingRow = (await api('GET', 'appointments', undefined, tokens.pending))[0]
  assert.equal(pendingRow.charge_status, 'PREPAY_PENDING');assert.ok(pendingRow.payment_deadline)
  const manifest = { version: datasetVersion, state: 'READY', rooms: { primary: roomA.room_id, secondary: roomB.room_id }, prepayment_timeout_minutes: 15, scenarios: { parallel_rooms: { shift_ids: [paidShift, freeShift], remaining: [5, 3] }, expired: { appointment_id: expiredAfter.appointment_id, payment_deadline: expiredAfter.payment_deadline, result_at: expiredAfter.result_at, remaining_before: 2, remaining_after: 3, collected: 0, refunded: 0 }, pending: { appointment_id: pendingRow.appointment_id, payment_deadline: pendingRow.payment_deadline } }, generated_at: new Date().toISOString(), business_date: date(today), dataset_from: date(initial), dataset_to: date(upcoming + 86400000), clock_mode: 'REAL', accounts: accounts.map(({ username, role }) => ({ username, role })), residents, appointments, nurses: { primary: { staff_id: nurseA.staff_id, username: 'demo_nurse_a' }, secondary: { staff_id: nurseB.staff_id, username: 'demo_nurse_b' }, disabled: { staff_id: disabledNurse.staff_id, username: 'demo_nurse_disabled' } }, shifts: { historical_paid: historicalShift, historical_free: historicalFreeShift, upcoming_paid: paidShift, upcoming_free: freeShift, draft: draftShift }, times: { historical_paid: iso(history), historical_free: iso(freeHistory), upcoming_paid: iso(upcoming), upcoming_free: iso(upcoming), upcoming_end: iso(upcoming + 3600000) }, batches: expectedStock.map(([batch_id, physical, reserved]) => ({ batch_id, physical, reserved })), expected_finance: expectedFinance, expected_totals: { accounts: 20, residents: 13, nurses: 3, rooms: 2, vaccines: 2, batches: 3, shifts: 5, appointments: 13, physical: 147, reserved: 12, available: 135 } }
  fs.writeFileSync(manifestFile, JSON.stringify(manifest, null, 2) + '\n');saveAccounts()
  console.log(JSON.stringify({ result: 'PASS', dataset: manifest.version, accounts: 20, appointments: 13, physical: 147, reserved: 12, simulated_collected: 504, simulated_refunded: 168, clock: 'REAL', manifest: '.runtime/current-demo-manifest.json' }))
})().catch(error => { console.error(error.message);process.exitCode = 1 }).finally(async () => {
  if (admin && controlled) { try { await api('PUT', 'demo-clock/control', { action: 'RESET' }, admin.token) } catch { console.error('Could not restore real time; restart the backend');process.exitCode = 1 } }
})
