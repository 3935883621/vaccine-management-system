package com.vaccine.single;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.*;
import org.springframework.stereotype.Component;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.core.io.ClassPathResource;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import javax.sql.DataSource;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class SingleSchema implements ApplicationRunner {
    private final JdbcTemplate jdbc;
    private final DataSource dataSource;
    private final BCryptPasswordEncoder encoder;
    private final SingleSettings settings;
    private final DemoClock clock;
    private final AppointmentExpiryService expiry;
    private final org.springframework.transaction.PlatformTransactionManager transactions;
    private volatile boolean ready;
    public boolean ready() { return ready; }
    public void run(ApplicationArguments args) throws Exception {
        long legacy=jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name IN ('institution','vaccine_stock','workflow_version')",Long.class);
        if(legacy>0) throw new IllegalStateException("检测到旧版业务数据库，拒绝自动修改；请使用独立的v1.3数据库");
        try(var c=dataSource.getConnection()) {ScriptUtils.executeSqlScript(c,new ClassPathResource("single-schema.sql"));}
        column("charge_order","payment_policy","VARCHAR(40) NOT NULL DEFAULT 'LEGACY_ONSITE'");
        column("charge_order","prepayment_amount","DECIMAL(14,2) NOT NULL DEFAULT 0");
        column("charge_order","policy_snapshot","VARCHAR(500)");
        column("charge_order","retained_amount","DECIMAL(14,2) NOT NULL DEFAULT 0");
        column("charge_order","retained_reason","VARCHAR(30)");
        column("charge_order","settled_at","DATETIME");
        column("charge_order","final_receivable","DECIMAL(14,2)");
        column("money_transaction","simulated","TINYINT NOT NULL DEFAULT 0");
        column("appointment","payment_deadline","DATETIME");
        column("appointment","termination_source","VARCHAR(30)");
        column("charge_order","updated_source","VARCHAR(30) NOT NULL DEFAULT 'USER'");
        if(jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='charge_order' AND column_name='updated_by' AND is_nullable='NO'",Long.class)>0)
            jdbc.execute("ALTER TABLE charge_order MODIFY COLUMN updated_by BIGINT NULL");
        column("shift","room_id","BIGINT NULL");
        column("shift","room_code_snapshot","VARCHAR(40)");
        column("shift","room_name_snapshot","VARCHAR(80)");
        column("shift","room_location_snapshot","VARCHAR(200)");
        column("shift","room_capacity_snapshot","INT");
        column("staff","user_id","BIGINT UNIQUE");
        if(jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema=DATABASE() AND table_name='staff' AND column_name='user_id' AND referenced_table_name='user_account'",Long.class)==0)
            jdbc.execute("ALTER TABLE staff ADD CONSTRAINT fk_staff_user FOREIGN KEY(user_id) REFERENCES user_account(user_id)");
        column("staff","phone","VARCHAR(30)");
        column("vaccination_record","vaccination_site","VARCHAR(100)");
        column("vaccination_record","administration_route","VARCHAR(100)");
        column("vaccination_record","dose_description","VARCHAR(100)");
        column("vaccination_record","vaccination_notes","VARCHAR(500)");
        if(jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='charge_order' AND column_name='created_at' AND data_type='timestamp'",Long.class)>0)
            jdbc.execute("ALTER TABLE charge_order MODIFY COLUMN created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP");
        if(jdbc.queryForObject("SELECT COUNT(*) FROM user_account WHERE role='SUPER_ADMIN'",Long.class)==0) {
            String password=System.getenv("VACCINE_BOOTSTRAP_PASSWORD");
            if(password==null||password.isBlank()) password=UUID.randomUUID().toString();
            Rules.check(password.length()>=10,"初始管理员密码至少10位");
            jdbc.update("INSERT INTO user_account(username,password_hash,display_name,role) VALUES('admin',?,'超级管理员','SUPER_ADMIN')",encoder.encode(password));
            settings.bootstrapPassword(password);
        }
        enforceSingleAdministrator();
        migrateRoomsAndDeadlines();
        ready=true;
    }
    void migrateRoomsAndDeadlines() {
        long admin=jdbc.queryForObject("SELECT user_id FROM user_account WHERE role='SUPER_ADMIN'",Long.class);
        if(jdbc.queryForObject("SELECT COUNT(*) FROM shift WHERE room_id IS NULL",Long.class)>0){
            jdbc.update("INSERT INTO vaccination_room(code,name,location,max_shift_capacity,created_by,updated_by,remark) VALUES('LEGACY-ROOM-01','原场所（历史未细分）','历史未记录具体门牌，待机构核实',NULL,?,?, '迁移占位房间，不代表已核实的真实接种室') ON DUPLICATE KEY UPDATE code=code",admin,admin);
            long room=jdbc.queryForObject("SELECT room_id FROM vaccination_room WHERE code='LEGACY-ROOM-01'",Long.class);
            jdbc.update("UPDATE shift SET room_id=? WHERE room_id IS NULL",room);
        }
        jdbc.update("UPDATE shift s JOIN vaccination_room r ON r.room_id=s.room_id SET s.room_code_snapshot=r.code,s.room_name_snapshot=r.name,s.room_location_snapshot=r.location,s.room_capacity_snapshot=r.max_shift_capacity WHERE s.status<>'DRAFT' AND s.room_name_snapshot IS NULL");
        if(jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema=DATABASE() AND table_name='shift' AND column_name='room_id' AND referenced_table_name='vaccination_room'",Long.class)==0)
            jdbc.execute("ALTER TABLE shift ADD CONSTRAINT fk_shift_room FOREIGN KEY(room_id) REFERENCES vaccination_room(room_id)");
        if(jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='shift' AND column_name='room_id' AND is_nullable='YES'",Long.class)>0)
            jdbc.execute("ALTER TABLE shift MODIFY COLUMN room_id BIGINT NOT NULL");
        index("shift","idx_shift_room","room_id,status,starts_at,ends_at");index("shift","idx_shift_staff","staff_id,status,starts_at,ends_at");index("appointment","idx_appointment_expiry","status,payment_deadline");
        // One-time grace for legacy simulated unpaid records; never renew a saved deadline on restart.
        var at=clock.now();
        jdbc.update("UPDATE appointment a JOIN shift s ON s.shift_id=a.shift_id JOIN charge_order c ON c.appointment_id=a.appointment_id SET a.payment_deadline=LEAST(?,s.starts_at),a.termination_source='MIGRATION_GRACE' WHERE a.payment_deadline IS NULL AND a.status='BOOKED' AND c.status='PREPAY_PENDING' AND c.payment_policy=?",at.plusMinutes(expiry.timeoutMinutes()),SimulatedPaymentService.POLICY);
    }
    private void index(String table,String name,String columns){
        if(jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name=? AND index_name=?",Long.class,table,name)==0)jdbc.execute("ALTER TABLE "+table+" ADD INDEX "+name+"("+columns+")");
    }
    private void column(String table,String name,String type) {
        if(jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name=? AND column_name=?",Long.class,table,name)==0)
            jdbc.execute("ALTER TABLE "+table+" ADD COLUMN "+name+" "+type);
    }

    /** Preserve the bootstrap administrator; retire duplicate privileges without deleting audit identities. */
    void enforceSingleAdministrator() throws Exception {
        var rows=jdbc.queryForList("SELECT user_id,username,display_name,role,enabled,token_version FROM user_account WHERE role='SUPER_ADMIN' ORDER BY CASE WHEN username='admin' THEN 0 ELSE 1 END,user_id");
        if(rows.isEmpty()) throw new IllegalStateException("缺少系统初始化的唯一超级管理员");
        long retained=((Number)rows.getFirst().get("user_id")).longValue();
        if(rows.size()>1 || ((Number)rows.getFirst().get("enabled")).intValue()!=1) {
            settings.backupAdministratorAccounts(rows);
            new org.springframework.transaction.support.TransactionTemplate(transactions).executeWithoutResult(status->{
                jdbc.queryForList("SELECT user_id FROM user_account WHERE role='SUPER_ADMIN' ORDER BY user_id FOR UPDATE");
                jdbc.update("UPDATE user_account SET role='PURCHASER',enabled=0,token_version=token_version+1 WHERE role='SUPER_ADMIN' AND user_id<>?",retained);
                jdbc.update("UPDATE user_account SET enabled=1,token_version=token_version+1 WHERE user_id=? AND enabled<>1",retained);
            });
        }
        if(jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='user_account' AND column_name='super_admin_slot'",Long.class)==0)
            jdbc.execute("ALTER TABLE user_account ADD COLUMN super_admin_slot TINYINT GENERATED ALWAYS AS (CASE WHEN role='SUPER_ADMIN' THEN 1 ELSE NULL END) STORED");
        if(jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='user_account' AND index_name='uk_single_super_admin'",Long.class)==0)
            jdbc.execute("ALTER TABLE user_account ADD UNIQUE INDEX uk_single_super_admin(super_admin_slot)");
        settings.reconcileDemoAdministrator(rows.getFirst().get("username").toString());
    }
}
