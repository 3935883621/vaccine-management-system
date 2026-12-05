-- =============================================================================
-- 疫苗管理系统 演示数据脚本
-- 依赖：先执行 01_schema.sql 完成建表
-- 脚本幂等：可重复执行（先 TRUNCATE 清空再插入，重复执行不报错）
--
-- 演示账号密码统一为 123456（BCrypt 密文，$2a$ 前缀，与后端 BCryptPasswordEncoder 兼容）
-- 数据范围（依据构建流程第 1 步）：
--   1 个超级管理员、2 家生产商（含登录账号）、2 家机构及机构管理员、
--   每机构 2 名护士、4 种疫苗（覆盖 1/2/3 剂次，含多厂商共享疫苗）、
--   5 个生产批次、4 个班次、4 个测试居民用户
-- =============================================================================

SET NAMES utf8mb4;
SET FOREIGN_KEY_CHECKS = 0;

TRUNCATE TABLE appointment;
TRUNCATE TABLE vaccine_stock;
TRUNCATE TABLE supply;
TRUNCATE TABLE shift;
TRUNCATE TABLE batch;
TRUNCATE TABLE vaccine_manufacturer;
TRUNCATE TABLE nurse;
TRUNCATE TABLE institution_admin;
TRUNCATE TABLE institution;
TRUNCATE TABLE vaccine;
TRUNCATE TABLE manufacturer;
TRUNCATE TABLE `user`;
TRUNCATE TABLE super_admin;

SET FOREIGN_KEY_CHECKS = 1;

-- -----------------------------------------------------------------------------
-- 1. 超级管理员（1 个）
-- -----------------------------------------------------------------------------
INSERT INTO super_admin (username, password, real_name) VALUES
('superadmin', '$2a$10$P794GrCoyBB3j2vNbdjRv.lkyE4q1fG03CpMyKZdj1WOZmjAB5WPy', '系统管理员');

-- -----------------------------------------------------------------------------
-- 2. 生产商（2 家，含登录账号）
-- -----------------------------------------------------------------------------
INSERT INTO manufacturer (name, license_no, contact_phone, address, username, password) VALUES
('华夏生物制药有限公司', 'SC2020010001', '010-88886666', '北京市大兴区生物医药基地天富大街 9 号', 'huaxia',   '$2a$10$P794GrCoyBB3j2vNbdjRv.lkyE4q1fG03CpMyKZdj1WOZmjAB5WPy'),
('国康疫苗制品有限公司', 'SC2018010002', '021-66668888', '上海市浦东新区张江高科技园区祖冲之路 100 号', 'guokang', '$2a$10$P794GrCoyBB3j2vNbdjRv.lkyE4q1fG03CpMyKZdj1WOZmjAB5WPy');

-- -----------------------------------------------------------------------------
-- 3. 接种机构（2 家）
-- -----------------------------------------------------------------------------
INSERT INTO institution (name, address, contact_phone, region) VALUES
('市第一人民医院接种门诊', '北京市朝阳区建国路 100 号', '010-12345678', '朝阳区'),
('阳光社区卫生服务中心', '北京市海淀区学院路 20 号', '010-87654321', '海淀区');

-- -----------------------------------------------------------------------------
-- 4. 机构管理员（每机构 1 个）
-- -----------------------------------------------------------------------------
INSERT INTO institution_admin (username, password, real_name, institution_id, phone) VALUES
('inst_admin1', '$2a$10$P794GrCoyBB3j2vNbdjRv.lkyE4q1fG03CpMyKZdj1WOZmjAB5WPy', '陈晨', 1, '13800000001'),
('inst_admin2', '$2a$10$P794GrCoyBB3j2vNbdjRv.lkyE4q1fG03CpMyKZdj1WOZmjAB5WPy', '刘梅', 2, '13800000002');

-- -----------------------------------------------------------------------------
-- 5. 护士（每机构 2 名）
-- -----------------------------------------------------------------------------
INSERT INTO nurse (name, employee_no, title, institution_id, phone) VALUES
('张丽', 'N1001', '主管护师', 1, '13900000001'),
('李华', 'N1002', '护师',     1, '13900000002'),
('王芳', 'N2001', '主管护师', 2, '13900000003'),
('赵敏', 'N2002', '护士',     2, '13900000004');

-- -----------------------------------------------------------------------------
-- 6. 疫苗（4 种，覆盖 1 剂 / 2 剂 / 3 剂多剂次场景）
-- -----------------------------------------------------------------------------
INSERT INTO vaccine (name, type, disease, doses_required, storage_temp_min, storage_temp_max, description) VALUES
('新型冠状病毒疫苗（Vero 细胞）', '灭活',     '新型冠状病毒感染', 2, 2.0, 8.0, '需接种 2 剂，两剂间隔 21 天以上'),
('四价流感病毒裂解疫苗',         '灭活',     '流行性感冒',       1, 2.0, 8.0, '每年流行季前接种 1 剂'),
('重组乙型肝炎疫苗',             '重组蛋白', '乙型病毒性肝炎',   3, 2.0, 8.0, '按 0、1、6 月免疫程序接种 3 剂'),
('九价人乳头瘤病毒疫苗',         '重组蛋白', 'HPV 相关疾病',     3, 2.0, 8.0, '按 0、2、6 月免疫程序接种 3 剂');

-- -----------------------------------------------------------------------------
-- 7. 疫苗-生产商关联（多厂商共享：新冠疫苗由华夏生物 + 国康制药共同生产，2 条记录）
-- -----------------------------------------------------------------------------
INSERT INTO vaccine_manufacturer (vaccine_id, manufacturer_id) VALUES
(1, 1),  -- 新冠疫苗 -> 华夏生物
(1, 2),  -- 新冠疫苗 -> 国康制药（多厂商共享疫苗）
(2, 1),  -- 流感疫苗 -> 华夏生物
(3, 2),  -- 乙肝疫苗 -> 国康制药
(4, 2);  -- HPV 疫苗  -> 国康制药

-- -----------------------------------------------------------------------------
-- 8. 生产批次（5 个；(vaccine_id, manufacturer_id) 组合必须存在于 vaccine_manufacturer）
-- -----------------------------------------------------------------------------
INSERT INTO batch (manufacturer_id, vaccine_id, batch_no, production_date, expiry_date, production_quantity) VALUES
(1, 1, 'HX-XG20261001', '2026-10-01', '2027-09-30', 5000),   -- 华夏生物-新冠疫苗
(2, 1, 'GK-XG20261101', '2026-11-01', '2027-10-31', 8000),   -- 国康制药-新冠疫苗
(1, 2, 'HX-LG20260901', '2026-09-01', '2027-08-31', 10000),  -- 华夏生物-流感疫苗
(2, 3, 'GK-YG20260801', '2026-08-01', '2027-07-31', 6000),   -- 国康制药-乙肝疫苗
(2, 4, 'GK-HPV20260701', '2026-07-01', '2027-06-30', 3000);  -- 国康制药-HPV 疫苗

-- -----------------------------------------------------------------------------
-- 9. 班次（每机构 2 个，institution_id 与护士所属机构一致）
-- -----------------------------------------------------------------------------
INSERT INTO shift (nurse_id, institution_id, shift_date, start_time, end_time, max_appointments, current_count, status) VALUES
(1, 1, DATE_ADD(CURDATE(), INTERVAL 2 DAY), '08:00:00', '12:00:00', 20, 0, 1),  -- 机构1-张丽-上午班
(2, 1, DATE_ADD(CURDATE(), INTERVAL 2 DAY), '14:00:00', '18:00:00', 15, 0, 1),  -- 机构1-李华-下午班
(3, 2, DATE_ADD(CURDATE(), INTERVAL 4 DAY), '08:00:00', '12:00:00', 10, 0, 1),  -- 机构2-王芳-上午班
(4, 2, DATE_ADD(CURDATE(), INTERVAL 4 DAY), '14:00:00', '18:00:00', 10, 0, 1);  -- 机构2-赵敏-下午班

-- -----------------------------------------------------------------------------
-- 10. 测试居民用户（4 个）
-- -----------------------------------------------------------------------------
INSERT INTO `user` (username, password, real_name, id_card, phone, gender, birth_date) VALUES
('zhangsan', '$2a$10$P794GrCoyBB3j2vNbdjRv.lkyE4q1fG03CpMyKZdj1WOZmjAB5WPy', '张三', '110101199001011234', '13700000001', 1, '1990-01-01'),
('lisi',     '$2a$10$P794GrCoyBB3j2vNbdjRv.lkyE4q1fG03CpMyKZdj1WOZmjAB5WPy', '李四', '110101199203031123', '13700000002', 2, '1992-03-03'),
('wangwu',   '$2a$10$P794GrCoyBB3j2vNbdjRv.lkyE4q1fG03CpMyKZdj1WOZmjAB5WPy', '王五', '110101198806061234', '13700000003', 1, '1988-06-06'),
('zhaoliu',  '$2a$10$P794GrCoyBB3j2vNbdjRv.lkyE4q1fG03CpMyKZdj1WOZmjAB5WPy', '赵六', '110101199510101111', '13700000004', 2, '1995-10-10');
