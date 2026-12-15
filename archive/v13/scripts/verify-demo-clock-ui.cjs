// Local demo clock check. Forward movement may expire unpaid bookings; restores real time.
const { chromium } = require('playwright')
const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const root = path.resolve(__dirname, '..')
const config = JSON.parse(fs.readFileSync(path.join(root, 'server.config.json'), 'utf8'))
assert.equal(config.database.name, 'vaccine_single_v13')
const base = `http://localhost:${config.frontend.port}`
;(async () => {
  const browser = await chromium.launch({ headless: true, executablePath: 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe' })
  let admin, page, controlled = false
  try {
    const context = await browser.newContext({ viewport: { width: 1600, height: 1150 }, timezoneId: 'UTC' })
    page = await context.newPage()
    const errors = []
    page.on('pageerror', error => errors.push(error.message))
    const shortcuts = (await (await page.request.get(base + '/__demo/accounts')).json()).data
    async function login(role) {
      const account = shortcuts.find(a => a.role === role)
      assert.ok(account, `Missing ${role} shortcut`)
      const body = await (await page.request.post(base + '/__demo/login', { data: { username: account.username } })).json()
      assert.equal(body.code, 200, body.message)
      return body.data
    }
    admin = await login('SUPER_ADMIN')
    const initial = await (await page.request.get(base + '/api/demo-clock')).json()
    assert.equal(initial.data.mode, 'REAL', 'Restore any active manual demonstration before running this verification')
    await page.goto(base + '/login')
    await page.evaluate(data => localStorage.setItem('vaccine_single_v13_auth', JSON.stringify(data)), admin)
    await page.goto(base + '/console/clock')
    await page.getByRole('heading', { name: '移动业务时间' }).waitFor()
    await page.waitForFunction(() => !document.querySelector('.clinic-main .el-loading-mask'))
    const target = page.locator('.clock-form input').first()
    await target.fill('2050-01-01 08:00:00')
    await target.press('Enter')
    controlled = true
    await page.getByRole('button', { name: '跳转到目标时间', exact: true }).click()
    await page.waitForFunction(() => document.querySelector('[data-testid="business-time"]')?.textContent.includes('2050-01-01 08:00:00'))
    const residentContext = await browser.newContext({ timezoneId: 'America/New_York' })
    const resident = await residentContext.newPage()
    resident.on('pageerror', error => errors.push(error.message))
    await resident.goto(base + '/login')
    const residentLogin = await login('RESIDENT')
    await resident.evaluate(data => localStorage.setItem('vaccine_single_v13_auth', JSON.stringify(data)), residentLogin)
    await resident.goto(base + '/console/appointments')
    await resident.getByRole('heading', { name: '我的预约与费用', exact: true }).waitFor()
    assert.equal(await resident.locator('[data-testid="business-time"], [data-testid="real-time"]').count(), 0)
    const residentShifts = await (await resident.request.get(base + '/api/shifts', { headers: { Authorization: 'Bearer ' + residentLogin.token } })).json()
    assert.deepEqual(residentShifts.data, [])
    assert.equal(await resident.getByRole('link', { name: '演示时间控制台', exact: true }).count(), 0)
    await page.getByRole('button', { name: '回拨1小时', exact: true }).click()
    await page.waitForFunction(() => document.querySelector('[data-testid="business-time"]')?.textContent.includes('2050-01-01 07:00:00'))
    const frozen = await page.locator('[data-testid="business-time"]').textContent()
    // Polling must preserve an exact frozen target, even with different browser time zones.
    await page.waitForResponse(r => r.url().endsWith('/api/demo-clock') && r.request().method() === 'GET')
    assert.equal(await page.locator('[data-testid="business-time"]').textContent(), frozen)
    await page.getByRole('button', { name: '继续走时', exact: true }).click()
    await page.getByText('系统业务时间 · 演示时间 · 运行中', { exact: true }).waitFor()
    await page.waitForFunction(() => !document.querySelector('[data-testid="business-time"]')?.textContent.includes('07:00:00'))
    await page.getByRole('button', { name: '暂停时间', exact: true }).click()
    await page.getByText('系统业务时间 · 演示时间 · 已暂停', { exact: true }).waitFor()
    fs.mkdirSync(path.join(root, '.screenshots', 'single-v13'), { recursive: true })
    await page.screenshot({ path: path.join(root, '.screenshots', 'single-v13', 'demo-clock.png'), fullPage: true })
    await page.getByRole('button', { name: '恢复真实时间', exact: true }).click()
    await page.getByRole('button', { name: '确定', exact: true }).click()
    await page.getByText('系统业务时间 · 真实时间', { exact: true }).waitFor()
    assert.equal(await resident.locator('[data-testid="business-time"], [data-testid="real-time"]').count(), 0)
    assert.deepEqual(errors, [])
    console.log(JSON.stringify({ result: 'PASS', arbitraryFuture: true, crossRoleSync: true, timezoneIndependent: true, rewind: true, freezeAndRun: true, restoredRealTime: true }))
  } finally {
    if (controlled && admin && page) {
      const response = await page.request.put(base + '/api/demo-clock/control', { headers: { Authorization: 'Bearer ' + admin.token }, data: { action: 'RESET' } })
      assert.equal(response.status(), 200, 'Failed to restore real time')
    }
    await browser.close()
  }
})().catch(error => { console.error(error.message); process.exitCode = 1 })
