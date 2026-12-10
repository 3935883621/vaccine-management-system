// Read-only smoke check of the generated CURRENT_DEMO_V1 dataset. No business/time mutations.
const { chromium } = require('playwright')
const fs = require('node:fs')
const path = require('node:path')
const assert = require('node:assert/strict')
const root = path.resolve(__dirname, '..')
const config = JSON.parse(fs.readFileSync(path.join(root, 'server.config.json'), 'utf8'))
const manifest = JSON.parse(fs.readFileSync(path.join(root, '.runtime', 'current-demo-manifest.json'), 'utf8'))
assert.equal(config.database.name, 'vaccine_single_v13');assert.equal(manifest.state, 'READY')
const base = `http://localhost:${config.frontend.port}`
;(async () => {
  const browser = await chromium.launch({ headless: true, executablePath: 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe' })
  try {
    const page = await browser.newPage({ viewport: { width: 1600, height: 1100 } }), errors = [], checked = []
    page.on('pageerror', error => errors.push(error.message))
    const list = (await (await page.request.get(base + '/__demo/accounts')).json()).data
    assert.equal(list.length, 6)
    for (const [role, route, heading] of [['SUPER_ADMIN', 'finance', '金额与结算'], ['SCHEDULER', 'shifts', '班次与排班'], ['PURCHASER', 'receipts', '采购入库'], ['STAFF_MANAGER', 'nurses', '护士资料与账号'], ['NURSE', 'nurse-profile', '我的护士主页'], ['RESIDENT', 'shifts', '可约班次']]) {
      await page.goto(base + '/login')
      await page.locator('.demo-toggle').click()
      const account = list.find(a => a.role === role);assert.ok(account)
      await page.getByRole('button', { name: account.label, exact: true }).click()
      await page.waitForURL(`**/console/${route}`)
      await page.getByRole('heading', { name: heading, exact: true, level: 1 }).waitFor()
      await page.waitForFunction(() => !document.querySelector('.clinic-main .el-loading-mask'))
      assert.equal(await page.locator('[data-testid="business-time"], [data-testid="real-time"], .business-clock').count(), 0)
      if (role === 'STAFF_MANAGER') assert.ok(await page.locator('.el-table__row').count() >= 3)
      if (role === 'NURSE') {
        await page.getByRole('button', { name: '进入接种工作台', exact: true }).click()
        await page.getByRole('button', { name: '接种详情', exact: true }).first().click()
        const detail = page.getByRole('dialog', { name: '接种与留观详情' });await detail.waitFor()
        assert.ok((await detail.textContent()).includes('虚构演示部位'))
        await detail.locator('.el-dialog__headerbtn').click()
      }
      if (role === 'RESIDENT') {
        assert.equal(account.username, 'demo_resident_pending')
        await page.getByRole('link', { name: '我的预约与费用', exact: true }).click()
        await page.waitForFunction(() => document.body.textContent.includes('待模拟预付') || document.body.textContent.includes('支付超时已失效'))
        fs.mkdirSync(path.join(root, '.screenshots', 'single-v13'), { recursive: true })
        await page.screenshot({ path: path.join(root, '.screenshots', 'single-v13', 'current-demo-pending.png'), fullPage: true })
      }
      checked.push(role)
      await page.getByRole('button', { name: '退出', exact: true }).click();await page.waitForURL('**/login')
    }
    assert.deepEqual(errors, [])
    console.log(JSON.stringify({ result: 'PASS', dataset: manifest.version, roleShortcuts: checked.length, nurseDetails: true, residentBookingState: true, clock: 'REAL', pageErrors: 0 }))
  } finally { await browser.close() }
})().catch(error => { console.error(error.message);process.exitCode = 1 })
