// 生成追加式展示数据；node sql/generate_showcase.cjs。日期由导入时的 MySQL CURDATE() 计算。
const fs = require('node:fs')
const path = require('node:path')
const assert = require('node:assert/strict')
const hash = '$2a$10$P794GrCoyBB3j2vNbdjRv.lkyE4q1fG03CpMyKZdj1WOZmjAB5WPy'
const quote = value => `'${String(value).replaceAll("'", "''")}'`
const pad = (value, length = 2) => String(value).padStart(length, '0')
const day = offset => `DATE_ADD(CURDATE(), INTERVAL ${offset} DAY)`
const statements = []
const emit = sql => statements.push(`  ${sql};`)
const insert = (table, columns, values, variable) => {
  emit(`INSERT INTO ${table} (${columns}) VALUES (${values.join(',')})`)
  if (variable) emit(`SET ${variable} = LAST_INSERT_ID()`)
}
const institutions = ['朝阳惠民接种门诊', '海淀学院路社区卫生中心', '西城康宁预防保健中心', '东城春晖接种门诊', '丰台和悦社区卫生中心', '通州运河预防接种中心']
const regions = ['朝阳区', '海淀区', '西城区', '东城区', '丰台区', '通州区']
const factories = ['华宁生物制品', '康源疫苗科技', '瑞安生物制药', '明德生物技术']
const vaccines = [
  ['新冠病毒重组蛋白疫苗', '重组蛋白', '新型冠状病毒感染', 2],
  ['四价流感病毒裂解疫苗', '灭活', '流行性感冒', 1],
  ['重组乙型肝炎疫苗', '重组蛋白', '乙型病毒性肝炎', 3],
  ['九价人乳头瘤病毒疫苗', '重组蛋白', 'HPV 相关疾病', 3],
  ['水痘减毒活疫苗', '减毒', '水痘', 2],
  ['甲型肝炎灭活疫苗', '灭活', '甲型病毒性肝炎', 2],
  ['人用狂犬病疫苗', '灭活', '狂犬病', 5],
  ['吸附无细胞百白破联合疫苗', '灭活', '百日咳、白喉、破伤风', 4],
  ['重组带状疱疹疫苗', '重组蛋白', '带状疱疹', 2],
  ['23价肺炎球菌多糖疫苗', '多糖', '肺炎球菌感染', 1],
]
const days = [-28, -7, -3, 0, 2, 3, 4, 7, 14, 21]
const shiftKey = (clinic, offset, nurse) => `${clinic}_${offset < 0 ? 'm' + -offset : offset}_${nurse}`
const shifts = new Map()
const stocks = new Map()
const appointments = []
const stockKey = (clinic, vaccine, batch, part = 1) => `${clinic}_${vaccine}_${batch}_${part}`

for (let clinic = 1; clinic <= 6; clinic++) {
  for (const offset of days) for (let nurse = 1; nurse <= 3; nurse++) {
    const key = shiftKey(clinic, offset, nurse)
    shifts.set(key, {
      key, clinic, offset, nurse, count: 0,
      start: offset === 0 && nurse === 3 ? '00:00:00' : ['08:00:00', '13:00:00', '09:00:00'][nurse - 1],
      end: offset === 0 && nurse === 3 ? '23:59:59' : ['12:00:00', '17:00:00', '16:00:00'][nurse - 1],
      capacity: clinic === 1 && offset === 2 && nurse === 1 ? 2 : 30,
      status: offset === 2 && nurse === 2 ? 3 : 1,
    })
  }
  for (let vaccine = 1; vaccine <= 10; vaccine++) for (let batch = 1; batch <= 4; batch++) {
    const received = batch === 1 ? (vaccine === 10 ? 4 : 120)
      : batch === 2 ? (vaccine === 10 ? 3 : 60)
      : batch === 3 ? 18 : (vaccine % 2 === 1 || vaccine === 10 ? 8 : 5)
    const destroyed = batch === 4 && (vaccine % 2 === 1 || vaccine === 10)
    if (clinic === 6 && batch === 4 && !destroyed) continue // 保留四条完全待入库供货。
    const parts = batch === 2 ? [Math.floor(received / 2), Math.ceil(received / 2)] : [received]
    for (let part = 1; part <= parts.length; part++) {
      const key = stockKey(clinic, vaccine, batch, part)
      stocks.set(key, { key, clinic, vaccine, batch, part,
        quantity: destroyed ? 0 : parts[part - 1], locked: 0, completed: 0,
        status: destroyed ? 4 : batch === 2 ? 2 : batch === 3 ? 3 : 1,
      })
    }
  }
}

function book(user, vaccine, offset, nurse, status, dose = 1, reason, batch = 2, forcedClinic) {
  const clinic = forcedClinic || (user - 1) % 6 + 1
  const shift = shifts.get(shiftKey(clinic, offset, nurse))
  const stock = stocks.get(stockKey(clinic, vaccine, batch))
  assert(shift && stock)
  if (status === 1) { shift.count++; stock.quantity--; stock.locked++ }
  if (status === 2) { stock.quantity--; stock.completed++ }
  appointments.push({ user, vaccine, shift, stock, status, dose, reason })
}
for (let user = 1; user <= 60; user++) {
  book(user, 1, -28, 1, 2)
  book(user, 1, 3, 1, 1, 2)
}
for (let user = 61; user <= 120; user++) book(user, 2, -7, 2, 2)
for (let user = 121; user <= 140; user++) book(user, 3, 0, 3, 1)
for (let user = 141; user <= 160; user++) book(user, 3, 4, 2, 1)
for (let user = 1; user <= 30; user++) book(user, 4, 7, 2, 3, 1, '用户取消')
for (let user = 31; user <= 36; user++) book(user, 5, -3, 1, 3, 1, '疫苗批次过期', 3)
for (let user = 37; user <= 42; user++) book(user, 6, 2, 2, 3, 1, '班次停诊')
for (let user = 161; user <= 162; user++) book(user, 7, 2, 1, 1, 1, undefined, 2, 1)
for (const stock of stocks.values()) assert(stock.quantity >= 0)
for (const shift of shifts.values()) assert(shift.count <= shift.capacity)
assert.equal(appointments.length, 264)

// 以下均追加新行，运行中的原有业务不会被覆盖、删除或重新计算。
for (let factory = 1; factory <= 4; factory++) {
  insert('manufacturer', 'name,license_no,contact_phone,address,username,password', [
    quote(`【演示】${factories[factory - 1]}有限公司`), quote(`SHOW-LICENSE-${pad(factory)}`),
    quote(`010-5550${pad(factory, 4)}`), quote(`北京市演示生物产业园 ${factory} 号（虚构资料）`),
    quote(`show_factory${pad(factory)}`), quote(hash),
  ], `@show_factory_${factory}`)
}
for (let clinic = 1; clinic <= 6; clinic++) {
  insert('institution', 'name,address,contact_phone,region', [quote(`【演示】${institutions[clinic - 1]}`),
    quote(`北京市${regions[clinic - 1]}演示路 ${clinic * 10} 号（虚构地址）`), quote(`010-5560${pad(clinic, 4)}`), quote(regions[clinic - 1])], `@show_inst_${clinic}`)
  insert('institution_admin', 'username,password,real_name,institution_id,phone', [
    quote(`show_admin${pad(clinic)}`), quote(hash), quote(`演示机构管理员${pad(clinic)}`), `@show_inst_${clinic}`, quote(`010-5561${pad(clinic, 4)}`),
  ])
  for (let nurse = 1; nurse <= 3; nurse++) insert('nurse', 'name,employee_no,title,institution_id,phone', [
    quote(`演示护士${pad(clinic)}-${nurse}`), quote(`SHOW-N${pad(clinic)}${nurse}`), quote(['主管护师', '护师', '护士'][nurse - 1]),
    `@show_inst_${clinic}`, quote(`010-557${clinic}${pad(nurse, 4)}`),
  ], `@show_nurse_${clinic}_${nurse}`)
}
for (let user = 1; user <= 180; user++) insert('`user`', 'username,password,real_name,id_card,phone,gender,birth_date', [
  quote(`show_user${pad(user, 3)}`), quote(hash), quote(`演示居民${pad(user, 3)}`),
  quote(`99000019900101${pad(user, 4)}`), quote(`000${pad(user, 8)}`), user % 2 + 1,
  quote(`${1960 + user % 45}-${pad(user % 12 + 1)}-${pad(user % 28 + 1)}`),
], `@show_user_${user}`)
for (let vaccine = 1; vaccine <= 10; vaccine++) {
  const [name, type, disease, doses] = vaccines[vaccine - 1]
  insert('vaccine', 'name,type,disease,doses_required,storage_temp_min,storage_temp_max,description', [
    quote(`【演示】${name}`), quote(type), quote(disease), doses, 2, 8,
    quote('虚构产品，仅供系统展示；剂次字段用于演示业务校验，不作为实际接种建议。'),
  ], `@show_vaccine_${vaccine}`)
  for (const factory of new Set([(vaccine - 1) % 4 + 1, vaccine % 4 + 1])) {
    insert('vaccine_manufacturer', 'vaccine_id,manufacturer_id', [`@show_vaccine_${vaccine}`, `@show_factory_${factory}`])
  }
  for (let batch = 1; batch <= 4; batch++) {
    const factory = batch % 2 === 1 ? (vaccine - 1) % 4 + 1 : vaccine % 4 + 1
    const destroyedBatch = batch === 4 && (vaccine % 2 === 1 || vaccine === 10)
    const expiry = destroyedBatch ? -10 : [180, 14, -2, 120][batch - 1]
    insert('batch', 'manufacturer_id,vaccine_id,batch_no,production_date,expiry_date,production_quantity', [
      `@show_factory_${factory}`, `@show_vaccine_${vaccine}`, quote(`SHOW-V${pad(vaccine)}-B${batch}`), day(-90), day(expiry), 2400,
    ], `@show_batch_${vaccine}_${batch}`)
    for (let clinic = 1; clinic <= 6; clinic++) {
      const expectedReceived = batch === 1 ? (vaccine === 10 ? 4 : 120)
        : batch === 2 ? (vaccine === 10 ? 3 : 60)
        : batch === 3 ? 18 : (vaccine % 2 === 1 || vaccine === 10 ? 8 : 5)
      const received = clinic === 6 && batch === 4 && !destroyedBatch ? 0 : expectedReceived
      const quantity = batch === 2 ? 100 : batch === 4 && received < 8 ? 50 : expectedReceived
      insert('supply', 'batch_id,institution_id,quantity,received_quantity,supply_date,status', [
        `@show_batch_${vaccine}_${batch}`, `@show_inst_${clinic}`, quantity, received, day(-45), received === quantity ? 2 : 1,
      ], `@show_supply_${clinic}_${vaccine}_${batch}`)
      for (const part of [1, 2]) {
        const stock = stocks.get(stockKey(clinic, vaccine, batch, part))
        if (!stock) continue
        insert('vaccine_stock', 'institution_id,supply_id,batch_id,vaccine_id,manufacturer_id,batch_no,quantity,locked_quantity,production_date,expiry_date,status', [
          `@show_inst_${clinic}`, `@show_supply_${clinic}_${vaccine}_${batch}`, `@show_batch_${vaccine}_${batch}`,
          `@show_vaccine_${vaccine}`, `@show_factory_${factory}`, quote(`SHOW-V${pad(vaccine)}-B${batch}`),
          stock.quantity, stock.locked, day(-90), day(expiry), stock.status,
        ], `@show_stock_${stock.key}`)
      }
    }
  }
}
for (const shift of shifts.values()) insert('shift', 'nurse_id,institution_id,shift_date,start_time,end_time,max_appointments,current_count,status', [
  `@show_nurse_${shift.clinic}_${shift.nurse}`, `@show_inst_${shift.clinic}`, day(shift.offset),
  quote(shift.start), quote(shift.end), shift.capacity, shift.count, shift.status,
], `@show_shift_${shift.key}`)
for (const appt of appointments) insert('appointment', 'user_id,vaccine_id,institution_id,shift_id,stock_id,appointment_date,dose_number,vaccination_time,cancel_reason,status', [
  `@show_user_${appt.user}`, `@show_vaccine_${appt.vaccine}`, `@show_inst_${appt.shift.clinic}`,
  `@show_shift_${appt.shift.key}`, `@show_stock_${appt.stock.key}`, day(appt.shift.offset), appt.dose,
  appt.status === 2 ? `TIMESTAMP(${day(appt.shift.offset)}, ${quote(appt.shift.start)}) + INTERVAL 30 MINUTE` : 'NULL',
  appt.reason ? quote(appt.reason) : 'NULL', appt.status,
])
insert('super_admin', 'username,password,real_name', [quote('show_super'), quote(hash), quote('功能展示管理员')])
const sql = `-- 自动生成：node sql/generate_showcase.cjs
-- 追加 6 机构、4 厂商、10 疫苗、18 护士、180 居民、40 批次、240 供货、${stocks.size} 库存、${shifts.size} 班次、264 预约。
-- 所有账号密码为 123456。虚构数据仅用于展示；不清表、不覆盖旧数据。
-- 同一库重复执行会跳过整组数据；不会重置已操作的数据或自动刷新日期。
SET NAMES utf8mb4;
DELIMITER $$
DROP PROCEDURE IF EXISTS seed_showcase_v1$$
CREATE PROCEDURE seed_showcase_v1()
seed: BEGIN
  DECLARE lock_acquired INT DEFAULT 0;
  DECLARE EXIT HANDLER FOR SQLEXCEPTION
  BEGIN
    ROLLBACK;
    DO RELEASE_LOCK(CONCAT('showcase:', LEFT(SHA2(DATABASE(),256),40)));
    RESIGNAL;
  END;
  SELECT GET_LOCK(CONCAT('showcase:', LEFT(SHA2(DATABASE(),256),40)), 10) INTO lock_acquired;
  IF lock_acquired <> 1 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Showcase seed is busy'; END IF;
  START TRANSACTION;
  IF EXISTS (SELECT 1 FROM super_admin WHERE username='show_super') THEN
    COMMIT;
    DO RELEASE_LOCK(CONCAT('showcase:', LEFT(SHA2(DATABASE(),256),40)));
    SELECT 'Showcase data already exists; no rows changed' AS result;
    LEAVE seed;
  END IF;
${statements.join('\n')}
  IF EXISTS (SELECT 1 FROM vaccine_stock s WHERE s.batch_no LIKE 'SHOW-%'
    AND s.locked_quantity <> (SELECT COUNT(*) FROM appointment a WHERE a.stock_id=s.stock_id AND a.status=1)) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Showcase stock count mismatch';
  END IF;
  IF EXISTS (SELECT 1 FROM shift s JOIN nurse n ON n.nurse_id=s.nurse_id WHERE n.employee_no LIKE 'SHOW-N%'
    AND (s.current_count > s.max_appointments OR s.current_count <>
      (SELECT COUNT(*) FROM appointment a WHERE a.shift_id=s.shift_id AND a.status=1))) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Showcase shift count mismatch';
  END IF;
  COMMIT;
  DO RELEASE_LOCK(CONCAT('showcase:', LEFT(SHA2(DATABASE(),256),40)));
  SELECT 'Showcase data added successfully' AS result;
END$$
CALL seed_showcase_v1()$$
DROP PROCEDURE seed_showcase_v1$$
DELIMITER ;
`
fs.writeFileSync(path.join(__dirname, '04_showcase_data.sql'), sql, 'utf8')
console.log(JSON.stringify({ institutions: 6, manufacturers: 4, vaccines: 10, residents: 180, nurses: 18,
  batches: 40, supplies: 240, stocks: stocks.size, shifts: shifts.size,
  appointments: appointments.length, pending: appointments.filter(a => a.status === 1).length,
  completed: appointments.filter(a => a.status === 2).length, cancelled: appointments.filter(a => a.status === 3).length }))
