package com.vaccine.simple;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;
import javax.sql.DataSource;
import java.time.*;
import java.util.*;

@Component
@RequiredArgsConstructor
public class SimpleSchema implements ApplicationRunner {
    private volatile boolean ready;
    public boolean ready() { return ready; }
    public static final Set<String> TABLES=Set.of("user_account","resident","nurse","vaccine","stock_receipt","shift","appointment","vaccination_room");
    private final JdbcTemplate db;
    private final DataSource dataSource;
    private final SimpleSettings settings;
    private final BCryptPasswordEncoder encoder;
    private final Clock clock;
    public static boolean allowedDatabase(String name) { return "vaccine_simple_v1".equals(name)||name.matches("vaccine_simple_test_[a-f0-9]{32}"); }
    @Override public void run(ApplicationArguments args) throws Exception {
        String name=db.queryForObject("SELECT DATABASE()",String.class);
        if(name==null||!allowedDatabase(name))throw new IllegalStateException("拒绝初始化：只允许独立vaccine_simple_v1或随机简化测试库");
        Set<String> existing=new HashSet<>(db.queryForList("SELECT table_name FROM information_schema.tables WHERE table_schema=DATABASE()",String.class));
        if(!existing.isEmpty()&&!existing.equals(TABLES)&&!existing.equals(new HashSet<>(TABLES.stream().filter(t->!t.equals("vaccination_room")).toList())))throw new IllegalStateException("目标库不是空库或完整七表/八表结构，停止初始化");
        new ResourceDatabasePopulator(new ClassPathResource("simple-schema.sql")).execute(dataSource);
        for(String definition:List.of("service_price_snapshot DECIMAL(10,2) NOT NULL DEFAULT 0.00","settlement_reference VARCHAR(80) NULL","timeout_at DATETIME NULL","precheck_actual_time DATETIME NULL","recorded_at DATETIME NULL","late_registration_reason VARCHAR(200) NULL","registration_history JSON NULL")) {
            String column=definition.split(" ")[0];
            if(db.queryForObject("SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='appointment' AND column_name=?",Integer.class,column)==0)db.execute("ALTER TABLE appointment ADD COLUMN "+definition);
        }
        db.update("UPDATE appointment SET registration_history=JSON_ARRAY(JSON_OBJECT('operation','LEGACY_NO_SHOW_RECLASSIFIED','previous_status',status,'previous_reason',termination_reason,'previous_result_at',result_at)),timeout_at=COALESCE(timeout_at,result_at),status='UNHANDLED',result_at=NULL,termination_reason='旧版自动或关班推定爽约，待现场核实' WHERE status='NO_SHOW' AND registration_history IS NULL");
        for(String definition:List.of("service_price DECIMAL(10,2) NOT NULL DEFAULT 0.00","room_id BIGINT NULL","room_name_snapshot VARCHAR(80) NULL","room_location_snapshot VARCHAR(200) NULL")){String column=definition.split(" ")[0];if(db.queryForObject("SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='shift' AND column_name=?",Integer.class,column)==0)db.execute("ALTER TABLE shift ADD COLUMN "+definition);}
        if(db.queryForObject("SELECT COUNT(*) FROM vaccination_room",Integer.class)==0)db.update("INSERT INTO vaccination_room(code,name,location,max_shift_capacity) VALUES ('ROOM-A','原固定接种室',?,?)",settings.location(),settings.capacity());
        db.update("UPDATE shift s JOIN vaccination_room r ON r.code='ROOM-A' SET s.room_id=r.room_id WHERE s.room_id IS NULL");
        db.update("UPDATE shift s JOIN vaccination_room r ON r.room_id=s.room_id SET s.room_name_snapshot=COALESCE(s.room_name_snapshot,r.name),s.room_location_snapshot=COALESCE(s.room_location_snapshot,r.location) WHERE s.status<>'DRAFT'");
        db.execute("ALTER TABLE shift MODIFY COLUMN room_id BIGINT NOT NULL, MODIFY COLUMN location_snapshot VARCHAR(600) NULL");
        if(db.queryForObject("SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema=DATABASE() AND table_name='shift' AND column_name='room_id' AND referenced_table_name='vaccination_room'",Integer.class)==0)db.execute("ALTER TABLE shift ADD CONSTRAINT fk_shift_room FOREIGN KEY(room_id) REFERENCES vaccination_room(room_id)");
        if(db.queryForObject("SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='shift' AND index_name='idx_room_time'",Integer.class)==0)db.execute("ALTER TABLE shift ADD KEY idx_room_time(room_id,status,starts_at,ends_at)");
        if(db.queryForObject("SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema=DATABASE() AND referenced_table_name IS NOT NULL",Integer.class)!=13)throw new IllegalStateException("简化库须有13外键");
        if(db.queryForObject("SELECT COUNT(*) FROM user_account WHERE role NOT IN ('SUPER_ADMIN','SCHEDULER','WAREHOUSE_ADMIN','NURSE','RESIDENT')",Integer.class)>0)throw new IllegalStateException("发现旧角色，拒绝启动");
        int admins=db.queryForObject("SELECT COUNT(*) FROM user_account WHERE role='SUPER_ADMIN'",Integer.class);
        if(admins==0) {
            if(db.queryForObject("SELECT COUNT(*) FROM user_account",Integer.class)>0)throw new IllegalStateException("已有账号但缺少超管");
            String password="Simple-"+UUID.randomUUID()+"!";
            settings.bootstrap(password);
            db.update("INSERT INTO user_account(username,password_hash,display_name,phone,role,created_at) VALUES (?,?,?,?,?,?)","admin",encoder.encode(password),"超级管理员","13800000000","SUPER_ADMIN",LocalDateTime.now(clock));
        }
        if(db.queryForObject("SELECT COUNT(*) FROM user_account WHERE role='SUPER_ADMIN' AND enabled=1",Integer.class)!=1)throw new IllegalStateException("唯一超管状态异常");
        if(db.queryForObject("SELECT COUNT(*) FROM shift s JOIN vaccination_room r ON r.room_id=s.room_id WHERE s.status='PUBLISHED' AND (r.enabled<>1 OR s.capacity>r.max_shift_capacity)",Integer.class)>0)throw new IllegalStateException("接种室配置与未关闭班次不一致");
        ready=true;
    }
}
