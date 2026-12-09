-- 每项应返回 0；仅核对 SHOW-/show_ 命名空间的展示数据。
SET NAMES utf8mb4;
SELECT 'stock_locked_count', COUNT(*) FROM vaccine_stock s WHERE s.batch_no LIKE 'SHOW-%'
  AND s.locked_quantity <> (SELECT COUNT(*) FROM appointment a WHERE a.stock_id=s.stock_id AND a.status=1)
UNION ALL
SELECT 'shift_pending_count', COUNT(*) FROM shift s JOIN nurse n ON n.nurse_id=s.nurse_id
  WHERE n.employee_no LIKE 'SHOW-N%' AND (s.current_count > s.max_appointments OR s.current_count <>
    (SELECT COUNT(*) FROM appointment a WHERE a.shift_id=s.shift_id AND a.status=1))
UNION ALL
SELECT 'appointment_links', COUNT(*) FROM appointment a JOIN `user` u ON u.user_id=a.user_id
  JOIN shift s ON s.shift_id=a.shift_id JOIN vaccine_stock st ON st.stock_id=a.stock_id
  WHERE u.username REGEXP '^show_user[0-9]+$' AND
    (a.institution_id<>s.institution_id OR a.institution_id<>st.institution_id
    OR a.vaccine_id<>st.vaccine_id OR a.appointment_date<>s.shift_date)
UNION ALL
SELECT 'pending_time_and_expiry', COUNT(*) FROM appointment a JOIN `user` u ON u.user_id=a.user_id
  JOIN shift s ON s.shift_id=a.shift_id JOIN vaccine_stock st ON st.stock_id=a.stock_id
  WHERE u.username REGEXP '^show_user[0-9]+$' AND a.status=1 AND
    (s.status<>1 OR st.status NOT IN (1,2) OR st.expiry_date<GREATEST(CURDATE(),s.shift_date)
      OR TIMESTAMP(s.shift_date,s.end_time)<=NOW())
UNION ALL
SELECT 'dose_sequence', COUNT(*) FROM appointment a JOIN `user` u ON u.user_id=a.user_id
  JOIN vaccine v ON v.vaccine_id=a.vaccine_id WHERE u.username REGEXP '^show_user[0-9]+$'
  AND a.status IN (1,2) AND (a.dose_number>v.doses_required OR (a.dose_number>1 AND NOT EXISTS
    (SELECT 1 FROM appointment p WHERE p.user_id=a.user_id AND p.vaccine_id=a.vaccine_id
      AND p.status=2 AND p.dose_number=a.dose_number-1)))
UNION ALL
SELECT 'duplicate_pending_vaccine', COUNT(*) FROM (
  SELECT a.user_id,a.vaccine_id FROM appointment a JOIN `user` u ON u.user_id=a.user_id
  WHERE u.username REGEXP '^show_user[0-9]+$' AND a.status=1 GROUP BY a.user_id,a.vaccine_id HAVING COUNT(*)>1
) duplicates
UNION ALL
SELECT 'overlapping_pending', COUNT(*) FROM appointment a JOIN appointment b ON a.user_id=b.user_id
  AND a.appointment_id<b.appointment_id JOIN `user` u ON u.user_id=a.user_id
  JOIN shift s ON s.shift_id=a.shift_id JOIN shift t ON t.shift_id=b.shift_id
  WHERE u.username REGEXP '^show_user[0-9]+$' AND a.status=1 AND b.status=1
    AND s.shift_date=t.shift_date AND s.start_time<t.end_time AND t.start_time<s.end_time
UNION ALL
SELECT 'supply_receipt_conservation', COUNT(*) FROM supply su JOIN batch b ON b.batch_id=su.batch_id
  WHERE b.batch_no LIKE 'SHOW-%' AND (su.received_quantity>su.quantity
    OR (NOT EXISTS (SELECT 1 FROM vaccine_stock st WHERE st.supply_id=su.supply_id AND st.status=4)
    AND su.received_quantity<>(
      COALESCE((SELECT SUM(st.quantity+st.locked_quantity) FROM vaccine_stock st WHERE st.supply_id=su.supply_id),0)
      + (SELECT COUNT(*) FROM appointment a JOIN vaccine_stock st ON st.stock_id=a.stock_id
         WHERE st.supply_id=su.supply_id AND a.status=2))))
UNION ALL
SELECT 'batch_supply_limit', COUNT(*) FROM batch b WHERE b.batch_no LIKE 'SHOW-%'
  AND b.production_quantity<(SELECT SUM(s.quantity) FROM supply s WHERE s.batch_id=b.batch_id)
UNION ALL
SELECT 'destroyed_stock', COUNT(*) FROM vaccine_stock s WHERE s.batch_no LIKE 'SHOW-%'
  AND s.status=4 AND (s.quantity<>0 OR s.locked_quantity<>0 OR s.expiry_date>=CURDATE())
UNION ALL
SELECT 'completion_and_cancel_details', COUNT(*) FROM appointment a JOIN `user` u ON u.user_id=a.user_id
  JOIN shift s ON s.shift_id=a.shift_id WHERE u.username REGEXP '^show_user[0-9]+$' AND
    ((a.status=2 AND (a.vaccination_time IS NULL OR a.vaccination_time<TIMESTAMP(s.shift_date,s.start_time)
      OR a.vaccination_time>=TIMESTAMP(s.shift_date,s.end_time)))
     OR (a.status=3 AND COALESCE(a.cancel_reason,'')=''));
