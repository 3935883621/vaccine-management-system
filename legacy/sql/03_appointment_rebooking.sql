-- 已有数据库增量升级；保留全部预约及取消原因。新建数据库已在 01_schema.sql 包含此约束。
-- 取消记录不参与唯一性校验，待接种/已完成仍禁止重复预约同一班次。
DELIMITER $$
DROP PROCEDURE IF EXISTS migrate_appointment_rebooking$$
CREATE PROCEDURE migrate_appointment_rebooking()
BEGIN
  IF NOT EXISTS (SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'appointment' AND column_name = 'active_shift_id') THEN
    ALTER TABLE appointment
      ADD COLUMN active_shift_id BIGINT UNSIGNED GENERATED ALWAYS AS
        (CASE WHEN status IN (1, 2) THEN shift_id ELSE NULL END) STORED,
      ADD UNIQUE KEY uk_appointment_user_active_shift (user_id, active_shift_id);
  END IF;
  IF EXISTS (SELECT 1 FROM information_schema.statistics
    WHERE table_schema = DATABASE() AND table_name = 'appointment' AND index_name = 'uk_appointment_user_shift') THEN
    ALTER TABLE appointment DROP INDEX uk_appointment_user_shift;
  END IF;
END$$
DELIMITER ;
CALL migrate_appointment_rebooking();
DROP PROCEDURE migrate_appointment_rebooking;
