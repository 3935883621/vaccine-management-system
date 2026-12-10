// Local fictitious demonstration data. Exercises actual nurse registration and clinical forms.
const { chromium } = require('playwright')
const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const crypto = require('node:crypto')
const root = path.resolve(__dirname, '..')
const config = JSON.parse(fs.readFileSync(path.join(root, 'server.config.json'), 'utf8'))
assert.equal(config.database.name, 'vaccine_single_v13')
const base = `http://localhost:${config.frontend.port}`
const iso = millis => new Date(millis).toISOString().slice(0, 19)
const millis = value => Date.parse(String(value).slice(0, 19) + 'Z')
;(async () => {
  const browser = await chromium.launch({ headless: true, executablePath: 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe' })
  let page, admin, scheduler, shift, controlled = false, finished = false
  const errors = []
  try {
    page = await browser.newPage({ viewport: { width: 1600, height: 1100 } })
    page.on('pageerror', error => errors.push(error.message))
    async function api(method, url, data, token) {
      const response = await page.request.fetch(base + '/api/' + url, { method, data, headers: token ? { Authorization: 'Bearer ' + token } : {} })
      const body = await response.json();assert.equal(response.status(), 200, body.message);return body.data
    }
    const accounts = (await (await page.request.get(base + '/__demo/accounts')).json()).data
    async function shortcut(role) {
      const account = accounts.find(a => a.role === role);assert.ok(account, `Missing ${role} demo account`)
      const response = await page.request.post(base + '/__demo/login', { data: { username: account.username } })
      const body = await response.json();assert.equal(body.code, 200, body.message);return body.data
    }
    async function enter(data, route) {
      await page.goto(base + '/login')
      await page.evaluate(login => localStorage.setItem('vaccine_single_v13_auth', JSON.stringify(login)), data)
      await page.goto(base + '/console/' + route)
      await page.waitForFunction(() => !document.querySelector('.clinic-main .el-loading-mask'))
    }
    async function fill(label, value) {
      await page.getByRole('dialog').locator('.el-form-item').filter({ has: page.getByText(label, { exact: true }) }).locator('input').first().fill(value)
    }
    async function save() { await page.getByRole('button', { name: '确认保存', exact: true }).click();await page.getByRole('dialog').waitFor({ state: 'hidden' }) }
    admin = await shortcut('SUPER_ADMIN');scheduler = (await shortcut('SCHEDULER')).token
    const manager = await shortcut('STAFF_MANAGER'), purchaser = (await shortcut('PURCHASER')).token
    const clock = await api('GET', 'demo-clock');assert.equal(clock.mode, 'REAL', 'Restore active manual demonstration first')
    const tag = Date.now().toString(), username = 'ui_nurse_' + tag, password = 'UI-' + crypto.randomUUID() + '!'
    await enter(manager, 'nurses')
    await page.getByRole('button', { name: '录入护士并注册账号', exact: true }).click()
    for (const [label, value] of [['护士姓名', '虚构UI接种护士-' + tag], ['联系电话（11位手机号）', '13800000000'], ['专业资格核验记录', '虚构UI资格核验'], ['培训核验记录', '虚构UI培训核验'], ['护士登录账号', username], ['初始密码（至少10位）', password]]) await fill(label, value)
    await save()
    const nurseRow = page.locator('.el-table__row').filter({ hasText: username });await nurseRow.waitFor()
    await nurseRow.getByRole('button', { name: '编辑资料', exact: true }).click()
    await fill('联系电话（11位手机号）', '13900000000');await save()
    const nurse = await api('POST', 'auth/login', { username, password })
    const profile = await api('GET', 'nurse-profile', undefined, nurse.token)
    assert.equal(profile.phone, '13900000000')
    const room = await api('POST', 'rooms', { code: 'UI-NURSE-' + tag, name: '虚构护士验证接种室-' + tag, location: '虚构UI楼层', max_shift_capacity: 20 }, admin.token)
    const vaccine = await api('POST', 'vaccines', { name: '虚构护士UI疫苗-' + tag, specification: '虚构演示，1剂/支' }, admin.token)
    const now = millis(clock.business_time)
    let start = Date.parse(iso(now + 2 * 86400000).slice(0, 10) + 'T13:00:00Z')
    const existing = await api('GET', 'shifts', undefined, scheduler)
    while (existing.some(s => s.status === 'PUBLISHED' && millis(s.starts_at) < start + 3600000 && millis(s.ends_at) > start)) start += 86400000
    const receipt = await api('POST', 'receipts', { vaccine_id: vaccine.vaccine_id, manufacturer: '虚构UI企业', license_holder: '虚构持有人', batch_no: 'NURSE-UI-' + tag, expiry_date: iso(start + 365 * 86400000).slice(0, 10), service_category: 'NON_PROGRAM', mode: 'PURCHASE', quantity: 5, packaging: '虚构5支×1剂', unit_price: '100.0000', other_amount: '0.00', voucher_line: 'NURSE-UI-' + tag, source_cdc: '虚构合规来源', distributor: '虚构配送', acceptance_ref: '虚构验收', temperature_ref: '虚构温度', settlement_ref: '虚构结算单', received_at: iso(now - 60000) }, purchaser)
    await api('PUT', `batches/${receipt.batch_id}/price`, { vaccine_fee: '100.00', service_fee: '20.00', price_region: '虚构地区', price_basis: '仅供护士UI验证', price_valid_from: iso(now - 86400000).slice(0, 10), price_valid_to: iso(start + 90 * 86400000).slice(0, 10) }, admin.token)
    shift = (await api('POST', 'shifts', { room_id: room.room_id, staff_id: profile.staff_id, batch_id: receipt.batch_id, starts_at: iso(start), ends_at: iso(start + 3600000), capacity: 2 }, scheduler)).shift_id
    await api('POST', `shifts/${shift}/publish`, {}, scheduler)
    const residentName = 'ui_nurse_res_' + tag, residentPassword = 'UI-' + crypto.randomUUID() + '!'
    await api('POST', 'auth/register', { username: residentName, password: residentPassword, name: '虚构护士UI居民', birth_date: '2000-01-01', phone: '13800000000', document_type: 'PASSPORT', document_no: 'NURSE-UI-' + tag })
    const resident = (await api('POST', 'auth/login', { username: residentName, password: residentPassword })).token
    const appointment = await api('POST', 'appointments', { shift_id: shift, request_key: crypto.randomUUID(), accept_payment_policy: true, payment_policy: 'SIMULATED_20PCT_24H_V1' }, resident)
    await api('POST', `appointments/${appointment.appointment_id}/prepay`, { request_key: crypto.randomUUID() }, resident)
    controlled = true;await api('PUT', 'demo-clock/control', { action: 'SET', mode: 'FROZEN', time: iso(start) }, admin.token)
    await enter(nurse, 'nurse-profile')
    await page.getByRole('heading', { name: '我的护士主页', exact: true }).waitFor()
    assert.ok((await page.locator('.el-descriptions').textContent()).includes('虚构UI资格核验'))
    await page.getByRole('button', { name: '进入接种工作台', exact: true }).click()
    await page.getByRole('button', { name: '专业核查', exact: true }).click()
    await fill('核查记录引用', '虚构UI核查记录');await fill('告知及同意书引用（通过时必填）', '虚构UI同意书');await save()
    await api('POST', `appointments/${appointment.appointment_id}/simulate-balance`, { request_key: crypto.randomUUID() }, resident)
    await page.getByRole('button', { name: '刷新数据', exact: true }).click()
    await page.getByRole('button', { name: '登记实际接种', exact: true }).click()
    await fill('实际接种部位', '虚构演示部位');await fill('实际接种途径', '虚构演示途径');await fill('实际剂量及单位', '虚构1剂');await fill('最小包装识别/追溯信息', 'NURSE-UI-TRACE-' + tag);await fill('接种过程记录及备注', '虚构UI接种记录');await save()
    await api('PUT', 'demo-clock/control', { action: 'SET', mode: 'FROZEN', time: iso(start + 1800000) }, admin.token)
    await page.waitForResponse(async r => r.url().endsWith('/api/demo-clock') && (await r.json()).data.business_time === iso(start + 1800000))
    await page.getByRole('button', { name: '刷新数据', exact: true }).click()
    await page.getByRole('button', { name: '留观结果', exact: true }).click();await fill('留观结果记录', '虚构UI留观无异常');await save()
    const record = (await api('GET', 'appointments', undefined, nurse.token)).find(a => a.appointment_id === appointment.appointment_id)
    assert.equal(record.vaccination_site, '虚构演示部位');assert.equal(record.dose_description, '虚构1剂');assert.ok(record.observation_end)
    await api('PUT', 'demo-clock/control', { action: 'SET', mode: 'FROZEN', time: iso(start + 3600000) }, admin.token)
    await api('POST', `shifts/${shift}/end`, { service_checked: true }, scheduler);finished = true
    fs.mkdirSync(path.join(root, '.screenshots', 'single-v13'), { recursive: true })
    await page.screenshot({ path: path.join(root, '.screenshots', 'single-v13', 'nurse-work.png'), fullPage: true })
    const stock = (await api('GET', 'batches', undefined, purchaser)).find(b => b.batch_id === receipt.batch_id)
    assert.equal(stock.physical_quantity, 4);assert.equal(stock.reserved_quantity, 0);assert.deepEqual(errors, [])
    console.log(JSON.stringify({ result: 'PASS', nurseRegistrationUI: true, nurseProfile: true, precheck: true, clinicalFields: true, observation: true, physical: 4, reserved: 0 }))
  } finally {
    if (page && admin && controlled) {
      const reset = await page.request.put(base + '/api/demo-clock/control', { headers: { Authorization: 'Bearer ' + admin.token }, data: { action: 'RESET' } });assert.equal(reset.status(), 200)
    }
    if (page && shift && scheduler && !finished) await page.request.post(base + `/api/shifts/${shift}/cancel`, { headers: { Authorization: 'Bearer ' + scheduler }, data: { reason: '虚构UI验证结束，清理演示班次' } })
    await browser.close()
  }
})().catch(error => { console.error(error.message);process.exitCode = 1 })
