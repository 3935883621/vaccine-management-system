// Adjusts only demonstration time; always restores real time and creates no business records.
const { chromium } = require('playwright'), fs = require('node:fs'), assert = require('node:assert/strict')
const cfg = JSON.parse(fs.readFileSync('server.config.json', 'utf8')), accounts = JSON.parse(fs.readFileSync('.runtime/simple/demo-accounts.json', 'utf8'))
assert.equal(cfg.database.name, 'vaccine_simple_v1')
const base = `http://localhost:${cfg.frontend.port}`
;(async () => {
  const browser = await chromium.launch({ headless: true, executablePath: 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe' });let page, admin
  try {
    page = await browser.newPage()
    async function login(role) { const account = accounts.find(a => a.role === role);return (await (await page.request.post(base + '/api/auth/login', { data: { username: account.username, password: account.password } })).json()).data }
    admin = await login('SUPER_ADMIN');const resident = await login('RESIDENT'), nurse = await login('NURSE')
    const headers = { Authorization: 'Bearer ' + admin.token }
    assert.equal((await page.request.put(base + '/api/demo-clock/control', { headers: { Authorization: 'Bearer ' + nurse.token }, data: { action: 'RESET' } })).status(), 403)
    const moved = await page.request.put(base + '/api/demo-clock/control', { headers, data: { action: 'SET', mode: 'FROZEN', time: '2050-01-01T09:00:00' } });assert.equal(moved.status(), 200)
    const time = (await (await page.request.get(base + '/api/business-time', { headers: { Authorization: 'Bearer ' + resident.token } })).json()).data;assert.equal(time.business_time, '2050-01-01T09:00:00')
    const shifts = (await (await page.request.get(base + '/api/shifts', { headers: { Authorization: 'Bearer ' + resident.token } })).json()).data;assert.ok(shifts.every(s => s.starts_at > '2050-01-01T09:00:00'))
    await page.goto(base + '/login');await page.evaluate(data => localStorage.setItem('vaccine_simple_v1_auth', JSON.stringify(data)), admin);await page.goto(base + '/console/clock')
    await page.locator('[data-testid="business-time"]').waitFor();assert.ok((await page.locator('[data-testid="business-time"]').textContent()).includes('2050-01-01 09:00:00'))
    const real = await page.locator('[data-testid="real-time"]').textContent();await page.waitForFunction(value => document.querySelector('[data-testid="real-time"]')?.textContent !== value, real)
    assert.ok((await page.locator('[data-testid="business-time"]').textContent()).includes('2050-01-01 09:00:00'))
    await page.getByRole('button', { name: '恢复真实时间', exact: true }).click();await page.getByText('真实时间 · 北京时间', { exact: true }).waitFor()
    await page.goto(base + '/console/accounts');assert.equal(await page.locator('[data-testid="business-time"],[data-testid="real-time"]').count(), 0)
    console.log('PASS: super-admin-only control, shared business time, frozen/real clocks, console-only display')
  } finally { try { if (admin) { const reset = await page.request.put(base + '/api/demo-clock/control', { headers: { Authorization: 'Bearer ' + admin.token }, data: { action: 'RESET' } });assert.equal(reset.status(), 200) } } finally { await browser.close() } }
})().catch(e => { console.error(e.message);process.exitCode = 1 })
