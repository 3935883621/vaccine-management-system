-- Single institution, 13 business tables including independent vaccination rooms.
CREATE TABLE IF NOT EXISTS user_account (
 user_id BIGINT PRIMARY KEY AUTO_INCREMENT, username VARCHAR(50) NOT NULL UNIQUE,
 password_hash VARCHAR(100) NOT NULL, display_name VARCHAR(80) NOT NULL,
 role VARCHAR(20) NOT NULL, enabled TINYINT NOT NULL DEFAULT 1, token_version BIGINT NOT NULL DEFAULT 0,
 super_admin_slot TINYINT GENERATED ALWAYS AS (CASE WHEN role='SUPER_ADMIN' THEN 1 ELSE NULL END) STORED,
 UNIQUE KEY uk_single_super_admin(super_admin_slot),
 created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS resident (
 resident_id BIGINT PRIMARY KEY AUTO_INCREMENT, user_id BIGINT NOT NULL UNIQUE,
 name VARCHAR(80) NOT NULL, birth_date DATE NOT NULL, phone VARCHAR(30) NOT NULL,
 document_type VARCHAR(20) NOT NULL, document_cipher TEXT NOT NULL,
 identity_digest VARCHAR(64) NOT NULL UNIQUE,
 FOREIGN KEY(user_id) REFERENCES user_account(user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS staff (
 staff_id BIGINT PRIMARY KEY AUTO_INCREMENT, name VARCHAR(80) NOT NULL,
 qualification_ref VARCHAR(500) NOT NULL, training_ref VARCHAR(500) NOT NULL, enabled TINYINT NOT NULL DEFAULT 1,
 user_id BIGINT UNIQUE, phone VARCHAR(30),
 FOREIGN KEY(user_id) REFERENCES user_account(user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS vaccine (
 vaccine_id BIGINT PRIMARY KEY AUTO_INCREMENT, name VARCHAR(100) NOT NULL,
 specification VARCHAR(100) NOT NULL, enabled TINYINT NOT NULL DEFAULT 1
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS vaccine_batch (
 batch_id BIGINT PRIMARY KEY AUTO_INCREMENT, vaccine_id BIGINT NOT NULL,
 manufacturer VARCHAR(100) NOT NULL, license_holder VARCHAR(100) NOT NULL,
 batch_no VARCHAR(80) NOT NULL, expiry_date DATE NOT NULL, service_category VARCHAR(20) NOT NULL,
 physical_quantity INT NOT NULL DEFAULT 0, reserved_quantity INT NOT NULL DEFAULT 0, version BIGINT NOT NULL DEFAULT 0,
 vaccine_fee DECIMAL(14,2), service_fee DECIMAL(14,2), price_basis VARCHAR(500), price_region VARCHAR(100),
 price_valid_from DATE, price_valid_to DATE, price_verified_by BIGINT,
 UNIQUE KEY uk_batch(vaccine_id,manufacturer,batch_no,service_category),
 FOREIGN KEY(vaccine_id) REFERENCES vaccine(vaccine_id), FOREIGN KEY(price_verified_by) REFERENCES user_account(user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS stock_receipt (
 receipt_id BIGINT PRIMARY KEY AUTO_INCREMENT, batch_id BIGINT NOT NULL, voucher_line VARCHAR(120) NOT NULL UNIQUE,
 mode VARCHAR(20) NOT NULL, quantity INT NOT NULL, packaging VARCHAR(500) NOT NULL,
 unit_price DECIMAL(14,4) NOT NULL, vaccine_amount DECIMAL(14,2) NOT NULL,
 other_amount DECIMAL(14,2) NOT NULL, other_basis VARCHAR(500), payable DECIMAL(14,2) NOT NULL,
 source_cdc VARCHAR(150) NOT NULL, distributor VARCHAR(150) NOT NULL,
 acceptance_ref VARCHAR(500) NOT NULL, temperature_ref VARCHAR(500) NOT NULL,
 settlement_ref VARCHAR(200) NOT NULL, received_at DATETIME NOT NULL, actor_id BIGINT NOT NULL,
 created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
 FOREIGN KEY(batch_id) REFERENCES vaccine_batch(batch_id), FOREIGN KEY(actor_id) REFERENCES user_account(user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS vaccination_room (
 room_id BIGINT PRIMARY KEY AUTO_INCREMENT, code VARCHAR(40) NOT NULL UNIQUE,
 name VARCHAR(80) NOT NULL, location VARCHAR(200) NOT NULL, max_shift_capacity INT,
 enabled TINYINT NOT NULL DEFAULT 1, remark VARCHAR(500),
 created_by BIGINT NOT NULL, updated_by BIGINT NOT NULL,
 created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
 FOREIGN KEY(created_by) REFERENCES user_account(user_id), FOREIGN KEY(updated_by) REFERENCES user_account(user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS shift (
 shift_id BIGINT PRIMARY KEY AUTO_INCREMENT, staff_id BIGINT NOT NULL, batch_id BIGINT NOT NULL,
 starts_at DATETIME NOT NULL, ends_at DATETIME NOT NULL, capacity INT NOT NULL,
 room_id BIGINT NOT NULL, room_code_snapshot VARCHAR(40), room_name_snapshot VARCHAR(80),
 room_location_snapshot VARCHAR(200), room_capacity_snapshot INT,
 status VARCHAR(20) NOT NULL DEFAULT 'DRAFT', service_category VARCHAR(20),
 vaccine_fee DECIMAL(14,2), service_fee DECIMAL(14,2), price_basis VARCHAR(500), price_region VARCHAR(100),
 price_valid_from DATE, price_valid_to DATE, cancel_reason VARCHAR(500),
 created_by BIGINT NOT NULL, closed_by BIGINT, closed_at DATETIME, version BIGINT NOT NULL DEFAULT 0,
 created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
 FOREIGN KEY(staff_id) REFERENCES staff(staff_id), FOREIGN KEY(batch_id) REFERENCES vaccine_batch(batch_id),
 FOREIGN KEY(room_id) REFERENCES vaccination_room(room_id),
 FOREIGN KEY(created_by) REFERENCES user_account(user_id), FOREIGN KEY(closed_by) REFERENCES user_account(user_id),
 KEY idx_shift_time(status,starts_at,ends_at),
 KEY idx_shift_room(room_id,status,starts_at,ends_at), KEY idx_shift_staff(staff_id,status,starts_at,ends_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS appointment (
 appointment_id BIGINT PRIMARY KEY AUTO_INCREMENT, appointment_no VARCHAR(50) NOT NULL UNIQUE,
 resident_id BIGINT NOT NULL, shift_id BIGINT NOT NULL, status VARCHAR(30) NOT NULL DEFAULT 'BOOKED',
 request_key VARCHAR(80) NOT NULL UNIQUE, cancel_reason VARCHAR(500), result_at DATETIME,
 payment_deadline DATETIME, termination_source VARCHAR(30),
 precheck_result VARCHAR(20), precheck_at DATETIME, professional_id BIGINT,
 consent_ref VARCHAR(500), precheck_ref VARCHAR(500), operator_id BIGINT,
 created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
 FOREIGN KEY(resident_id) REFERENCES resident(resident_id), FOREIGN KEY(shift_id) REFERENCES shift(shift_id),
 FOREIGN KEY(professional_id) REFERENCES staff(staff_id), FOREIGN KEY(operator_id) REFERENCES user_account(user_id),
 KEY idx_appointment_resident(resident_id,status), KEY idx_appointment_shift(shift_id,status), KEY idx_appointment_expiry(status,payment_deadline)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS charge_order (
 charge_id BIGINT PRIMARY KEY AUTO_INCREMENT, appointment_id BIGINT NOT NULL UNIQUE,
 charge_no VARCHAR(50) NOT NULL UNIQUE, service_category VARCHAR(20) NOT NULL,
 vaccine_fee DECIMAL(14,2) NOT NULL, service_fee DECIMAL(14,2) NOT NULL,
 receivable DECIMAL(14,2) NOT NULL, price_basis VARCHAR(500) NOT NULL, status VARCHAR(20) NOT NULL,
 refund_reason VARCHAR(500), created_by BIGINT NOT NULL, updated_by BIGINT, updated_source VARCHAR(30) NOT NULL DEFAULT 'USER',
 payment_policy VARCHAR(40) NOT NULL DEFAULT 'LEGACY_ONSITE', prepayment_amount DECIMAL(14,2) NOT NULL DEFAULT 0,
 policy_snapshot VARCHAR(500), retained_amount DECIMAL(14,2) NOT NULL DEFAULT 0, retained_reason VARCHAR(30),
 settled_at DATETIME, final_receivable DECIMAL(14,2),
 created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP, updated_at DATETIME NOT NULL,
 FOREIGN KEY(appointment_id) REFERENCES appointment(appointment_id),
 FOREIGN KEY(created_by) REFERENCES user_account(user_id), FOREIGN KEY(updated_by) REFERENCES user_account(user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS vaccination_record (
 record_id BIGINT PRIMARY KEY AUTO_INCREMENT, appointment_id BIGINT NOT NULL UNIQUE,
 staff_id BIGINT NOT NULL, batch_id BIGINT NOT NULL, charge_id BIGINT NOT NULL UNIQUE,
 actual_time DATETIME NOT NULL, doses INT NOT NULL DEFAULT 1, trace_code VARCHAR(200) NOT NULL,
 vaccination_site VARCHAR(100), administration_route VARCHAR(100), dose_description VARCHAR(100), vaccination_notes VARCHAR(500),
 observation_start DATETIME, observation_end DATETIME, observation_result VARCHAR(500), abnormal_ref VARCHAR(500),
 operator_id BIGINT NOT NULL, created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
 FOREIGN KEY(appointment_id) REFERENCES appointment(appointment_id), FOREIGN KEY(staff_id) REFERENCES staff(staff_id),
 FOREIGN KEY(batch_id) REFERENCES vaccine_batch(batch_id), FOREIGN KEY(charge_id) REFERENCES charge_order(charge_id),
 FOREIGN KEY(operator_id) REFERENCES user_account(user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS inventory_transaction (
 transaction_id BIGINT PRIMARY KEY AUTO_INCREMENT, batch_id BIGINT NOT NULL,
 type VARCHAR(20) NOT NULL, quantity INT NOT NULL, receipt_id BIGINT UNIQUE, record_id BIGINT UNIQUE,
 actor_id BIGINT NOT NULL, occurred_at DATETIME NOT NULL,
 FOREIGN KEY(batch_id) REFERENCES vaccine_batch(batch_id), FOREIGN KEY(receipt_id) REFERENCES stock_receipt(receipt_id),
 FOREIGN KEY(record_id) REFERENCES vaccination_record(record_id), FOREIGN KEY(actor_id) REFERENCES user_account(user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS money_transaction (
 money_id BIGINT PRIMARY KEY AUTO_INCREMENT, type VARCHAR(20) NOT NULL, amount DECIMAL(14,2) NOT NULL,
 currency CHAR(3) NOT NULL DEFAULT 'CNY', channel VARCHAR(50) NOT NULL, source_system VARCHAR(80) NOT NULL,
 voucher VARCHAR(120) NOT NULL, request_key VARCHAR(80) NOT NULL UNIQUE,
 receipt_id BIGINT UNIQUE, charge_id BIGINT, original_money_id BIGINT UNIQUE,
 reason VARCHAR(500), occurred_at DATETIME NOT NULL, actor_id BIGINT NOT NULL,
 simulated TINYINT NOT NULL DEFAULT 0,
 created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
 UNIQUE KEY uk_money_voucher(source_system,voucher), UNIQUE KEY uk_charge_money(charge_id,type),
 FOREIGN KEY(receipt_id) REFERENCES stock_receipt(receipt_id), FOREIGN KEY(charge_id) REFERENCES charge_order(charge_id),
 FOREIGN KEY(original_money_id) REFERENCES money_transaction(money_id), FOREIGN KEY(actor_id) REFERENCES user_account(user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
