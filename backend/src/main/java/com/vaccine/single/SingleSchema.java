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
        ready=true;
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
