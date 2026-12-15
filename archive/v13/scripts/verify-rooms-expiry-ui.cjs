// Fictitious local fixture. Validates rooms, catalogue booking, expiry, dual clocks and real scheduler.
const { chromium } = require('playwright')
const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const crypto = require('node:crypto')
const { execFileSync } = require('node:child_process')
const root = path.resolve(__dirname, '..')
const config = JSON.parse(fs.readFileSync(path.join(root, 'server.config.json'), 'utf8'))
assert.equal(config.database.name, 'vaccine_single_v13')
const base = `http://localhost:${config.frontend.port}`, iso = value => new Date(value).toISOString().slice(0, 19)
const civil = value => Date.parse(String(value).slice(0, 19) + 'Z')
;(async () => {
  const browser = await chromium.launch({ headless: true, executablePath: 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe' })
  let context, page, admin, scheduler, controlled = false, clientFile, report
  const shifts = [], drafts = [], errors = []
  try {
    context = await browser.newContext({ viewport: { width: 1680, height: 1200 } });page = await context.newPage()
    page.on('pageerror', error => errors.push(error.message))
    async function api(method, url, data, token, expected = 200) {
      const response = await context.request.fetch(base + '/api/' + url, { method, data, headers: token ? { Authorization: 'Bearer ' + token } : {} })
      const body = await response.json();assert.equal(response.status(), expected, body.message);return expected === 200 ? body.data : body.message
    }
    const accounts = (await (await context.request.get(base + '/__demo/accounts')).json()).data
    async function shortcut(role) { const account = accounts.find(a => a.role === role);assert.ok(account);const body = await (await context.request.post(base + '/__demo/login', { data: { username: account.username } })).json();assert.equal(body.code, 200, body.message);return body.data }
    async function enter(login, route) { await page.goto(base + '/login');await page.evaluate(data => localStorage.setItem('vaccine_single_v13_auth', JSON.stringify(data)), login);await page.goto(base + '/console/' + route);await page.getByRole('heading', { level: 1 }).waitFor();await page.waitForFunction(() => !document.querySelector('.clinic-main .el-loading-mask')) }
    async function fill(label, value) { await page.getByRole('dialog').locator('.el-form-item').filter({ has: page.getByText(label, { exact: true }) }).locator('input').first().fill(value) }
    async function choose(label, name) { await page.getByRole('dialog').locator('.el-form-item').filter({ has: page.getByText(label, { exact: true }) }).locator('.el-select').click();await page.getByRole('option').filter({ hasText: name }).click() }
    const assertNoClock = async () => assert.equal(await page.locator('[data-testid="business-time"], [data-testid="real-time"], .business-clock').count(), 0)
    admin = await shortcut('SUPER_ADMIN');const schedulerLogin = await shortcut('SCHEDULER');scheduler = schedulerLogin.token
    const purchaser = (await shortcut('PURCHASER')).token, manager = (await shortcut('STAFF_MANAGER')).token
    const clock = await api('GET', 'demo-clock');assert.equal(clock.mode, 'REAL', 'Restore any active manual demonstration first')
    const tag = Date.now().toString(), roomNames = ['虚构UI接种室A-' + tag, '虚构UI接种室B-' + tag]
    await enter(admin, 'rooms');await assertNoClock()
    for (let i = 0; i < 2; i++) {
      await page.getByRole('button', { name: '新增接种室', exact: true }).click()
      await fill('接种室编号', 'UI-ROOM-' + i + '-' + tag);await fill('接种室名称', roomNames[i]);await fill('院内位置', '虚构UI一层10' + (i + 1) + '室');await fill('每班最大预约人数', i ? '10' : '20')
      await page.getByRole('button', { name: '保存接种室', exact: true }).click();await page.getByRole('dialog').waitFor({ state: 'hidden' })
    }
    const roomList = await api('GET', 'rooms', undefined, admin.token), rooms = roomNames.map(name => roomList.find(r => r.name === name))
    const nurses = []
    for (let i = 0; i < 2; i++) { const username = `ui_room_nurse_${i}_${tag}`, password = 'UI-' + crypto.randomUUID() + '!';nurses.push(await api('POST', 'staff', { username, password, name: '虚构场地验证护士' + i, phone: '13800000000', qualification_ref: '虚构资格核验', training_ref: '虚构培训核验' }, manager)) }
    const vaccine = await api('POST', 'vaccines', { name: '虚构场地超时疫苗-' + tag, specification: '虚构20支，每支1剂' }, admin.token)
    const now = civil(clock.business_time), start = Date.parse(iso(now + 4 * 86400000).slice(0, 10) + 'T09:00:00Z')
    const receipt = await api('POST', 'receipts', { vaccine_id: vaccine.vaccine_id, manufacturer: '虚构UI企业', license_holder: '虚构持有人', batch_no: 'ROOM-UI-' + tag, expiry_date: iso(start + 365 * 86400000).slice(0, 10), service_category: 'NON_PROGRAM', mode: 'PURCHASE', quantity: 20, packaging: '虚构20支×1剂', unit_price: '100.0000', other_amount: '0.00', voucher_line: 'ROOM-UI-' + tag, source_cdc: '虚构合规来源', distributor: '虚构配送', acceptance_ref: '虚构验收', temperature_ref: '虚构温度', settlement_ref: '虚构结算单', received_at: iso(now - 60000) }, purchaser)
    await api('PUT', `batches/${receipt.batch_id}/price`, { vaccine_fee: '100.00', service_fee: '20.00', price_region: '虚构地区', price_basis: '仅供场地UI验证', price_valid_from: iso(now - 86400000).slice(0, 10), price_valid_to: iso(start + 90 * 86400000).slice(0, 10) }, admin.token)
    await enter(schedulerLogin, 'shifts');await page.getByRole('button', { name: '创建班次', exact: true }).click()
    await choose('接种室', roomNames[1]);await choose('疫苗批次', 'ROOM-UI-' + tag)
    assert.ok((await page.getByRole('dialog').textContent()).includes('接种室每班上限 10'))
    await page.getByRole('button', { name: '返回', exact: true }).click();await assertNoClock()
    async function draft(room, nurse, capacity, publish = true) { const s = await api('POST', 'shifts', { room_id: room.room_id, staff_id: nurse.staff_id, batch_id: receipt.batch_id, starts_at: iso(start), ends_at: iso(start + 3600000), capacity }, scheduler);if (publish) { await api('POST', `shifts/${s.shift_id}/publish`, {}, scheduler);shifts.push(s.shift_id) } else drafts.push(s.shift_id);return s.shift_id }
    const first = await draft(rooms[0], nurses[0], 6)
    const sameRoom = await draft(rooms[0], nurses[1], 1, false);assert.match(await api('POST', `shifts/${sameRoom}/publish`, {}, scheduler, 400), /接种室/)
    const sameNurse = await draft(rooms[1], nurses[0], 1, false);assert.match(await api('POST', `shifts/${sameNurse}/publish`, {}, scheduler, 400), /护士/)
    const second = await draft(rooms[1], nurses[1], 4)
    async function resident(key) { const username = 'ui_room_res_' + key + '_' + tag, password = 'UI-' + crypto.randomUUID() + '!';await api('POST', 'auth/register', { username, password, name: '虚构场地居民-' + key, birth_date: '2000-01-01', phone: '13800000000', document_type: 'PASSPORT', document_no: 'ROOM-UI-' + key + '-' + tag });return api('POST', 'auth/login', { username, password }) }
    const user = await resident('catalogue')
    async function catalogueBook() {
      await enter(user, 'vaccine-catalogue');await assertNoClock();await page.locator('.catalogue-filters input').first().fill(tag);await page.getByRole('button', { name: '查询疫苗', exact: true }).click()
      await page.waitForFunction(() => document.querySelectorAll('.vaccine-grid .el-card').length === 1)
      await page.locator('.vaccine-grid .el-card').filter({ hasText: tag }).getByRole('button', { name: '查看疫苗与班次', exact: true }).click();const dialog = page.getByRole('dialog');await dialog.waitFor();await dialog.locator('.el-table__row').nth(1).waitFor();assert.equal(await dialog.locator('.el-table__row').count(), 2)
      await dialog.locator('.el-table__row').filter({ hasText: roomNames[0] }).getByRole('button', { name: '本人预约', exact: true }).click();await page.getByRole('button', { name: '确定', exact: true }).click();await page.waitForURL('**/console/appointments')
      await page.getByRole('button', { name: '模拟支付预付款', exact: true }).waitFor()
    }
    await catalogueBook();let record = (await api('GET', 'appointments', undefined, user.token))[0]
    assert.equal(civil(record.payment_deadline) - civil((await api('GET', 'demo-clock')).business_time) <= 900000, true)
    controlled = true;await api('PUT', 'demo-clock/control', { action: 'SET', mode: 'FROZEN', time: record.payment_deadline }, admin.token)
    await page.getByText('支付超时已失效', { exact: true }).first().waitFor();assert.equal(await page.getByRole('button', { name: '模拟支付预付款', exact: true }).count(), 0)
    assert.equal((await api('GET', 'shifts', undefined, user.token)).find(s => s.shift_id === first).remaining, 6)
    await catalogueBook();record = (await api('GET', 'appointments?status=BOOKED', undefined, user.token))[0]
    await page.getByRole('button', { name: '模拟支付预付款', exact: true }).click();await page.getByRole('button', { name: '确定', exact: true }).click()
    await page.getByText('已预付，待尾款', { exact: true }).waitFor()
    await api('PUT', 'demo-clock/control', { action: 'SET', mode: 'FROZEN', time: iso(civil(record.payment_deadline) + 60000) }, admin.token)
    assert.equal((await api('GET', 'appointments?status=BOOKED', undefined, user.token))[0].charge_status, 'PREPAID')
    await enter(admin, 'clock');const frozen = await page.locator('[data-testid="business-time"]').textContent(), realBefore = await page.locator('[data-testid="real-time"]').textContent()
    await page.waitForFunction(value => document.querySelector('[data-testid="real-time"]')?.textContent !== value, realBefore)
    assert.equal(await page.locator('[data-testid="business-time"]').textContent(), frozen)
    fs.mkdirSync(path.join(root, '.screenshots', 'single-v13'), { recursive: true });await page.screenshot({ path: path.join(root, '.screenshots', 'single-v13', 'rooms-dual-clock.png'), fullPage: true })
    // No online page/GET query may cause cleanup in this check: observe the real scheduled job via SQL only.
    const jobUser = await resident('background'), jobAppointment = await api('POST', 'appointments', { shift_id: second, request_key: crypto.randomUUID(), accept_payment_policy: true, payment_policy: 'SIMULATED_20PCT_24H_V1' }, jobUser.token)
    const jobRow = (await api('GET', 'appointments', undefined, jobUser.token))[0]
    await page.close();page = null
    const yaml = fs.readFileSync(path.join(root, 'backend/src/main/resources/application.yml'), 'utf8')
    const dbUser = process.env.MYSQL_USER || yaml.match(/^    username: (.+)$/m)[1].trim(), dbPassword = process.env.MYSQL_PASSWORD || yaml.match(/^    password: (.+)$/m)[1].trim()
    clientFile = path.join(root, '.runtime', 'verify-expiry-job.cnf');fs.writeFileSync(clientFile, `[client]\nuser=${dbUser}\npassword="${dbPassword.replaceAll('\\', '\\\\').replaceAll('"', '\\"')}"\nhost=localhost\nport=3306\ndefault-character-set=utf8mb4\n`)
    await api('PUT', 'demo-clock/control', { action: 'SET', mode: 'RUNNING', time: iso(civil(jobRow.payment_deadline) - 3000) }, admin.token)
    let status = ''
    for (let i = 0; i < 15; i++) { status = execFileSync('mysql.exe', ['--defaults-extra-file=' + clientFile, '--database=vaccine_single_v13', '--batch', '--skip-column-names', '--execute=SELECT status FROM appointment WHERE appointment_id=' + Number(jobAppointment.appointment_id)], { encoding: 'utf8' }).trim();if (status === 'PAYMENT_EXPIRED') break;await new Promise(resolve => setTimeout(resolve, 1000)) }
    assert.equal(status, 'PAYMENT_EXPIRED', 'Scheduled cleanup must run with no online page or business query')
    assert.deepEqual(errors, []);report = { result: 'PASS', roomsUI: true, parallelRooms: true, sameRoomAndNurseBlocked: true, catalogueBookingUI: true, capacityLimit: 10, deadlineExpiryAndRebooking: true, prepaidPreserved: true, dualClocks: true, clocksHiddenElsewhere: true, backgroundJobWithoutPage: true }
  } finally {
    try {
      // Settle before resetting time: simulated payments may have happened ahead of real time.
      if (context && scheduler) {
        for (const id of drafts) { const r = await context.request.delete(base + `/api/shifts/${id}`, { headers: { Authorization: 'Bearer ' + scheduler } });assert.equal(r.status(), 200, 'Failed to remove fixture draft') }
        for (const id of shifts) { const r = await context.request.post(base + `/api/shifts/${id}/cancel`, { data: { reason: '虚构场地UI验证结束' }, headers: { Authorization: 'Bearer ' + scheduler } });assert.equal(r.status(), 200, 'Failed to release fixture reservations') }
      }
    } finally {
      try { if (context && admin && controlled) { const r = await context.request.put(base + '/api/demo-clock/control', { data: { action: 'RESET' }, headers: { Authorization: 'Bearer ' + admin.token } });assert.equal(r.status(), 200, 'Failed to restore real time') } }
      finally { if (clientFile && fs.existsSync(clientFile)) fs.unlinkSync(clientFile);await browser.close() }
    }
  }
  console.log(JSON.stringify(report))
})().catch(error => { console.error(error.stack);process.exitCode = 1 })
