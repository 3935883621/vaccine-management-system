// Run against the local, isolated demonstration database only. All payment events are simulated.
const { chromium } = require('playwright')
const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const crypto = require('node:crypto')
const root = path.resolve(__dirname, '..')
const config = JSON.parse(fs.readFileSync(path.join(root, 'server.config.json'), 'utf8'))
assert.equal(config.database.name, 'vaccine_single_v13', 'Only run against the local demonstration database')
const base = `http://localhost:${config.frontend.port}`
const output = path.join(root, '.screenshots', 'single-v13')
fs.mkdirSync(output, { recursive: true })
const local = date => new Date(date.getTime() - date.getTimezoneOffset() * 60000).toISOString().slice(0, 19)
;(async () => {
  const browser = await chromium.launch({ headless: true, executablePath: 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe' })
  let page, scheduler, shifts = []
  try {
    page = await browser.newPage({ viewport: { width: 1600, height: 1100 } })
    const errors = []
    page.on('pageerror', error => errors.push(error.message))
    async function api(method, url, data, token) {
      const response = await page.request.fetch(base + '/api/' + url, { method, data, headers: token ? { Authorization: 'Bearer ' + token } : {} })
      const body = await response.json()
      assert.equal(response.status(), 200, body.message)
      return body.data
    }
    const shortcuts = (await (await page.request.get(base + '/__demo/accounts')).json()).data
    async function shortcut(role) {
      const account = shortcuts.find(a => a.role === role)
      assert.ok(account, `Missing ${role} shortcut`)
      const response = await page.request.post(base + '/__demo/login', { data: { username: account.username } })
      const body = await response.json()
      assert.equal(response.status(), 200, body.message)
      return body.data.token
    }
    const admin = await shortcut('SUPER_ADMIN'), purchaser = await shortcut('PURCHASER')
    scheduler = await shortcut('SCHEDULER')
    const tag = Date.now().toString(), now = new Date()
    const room = await api('POST', 'rooms', { code: 'UI-PREPAY-' + tag, name: '虚构支付验证接种室-' + tag, location: '虚构UI楼层', max_shift_capacity: 20 }, admin)
    const vaccine = await api('POST', 'vaccines', { name: '虚构模拟预付验证-' + tag, specification: '虚构演示，1剂/支' }, admin)
    const managerUsername = 'ui_manager_' + tag, managerPassword = 'UI-' + crypto.randomUUID() + '!'
    await api('POST', 'accounts', { username: managerUsername, password: managerPassword, display_name: '虚构护士管理验证', role: 'STAFF_MANAGER' }, admin)
    const manager = (await api('POST', 'auth/login', { username: managerUsername, password: managerPassword })).token
    const staff = await api('POST', 'staff', { name: '虚构支付验证护士-' + tag, qualification_ref: '虚构资格核验', training_ref: '虚构培训核验', username: 'ui_nurse_' + tag, password: 'UI-' + crypto.randomUUID() + '!', phone: '13800000000' }, manager)
    const receipt = await api('POST', 'receipts', { vaccine_id: vaccine.vaccine_id, manufacturer: '虚构UI生产企业', license_holder: '虚构UI许可持有人', batch_no: 'UI-PREPAY-' + tag, expiry_date: local(new Date(now.getFullYear() + 1, now.getMonth(), now.getDate())).slice(0, 10), service_category: 'NON_PROGRAM', mode: 'PURCHASE', quantity: 10, packaging: '虚构10支×1剂', unit_price: '100.0000', other_amount: '0.00', voucher_line: 'UI-PREPAY-RECEIPT-' + tag, source_cdc: '虚构供货来源', distributor: '虚构配送', acceptance_ref: '虚构验收', temperature_ref: '虚构温度', settlement_ref: '虚构结算单', received_at: local(new Date(now.getTime() - 60000)) }, purchaser)
    await api('PUT', `batches/${receipt.batch_id}/price`, { vaccine_fee: '100.00', service_fee: '20.00', price_region: '虚构验证地区', price_basis: '仅供模拟支付UI验证，不是实际收费标准', price_valid_from: local(now).slice(0, 10), price_valid_to: local(new Date(now.getTime() + 90 * 86400000)).slice(0, 10) }, admin)
    const existing = await api('GET', 'shifts', undefined, scheduler)
    async function createShift(start, late) {
      start.setMinutes(0, 0, 0)
      while (existing.some(s => s.status === 'PUBLISHED' && new Date(s.starts_at) < new Date(start.getTime() + 1800000) && new Date(s.ends_at) > start)) start = new Date(start.getTime() + 3600000)
      if (late) assert.ok(start - now < 24 * 3600000, 'No free late-cancellation test slot')
      const end = new Date(start.getTime() + 1800000)
      assert.equal(start.getDate(), end.getDate())
      const result = await api('POST', 'shifts', { room_id: room.room_id, staff_id: staff.staff_id, batch_id: receipt.batch_id, starts_at: local(start), ends_at: local(end), capacity: 2 }, scheduler)
      shifts.push(result.shift_id)
      await api('POST', `shifts/${result.shift_id}/publish`, {}, scheduler)
      return result.shift_id
    }
    const late = await createShift(new Date(now.getTime() + 2 * 3600000), true)
    const early = await createShift(new Date(now.getTime() + 48 * 3600000), false)
    const username = 'ui_prepay_' + tag, password = 'UI-' + crypto.randomUUID() + '!'
    await api('POST', 'auth/register', { username, password, name: '虚构支付验证居民-' + tag, birth_date: '2000-01-01', phone: '13800000000', document_type: 'PASSPORT', document_no: 'UI-PREPAY-' + tag })
    const resident = (await api('POST', 'auth/login', { username, password })).token
    const appointments = []
    for (const shift of [early, late]) appointments.push(await api('POST', 'appointments', { shift_id: shift, request_key: crypto.randomUUID(), accept_payment_policy: true, payment_policy: 'SIMULATED_20PCT_24H_V1' }, resident))
    await page.goto(base + '/login')
    await page.locator('input').nth(0).fill(username)
    await page.locator('input').nth(1).fill(password)
    await page.getByRole('button', { name: '登录', exact: true }).click()
    await page.waitForURL('**/console/shifts')
    await page.getByRole('link', { name: '我的预约与费用', exact: true }).click()
    await page.waitForFunction(() => !document.querySelector('.clinic-main .el-loading-mask'))
    for (let i = 0; i < appointments.length; i++) {
      const appointment = appointments[i]
      const row = page.locator('.el-table__body-wrapper .el-table__row').filter({ hasText: appointment.appointment_no })
      const payButton = row.getByRole('button', { name: '模拟支付预付款', exact: true })
      await payButton.waitFor()
      const style = await payButton.evaluate(b => ({ background: getComputedStyle(b).backgroundColor, border: getComputedStyle(b).borderTopWidth, link: b.classList.contains('is-link') }))
      assert.notEqual(style.background, 'rgba(0, 0, 0, 0)'); assert.equal(style.border, '0px'); assert.equal(style.link, false)
      await payButton.click()
      await page.getByText(/确认模拟支付20%预付款 ¥24.00/).waitFor()
      await page.getByRole('button', { name: '确定', exact: true }).click()
      await row.getByText('已预付，待尾款', { exact: true }).waitFor()
      await row.getByRole('button', { name: '取消预约', exact: true }).click()
      const dialog = page.getByRole('dialog')
      await dialog.getByText(i === 0 ? /本次退款¥24.00，留存取消费¥0.00/ : /本次退款¥0.00，留存取消费¥24.00/).waitFor()
      await dialog.getByRole('textbox').fill('虚构UI取消分档验证')
      await page.getByRole('button', { name: '确认保存', exact: true }).click()
      await dialog.waitFor({ state: 'hidden' })
      await row.getByText(i === 0 ? '已退款' : '预付款已留存', { exact: true }).waitFor()
    }
    const own = await api('GET', 'appointments', undefined, resident)
    assert.equal(Number(own.find(a => a.appointment_id === appointments[0].appointment_id).refunded), 24)
    assert.equal(Number(own.find(a => a.appointment_id === appointments[1].appointment_id).retained_amount), 24)
    await page.screenshot({ path: path.join(output, 'prepayment-resident.png'), fullPage: true })
    const today = local(new Date()).slice(0, 10)
    const report = await api('GET', `finance?from=${today}&to=${today}&batch_id=${receipt.batch_id}`, undefined, admin)
    assert.equal(Number(report.summary.collected), 48)
    assert.equal(Number(report.summary.refunded), 24)
    assert.equal(Number(report.summary.net_collected), 24)
    assert.equal(Number(report.summary.cancellation_fee), 24)
    assert.ok(report.transactions.every(t => t.simulated === 1 && t.source_system === 'SIMULATOR'))
    const invalidButtons = await page.locator('.clinic-main .el-table .el-button').evaluateAll(buttons => buttons.filter(b => b.classList.contains('is-link') || b.classList.contains('is-text') || getComputedStyle(b).backgroundColor === 'rgba(0, 0, 0, 0)' || getComputedStyle(b).borderTopWidth !== '0px').length)
    assert.equal(invalidButtons, 0)
    const stock = await api('GET', 'batches', undefined, scheduler)
    assert.equal(stock.find(b => b.batch_id === receipt.batch_id).physical_quantity, 10)
    assert.deepEqual(errors, [])
    const result = { passed: ['居民模拟预付24元', '提前至少24小时自动退24元', '不足24小时留存24元', '原费用与结算应收分离', '模拟流水与取消费统计', '列表操作纯色按钮'], pageErrors: errors, batch_id: receipt.batch_id, physical_quantity: 10 }
    fs.writeFileSync(path.join(output, 'prepayment-ui-result.json'), JSON.stringify(result, null, 2))
    console.log(JSON.stringify(result))
  } finally {
    if (page && scheduler) for (const id of shifts) {
      const response = await page.request.post(base + `/api/shifts/${id}/cancel`, { data: { reason: '虚构UI验证结束，关闭测试场次' }, headers: { Authorization: 'Bearer ' + scheduler } }).catch(() => null)
      if (response && !response.ok()) console.error(`Test shift ${id} cleanup requires review`)
    }
    await browser.close()
  }
})().catch(error => { console.error(error.message); process.exitCode = 1 })
