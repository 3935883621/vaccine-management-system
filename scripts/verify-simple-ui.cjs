// Local fictitious fixtures. Uses fixed future timetable periods; no time-control API or direct business-table writes.
const { chromium } = require('playwright')
const fs = require('node:fs'), path = require('node:path'), crypto = require('node:crypto'), assert = require('node:assert/strict')
const root = path.resolve(__dirname, '..'), cfg = JSON.parse(fs.readFileSync(path.join(root, 'server.config.json'), 'utf8'))
assert.equal(cfg.database.name, 'vaccine_simple_v1')
const base = `http://localhost:${cfg.frontend.port}`, credentials = JSON.parse(fs.readFileSync(path.join(root, '.runtime/simple/demo-accounts.json'), 'utf8'))
const civil = milliseconds => new Date(milliseconds + 8 * 3600000).toISOString().slice(0, 19)
;(async () => {
  const browser = await chromium.launch({ headless: true, executablePath: 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe' })
  let page
  try {
    page = await browser.newPage({ viewport: { width: 1680, height: 1100 } });const errors = [], obsolete = []
    page.on('pageerror', e => errors.push(e.message))
    page.on('request', r => { if (/\/api\/(?:demo-clock|finance|ledger|records)|\/prepay|simulate-balance|observation/.test(r.url())) obsolete.push(r.url()) })
    async function api(method, url, data, token) { const response = await page.request.fetch(base + '/api/' + url, { method, data, headers: token ? { Authorization: 'Bearer ' + token } : {} });const body = await response.json();assert.equal(response.status(), 200, body.message);return body.data }
    async function login(role, account) { account ||= credentials.find(c => c.role === role);assert.ok(account);return api('POST', 'auth/login', { username: account.username, password: account.password }) }
    async function enter(data, section) { await page.goto(base + '/login');await page.evaluate(data => localStorage.setItem('vaccine_simple_v1_auth', JSON.stringify(data)), data);await page.goto(base + '/console/' + section);await page.getByRole('heading', { level: 1 }).waitFor();await page.waitForFunction(() => !document.querySelector('.el-loading-mask')); }
    async function field(label) { return page.locator('.el-dialog').locator('.el-form-item').filter({ has: page.getByText(label, { exact: true }) }) }
    async function fill(label, value) { const item = await field(label);await item.locator('input').first().fill(value);await item.locator('input').first().press('Tab') }
    async function choose(label, value) { const item = await field(label);await item.locator('.el-select').click();await page.getByRole('option', { name: value, exact: true }).click() }
    async function save() { const response = page.waitForResponse(r => r.url().includes('/api/') && ['POST', 'PUT'].includes(r.request().method()));await page.locator('.el-dialog').getByRole('button', { name: '保存', exact: true }).click();const r = await response;assert.equal(r.status(), 200, await r.text());await page.locator('.el-dialog').waitFor({ state: 'hidden' }) }
    const homes = { SUPER_ADMIN: ['accounts', '内部账号'], SCHEDULER: ['shifts', '班次与排班'], WAREHOUSE_ADMIN: ['receipts', '入库登记'], NURSE: ['nurse-profile', '我的护士主页'], RESIDENT: ['shifts', '可约班次'] }
    const shortcuts = (await (await page.request.get(base + '/__demo/accounts')).json()).data;assert.equal(shortcuts.length, 5)
    assert.equal(shortcuts.find(account => account.role === 'RESIDENT').username, 'simple_resident_booked')
    for (const [role, [section, heading]] of Object.entries(homes)) {
      await page.goto(base + '/login');await page.locator('.demo-toggle').click();const shortcut = shortcuts.find(c => c.role === role);assert.ok(shortcut)
      let loginRequests = 0
      const observeLogin = request => { if (request.url().endsWith('/api/auth/login')) loginRequests++ }
      page.on('request', observeLogin)
      const filled = page.waitForResponse(response => response.url().endsWith('/__demo/credentials'))
      await page.getByRole('button', { name: shortcut.label, exact: true }).click();await filled
      const usernameInput = page.locator('.login-panel input[autocomplete="username"]'), passwordInput = page.locator('.login-panel input[autocomplete="current-password"]')
      await page.waitForFunction(username => document.querySelector('input[autocomplete="username"]')?.value === username, shortcut.username)
      assert.equal(await usernameInput.inputValue(), shortcut.username)
      assert.ok(await passwordInput.inputValue() === credentials.find(c => c.username === shortcut.username).password, 'Selected demo password must be filled')
      assert.ok(page.url().endsWith('/login'));assert.equal(loginRequests, 0)
      assert.equal(await page.evaluate(() => localStorage.getItem('vaccine_simple_v1_auth')), null)
      await page.getByRole('button', { name: '登录', exact: true }).click();await page.waitForURL('**/console/' + section);page.off('request', observeLogin);await page.getByRole('heading', { name: heading, exact: true }).waitFor()
      assert.equal(await page.locator('[data-testid="business-time"],[data-testid="real-time"],.business-clock').count(), 0)
      assert.equal(await page.getByRole('link', { name: /金额|留观|时间控制|护士资料与账号/ }).count(), 0)
      await page.getByRole('button', { name: '退出', exact: true }).click()
    }
    const admin = await login('SUPER_ADMIN'), warehouse = await login('WAREHOUSE_ADMIN'), scheduler = await login('SCHEDULER')
    if (process.argv.includes('--read-only')) {
      const roomManifestPath = path.join(root, '.runtime/simple/room-demo-manifest.json')
      const standardManifest = JSON.parse(fs.readFileSync(path.join(root, '.runtime/simple/manifest.json'), 'utf8'))
      const roomManifest = fs.existsSync(roomManifestPath) ? JSON.parse(fs.readFileSync(roomManifestPath, 'utf8')) : { shift_ids: [standardManifest.shift_ids.upcoming, standardManifest.shift_ids.parallel], batch_no: 'SIMPLE-DEMO-001' }
      const shifts = (await api('GET', 'shifts', undefined, admin.token)).filter(s => roomManifest.shift_ids.includes(s.shift_id))
      assert.equal(shifts.length, 2);assert.equal(shifts[0].starts_at, shifts[1].starts_at);assert.equal(shifts[0].ends_at, shifts[1].ends_at)
      assert.notEqual(shifts[0].room_id, shifts[1].room_id);assert.notEqual(shifts[0].nurse_id, shifts[1].nurse_id)
      await enter(admin, 'rooms');await page.getByRole('heading', { name: '接种室管理', exact: true }).waitFor()
      await page.locator('.el-table__row').filter({ hasText: fs.existsSync(roomManifestPath) ? 'DEMO-ROOM-B' : 'ROOM-B' }).getByRole('button', { name: '编辑接种室', exact: true }).click()
      assert.ok((await page.locator('.el-dialog').textContent()).includes('每班人数上限'));await page.locator('.el-dialog').getByRole('button', { name: '返回', exact: true }).click()
      await enter(scheduler, 'shifts');await page.getByRole('button', { name: '创建班次', exact: true }).click()
      const allRooms = await api('GET', 'rooms', undefined, scheduler.token), selectedRoom = allRooms.find(r => r.code === (fs.existsSync(roomManifestPath) ? 'DEMO-ROOM-B' : 'ROOM-B'))
      await choose('接种室', `${selectedRoom.name} · ${selectedRoom.location} · 每班上限${selectedRoom.max_shift_capacity}`)
      const selectedVaccine = (await api('GET', 'vaccines', undefined, scheduler.token)).find(v => v.batch_no === roomManifest.batch_no)
      await choose('疫苗批次', `${selectedVaccine.name} · ${selectedVaccine.batch_no} · 可用${selectedVaccine.available_quantity}`)
      assert.ok((await page.locator('.el-dialog').textContent()).includes('容量上限：' + Math.min(selectedRoom.max_shift_capacity, selectedVaccine.available_quantity)));await page.locator('.el-dialog').getByRole('button', { name: '返回', exact: true }).click()
      await enter(admin, 'timetable');await page.getByText('09:00–10:00', { exact:true }).waitFor();assert.equal(await page.locator('.timetable tbody tr').count(),6)
      await page.locator('.timetable-toolbar input').first().fill(roomManifest.starts_at ? roomManifest.starts_at.slice(0,10) : standardManifest.upcoming.slice(0,10));await page.locator('.timetable-toolbar input').first().press('Enter');await page.getByRole('button',{name:'刷新课表',exact:true}).click();await page.locator('.timetable-shift').filter({hasText:'虚构多室演示疫苗'}).first().waitFor()
      const report = await api('GET', 'inventory-check', undefined, warehouse.token)
      for (const row of report) { assert.equal(Number(row.physical_difference), 0);assert.equal(Number(row.reserved_difference), 0) }
      const nurseLogin = await login('NURSE');await enter(nurseLogin, 'appointments')
      await page.locator('.el-table__row').filter({ hasText: '已接种' }).getByRole('button', { name: '详情', exact: true }).click();await page.getByText('SIMPLE-FAKE-TRACE-001', { exact: true }).waitFor();await page.locator('.el-dialog__headerbtn').click()
      const residentLogin = await login('RESIDENT');await enter(residentLogin, 'catalogue');await page.getByText('SIMPLE-DEMO-001', { exact: false }).first().waitFor()
      const payload = await api('GET', 'resident/vaccines', undefined, residentLogin.token);assert.ok(payload.some(v => v.batch_no === 'SIMPLE-DEMO-001'));assert.ok(payload.some(v => v.available_shifts.length > 0))
      assert.deepEqual(errors, []);assert.deepEqual(obsolete, [])
      fs.mkdirSync(path.join(root, '.screenshots/simple'), { recursive: true });await page.screenshot({ path: path.join(root, '.screenshots/simple/ready-demo.png'), fullPage: true })
      console.log(JSON.stringify({ result: 'PASS', readOnly: true, roleShortcuts: 5, historicalNurseResult: true, residentCatalogue: true, roomManagement: true, roomCapacityHint: true, parallelShifts: 2, fixedTimetable: true, inventoryReconciled: true, obsoleteRequests: 0, pageErrors: 0 }));return
    }
    const tag = crypto.randomUUID().slice(0, 8), nurseAccount = { username: 'ui_nurse_' + tag, password: 'UI-' + crypto.randomUUID() + '!' }
    await enter(admin, 'accounts');await page.getByRole('button', { name: '创建内部账号', exact: true }).click();await fill('账号', nurseAccount.username);await fill('初始密码（至少10位）', nurseAccount.password);await fill('姓名', '虚构UI护士-' + tag);await fill('手机号', '13800000000');await choose('身份', '护士');await fill('资格核验', '虚构资格');await fill('培训核验', '虚构培训');await save()
    const nurseLogin = await login('NURSE', nurseAccount), nurse = (await api('GET', 'nurses', undefined, scheduler.token)).find(n => n.name === '虚构UI护士-' + tag)
    await enter(warehouse, 'vaccines');await page.getByRole('button', { name: '新增疫苗批次', exact: true }).click()
    for (const [label, value] of [['疫苗名称', '虚构UI疫苗-' + tag], ['规格', '1剂/支'], ['生产企业', '虚构企业'], ['许可持有人', '虚构持有人'], ['批号', 'UI-' + tag], ['失效日期', civil(Date.now() + 365 * 86400000).slice(0, 10)]]) await fill(label, value)
    await save();const vaccine = (await api('GET', 'vaccines', undefined, warehouse.token)).find(v => v.batch_no === 'UI-' + tag)
    await page.getByRole('link', { name: '入库登记', exact: true }).click();await page.getByRole('button', { name: '确认入库', exact: true }).click();await choose('疫苗批次', `虚构UI疫苗-${tag} · UI-${tag}`);await fill('剂数', '20')
    for (const [label, value] of [['凭据行', 'UI-' + tag], ['包装换算', '20支，每支1剂'], ['来源机构', '虚构来源'], ['配送单位', '虚构配送'], ['验收引用', '虚构验收'], ['温度引用', '虚构温度']]) await fill(label, value)
    await save()
    const timetable = await api('GET','timetable-slots',undefined,scheduler.token)
    const current = (await api('GET','business-time',undefined,scheduler.token)).business_time
    let serviceDay=current.slice(0,10), chosen=timetable.slots.find(s => Date.parse(`${serviceDay}T${s.start}:00+08:00`) > Date.parse(current+'+08:00')+10*60000)
    if(!chosen){serviceDay=civil(Date.parse(current+'+08:00')+86400000).slice(0,10);chosen=timetable.slots[0]}
    await api('POST', 'rooms', { code: 'UI-' + tag.toUpperCase(), name: '虚构UI接种室-' + tag, location: '演示A区', max_shift_capacity: 10 }, admin.token)
    await enter(scheduler, 'shifts');await page.getByRole('button', { name: '创建班次', exact: true }).click();await choose('接种室', `虚构UI接种室-${tag} · 演示A区 · 每班上限10`);await choose('接种护士', nurse.name);await choose('疫苗批次', `虚构UI疫苗-${tag} · UI-${tag} · 可用20`)
    assert.ok((await page.locator('.el-dialog').textContent()).includes('容量上限：10'))
    assert.equal(await (await field('容量')).locator('input').inputValue(),'8')
    await fill('服务日期（北京时间）',serviceDay);await choose('课表时段',chosen.label);await fill('每人服务价格（元）','12.30');await save()
    const shift = (await api('GET', 'shifts', undefined, scheduler.token)).find(s => s.vaccine_id === vaccine.vaccine_id)
    await page.locator('.el-table__row').filter({ hasText: 'UI-' + tag }).getByRole('button', { name: '发布', exact: true }).click();const publishing = page.waitForResponse(r => r.url().endsWith(`/shifts/${shift.shift_id}/publish`) && r.request().method() === 'POST');await page.getByRole('button', { name: '确定', exact: true }).click();const published = await publishing;assert.equal(published.status(), 200, await published.text())
    const residentAccount = { username: 'ui_resident_' + tag, password: 'UI-' + crypto.randomUUID() + '!' }
    await page.goto(base + '/login');await page.getByRole('button', { name: '居民首次使用？注册账号', exact: true }).click()
    async function loginFill(label, value) { const input = page.locator('.login-panel .el-form-item').filter({ has: page.getByText(label, { exact: true }) }).locator('input').first();await input.fill(value);await input.press('Tab') }
    await loginFill('账号', residentAccount.username);await loginFill('密码', residentAccount.password);await loginFill('本人姓名', '虚构UI居民-' + tag);await loginFill('联系电话', '13800000000');await loginFill('出生日期', '2000-01-01');await page.locator('.login-panel .el-select').click();await page.getByRole('option', { name: '护照', exact: true }).click();await loginFill('证件号码', 'UI-PASSPORT-' + tag)
    await page.getByRole('button', { name: '注册居民账号', exact: true }).click();await page.getByRole('heading', { name: '欢迎登录', exact: true }).waitFor()
    const residentLogin = await login('RESIDENT', residentAccount);await enter(residentLogin, 'catalogue')
    assert.ok((await page.locator('.catalogue .el-card').filter({ hasText: 'UI-' + tag }).textContent()).includes('¥12.30'));await page.locator('.catalogue .el-card').filter({ hasText: 'UI-' + tag }).getByRole('button', { name: '本人预约', exact: true }).click();const booking = page.waitForResponse(r => r.url().endsWith('/api/appointments') && r.request().method() === 'POST');await page.getByRole('button', { name: '确定', exact: true }).click();const booked = await booking;assert.equal(booked.status(), 200, await booked.text());await page.waitForURL('**/console/appointments');await page.getByText('已预约', { exact: true }).first().waitFor()
    assert.equal(await page.getByRole('button', { name: /付款|预付/ }).count(), 0)
    const originalAppointment=(await api('GET','appointments',undefined,residentLogin.token)).find(a=>a.shift_id===shift.shift_id)
    assert.equal(Number(originalAppointment.service_price_snapshot),12.30);assert.ok(originalAppointment.settlement_reference.startsWith('SIM-'))
    await enter(scheduler,'shifts');await page.locator('.el-table__row').filter({hasText:'UI-'+tag}).getByRole('button',{name:'调整价格',exact:true}).click();await fill('每人服务价格（元）','45.60');await save()
    await enter(scheduler,'appointments');await page.locator('.el-table__row').filter({hasText:'UI-'+tag}).getByRole('button',{name:'结算单关联',exact:true}).click();await fill('模拟结算单编号（最多80位；留空解除关联）','SIM-UI-'+tag);await save()
    await enter(residentLogin,'appointments');await page.getByText('模拟结算单：SIM-UI-'+tag+'（不代表已付款）',{exact:true}).waitFor()
    const afterPriceChange=(await api('GET','appointments',undefined,residentLogin.token)).find(a=>a.appointment_id===originalAppointment.appointment_id)
    assert.equal(Number(afterPriceChange.service_price_snapshot),12.30);assert.equal(afterPriceChange.settlement_reference,'SIM-UI-'+tag);assert.equal(afterPriceChange.status,'BOOKED')
    const pricedShift=(await api('GET','shifts',undefined,residentLogin.token)).find(s=>s.shift_id===shift.shift_id);assert.equal(Number(pricedShift.service_price),45.60)
    await page.screenshot({path:path.join(root,'.screenshots/simple/fee-external-reference.png'),fullPage:true})
    await page.getByRole('button',{name:'取消预约',exact:true}).click();await page.locator('.el-message-box input').fill('虚构UI课表测试取消');await page.getByRole('button',{name:'确定',exact:true}).click();await page.getByText('居民取消',{exact:true}).first().waitFor()
    await enter(scheduler,'shifts');await page.locator('.el-table__row').filter({hasText:'UI-'+tag}).getByRole('button',{name:'机构取消',exact:true}).click();await page.locator('.el-message-box input').fill('虚构UI课表测试关班');const cancelled=page.waitForResponse(r=>r.url().endsWith(`/shifts/${shift.shift_id}/cancel`)&&r.request().method()==='POST');await page.getByRole('button',{name:'确定',exact:true}).click();assert.equal((await cancelled).status(),200)
    const row = (await api('GET', 'inventory-check', undefined, warehouse.token)).find(v => v.vaccine_id === vaccine.vaccine_id)
    assert.equal(row.physical_quantity,20);assert.equal(row.reserved_quantity,0);assert.equal(Number(row.physical_difference),0);assert.equal(Number(row.reserved_difference),0)
    assert.deepEqual(errors, []);assert.deepEqual(obsolete, [])
    await page.locator('.el-message-box').waitFor({ state: 'hidden' })
    fs.mkdirSync(path.join(root, '.screenshots/simple'), { recursive: true });await page.screenshot({ path: path.join(root, '.screenshots/simple/main-flow.png'), fullPage: true })
    console.log(JSON.stringify({ result: 'PASS', roleShortcuts: 5, internalNurseUI: true, batchReceiptUI: true, fixedTimetableShiftUI: true, recommendedCapacity: 8, residentRegisterBookingUI: true, priceSnapshotUI: true, priceAdjustmentUI: true, externalSettlementReferenceUI: true, noPaymentState: true, residentCancellationUI: true, institutionCancellationUI: true, physical: 20, reserved: 0, obsoleteRequests: 0, pageErrors: 0 }))
  } finally { await browser.close() }
})().catch(error => { console.error(error.stack);process.exitCode = 1 })
