CREATE TABLE IF NOT EXISTS user_account (
 user_id BIGINT PRIMARY KEY AUTO_INCREMENT, username VARCHAR(50) NOT NULL UNIQUE,
 password_hash VARCHAR(100) NOT NULL, display_name VARCHAR(80) NOT NULL, phone VARCHAR(30) NOT NULL,
 role VARCHAR(30) NOT NULL, enabled BOOLEAN NOT NULL DEFAULT TRUE, token_version BIGINT NOT NULL DEFAULT 0,
 created_by_user_id BIGINT NULL, created_at DATETIME NOT NULL,
 singleton_admin TINYINT GENERATED ALWAYS AS (CASE WHEN role='SUPER_ADMIN' THEN 1 ELSE NULL END) STORED,
 UNIQUE KEY uq_single_admin(singleton_admin), FOREIGN KEY(created_by_user_id) REFERENCES user_account(user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS resident (
 resident_id BIGINT PRIMARY KEY AUTO_INCREMENT, user_id BIGINT NOT NULL UNIQUE, name VARCHAR(80) NOT NULL,
 birth_date DATE NOT NULL, phone VARCHAR(30) NOT NULL, document_type VARCHAR(20) NOT NULL,
 document_cipher TEXT NOT NULL, document_digest CHAR(64) NOT NULL UNIQUE,
 FOREIGN KEY(user_id) REFERENCES user_account(user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS nurse (
 nurse_id BIGINT PRIMARY KEY AUTO_INCREMENT, user_id BIGINT NOT NULL UNIQUE, name VARCHAR(80) NOT NULL,
 phone VARCHAR(30) NOT NULL, qualification_ref VARCHAR(200) NOT NULL, training_ref VARCHAR(200) NOT NULL,
 FOREIGN KEY(user_id) REFERENCES user_account(user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS vaccine (
 vaccine_id BIGINT PRIMARY KEY AUTO_INCREMENT, name VARCHAR(100) NOT NULL, specification VARCHAR(100) NOT NULL,
 manufacturer VARCHAR(100) NOT NULL, license_holder VARCHAR(100) NOT NULL, batch_no VARCHAR(80) NOT NULL,
 expiry_date DATE NOT NULL, service_category VARCHAR(20) NOT NULL, enabled BOOLEAN NOT NULL DEFAULT TRUE,
 physical_quantity INT NOT NULL DEFAULT 0, reserved_quantity INT NOT NULL DEFAULT 0, version BIGINT NOT NULL DEFAULT 0,
 warehouse_user_id BIGINT NOT NULL, created_at DATETIME NOT NULL,
 UNIQUE KEY uq_batch(manufacturer,batch_no,specification,service_category),
 FOREIGN KEY(warehouse_user_id) REFERENCES user_account(user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS stock_receipt (
 receipt_id BIGINT PRIMARY KEY AUTO_INCREMENT, vaccine_id BIGINT NOT NULL, warehouse_user_id BIGINT NOT NULL,
 request_key VARCHAR(80) NOT NULL UNIQUE, voucher_line VARCHAR(100) NOT NULL UNIQUE,
 quantity INT NOT NULL, packaging VARCHAR(100) NOT NULL, source_cdc VARCHAR(200) NOT NULL,
 distributor VARCHAR(200) NOT NULL, acceptance_ref VARCHAR(200) NOT NULL, temperature_ref VARCHAR(200) NOT NULL,
 received_at DATETIME NOT NULL, created_at DATETIME NOT NULL,
 FOREIGN KEY(vaccine_id) REFERENCES vaccine(vaccine_id), FOREIGN KEY(warehouse_user_id) REFERENCES user_account(user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS vaccination_room (
 room_id BIGINT PRIMARY KEY AUTO_INCREMENT, code VARCHAR(40) NOT NULL UNIQUE, name VARCHAR(80) NOT NULL,
 location VARCHAR(200) NOT NULL, max_shift_capacity INT NOT NULL, enabled BOOLEAN NOT NULL DEFAULT TRUE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS shift (
 shift_id BIGINT PRIMARY KEY AUTO_INCREMENT, room_id BIGINT NOT NULL, room_name_snapshot VARCHAR(80) NULL, room_location_snapshot VARCHAR(200) NULL, nurse_id BIGINT NOT NULL, vaccine_id BIGINT NOT NULL,
 scheduler_user_id BIGINT NOT NULL, closed_by_user_id BIGINT NULL, starts_at DATETIME NOT NULL, ends_at DATETIME NOT NULL,
 capacity INT NOT NULL, service_price DECIMAL(10,2) NOT NULL DEFAULT 0.00, status VARCHAR(20) NOT NULL DEFAULT 'DRAFT', location_snapshot VARCHAR(600) NULL,
 location_capacity_snapshot INT NULL, nurse_name_snapshot VARCHAR(80) NULL, close_reason VARCHAR(200) NULL,
 closed_at DATETIME NULL, created_at DATETIME NOT NULL, version BIGINT NOT NULL DEFAULT 0,
 KEY idx_room_time(room_id,status,starts_at,ends_at), FOREIGN KEY(room_id) REFERENCES vaccination_room(room_id),
 KEY idx_shift_time(status,starts_at,ends_at), KEY idx_nurse_time(nurse_id,status,starts_at,ends_at),
 FOREIGN KEY(nurse_id) REFERENCES nurse(nurse_id), FOREIGN KEY(vaccine_id) REFERENCES vaccine(vaccine_id),
 FOREIGN KEY(scheduler_user_id) REFERENCES user_account(user_id), FOREIGN KEY(closed_by_user_id) REFERENCES user_account(user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS appointment (
 appointment_id BIGINT PRIMARY KEY AUTO_INCREMENT, appointment_no VARCHAR(50) NOT NULL UNIQUE,
 resident_id BIGINT NOT NULL, shift_id BIGINT NOT NULL, request_key VARCHAR(80) NOT NULL UNIQUE,
 service_price_snapshot DECIMAL(10,2) NOT NULL DEFAULT 0.00, settlement_reference VARCHAR(80) NULL,
 status VARCHAR(30) NOT NULL DEFAULT 'BOOKED', created_at DATETIME NOT NULL,
 timeout_at DATETIME NULL, precheck_actual_time DATETIME NULL, recorded_at DATETIME NULL, late_registration_reason VARCHAR(200) NULL, registration_history JSON NULL, precheck_result VARCHAR(10) NULL,
 precheck_ref VARCHAR(200) NULL, consent_ref VARCHAR(200) NULL, prechecked_at DATETIME NULL,
 actual_time DATETIME NULL, vaccination_site VARCHAR(100) NULL, administration_route VARCHAR(100) NULL,
 dose_description VARCHAR(100) NULL, trace_code VARCHAR(100) NULL, vaccination_notes VARCHAR(300) NULL,
 nurse_name_snapshot VARCHAR(80) NULL, termination_reason VARCHAR(200) NULL, result_at DATETIME NULL,
 KEY idx_resident_status(resident_id,status), KEY idx_appointment_shift(shift_id,status),
 FOREIGN KEY(resident_id) REFERENCES resident(resident_id), FOREIGN KEY(shift_id) REFERENCES shift(shift_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
