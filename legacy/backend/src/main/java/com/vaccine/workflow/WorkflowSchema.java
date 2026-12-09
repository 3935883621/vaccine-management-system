package com.vaccine.workflow;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.stereotype.Component;
import javax.sql.DataSource;

/** Additive, repeatable upgrade. No business table is dropped. */
@Component
@RequiredArgsConstructor
public class WorkflowSchema implements ApplicationRunner {
    private final JdbcTemplate db;
    private final DataSource dataSource;
    private volatile boolean ready;
    public boolean ready() { return ready; }
    public void run(ApplicationArguments args) throws Exception { initialize(); }
    public void initialize() throws Exception {
        if (db.queryForObject("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='appointment'",Integer.class)==0) return;
        try(var c=dataSource.getConnection()) { ScriptUtils.executeSqlScript(c,new ClassPathResource("workflow-schema.sql")); }
        column("appointment","recipient_id","BIGINT UNSIGNED NULL");
        column("appointment","previous_appointment_id","BIGINT NULL");
        column("appointment","program_id","BIGINT NULL");
        column("appointment","active_shift_id","BIGINT UNSIGNED GENERATED ALWAYS AS (CASE WHEN status IN(1,2) THEN shift_id ELSE NULL END) STORED");
        column("supply","returned_quantity","INT NOT NULL DEFAULT 0");
        column("supply","rejected_quantity","INT NOT NULL DEFAULT 0");
        column("vaccine_stock","transfer_id","BIGINT NULL");
        column("vaccine_stock","unit_tracked","TINYINT NOT NULL DEFAULT 0");
        column("batch","recalled","TINYINT NOT NULL DEFAULT 0");
        db.update("INSERT IGNORE INTO recipient(self_user_id,name,document_type,document_no,birth_date,gender) SELECT user_id,real_name,'ID_CARD',id_card,birth_date,gender FROM `user`");
        db.update("INSERT IGNORE INTO recipient_link(recipient_id,user_id,relation,status) SELECT id,self_user_id,'SELF','ACTIVE' FROM recipient WHERE self_user_id IS NOT NULL");
        db.update("UPDATE appointment a JOIN recipient r ON r.self_user_id=a.user_id SET a.recipient_id=r.id WHERE a.recipient_id IS NULL");
        index("appointment","uk_appointment_recipient_shift","CREATE UNIQUE INDEX uk_appointment_recipient_shift ON appointment(recipient_id,active_shift_id)");
        // Account uniqueness prevented one guardian booking different children in the same shift.
        if (hasIndex("appointment","uk_appointment_user_active_shift")) db.execute("ALTER TABLE appointment DROP INDEX uk_appointment_user_active_shift");
        if (hasIndex("appointment","uk_appointment_user_shift")) db.execute("ALTER TABLE appointment DROP INDEX uk_appointment_user_shift");
        db.update("INSERT IGNORE INTO vaccination_record(appointment_id,recipient_id,vaccine_id,institution_id,stock_id,dose_number,vaccine_name,institution_name,batch_no,expiry_date,doses_required,actual_time,source) SELECT a.appointment_id,a.recipient_id,a.vaccine_id,a.institution_id,a.stock_id,a.dose_number,v.name,i.name,s.batch_no,s.expiry_date,v.doses_required,COALESCE(a.vaccination_time,TIMESTAMP(a.appointment_date,'00:00:00')),'LEGACY_UNVERIFIED' FROM appointment a JOIN vaccine v ON v.vaccine_id=a.vaccine_id JOIN institution i ON i.institution_id=a.institution_id JOIN vaccine_stock s ON s.stock_id=a.stock_id WHERE a.status=2");
        db.update("INSERT INTO stock_event(stock_id,institution_id,event_type,before_quantity,after_quantity,before_locked,after_locked,physical_delta,reason) SELECT s.stock_id,s.institution_id,'OPENING',0,s.quantity,0,s.locked_quantity,s.quantity+s.locked_quantity,'迁移期初，历史流水未知' FROM vaccine_stock s WHERE NOT EXISTS(SELECT 1 FROM stock_event e WHERE e.stock_id=s.stock_id)");
        installTrigger("workflow_stock_insert", "AFTER INSERT", "0", "0", "NEW.quantity+NEW.locked_quantity");
        installTrigger("workflow_stock_update", "AFTER UPDATE", "OLD.quantity", "OLD.locked_quantity", "CAST(NEW.quantity AS SIGNED)+CAST(NEW.locked_quantity AS SIGNED)-CAST(OLD.quantity AS SIGNED)-CAST(OLD.locked_quantity AS SIGNED)");
        db.update("INSERT IGNORE INTO workflow_version(version) VALUES(6)");
        ready=true;
    }
    private void column(String table,String name,String definition) {
        if(db.queryForObject("SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name=? AND column_name=?",Integer.class,table,name)==0)
            db.execute("ALTER TABLE "+table+" ADD COLUMN "+name+" "+definition);
    }
    private boolean hasIndex(String table,String name) { return db.queryForObject("SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name=? AND index_name=?",Integer.class,table,name)>0; }
    private void index(String table,String name,String sql) { if(!hasIndex(table,name)) db.execute(sql); }
    private void installTrigger(String name,String timing,String before,String locked,String delta) {
        if(db.queryForObject("SELECT COUNT(*) FROM information_schema.triggers WHERE trigger_schema=DATABASE() AND trigger_name=?",Integer.class,name)>0) return;
        String condition=timing.contains("UPDATE")?"IF NEW.quantity<>OLD.quantity OR NEW.locked_quantity<>OLD.locked_quantity THEN ":"";
        db.execute("CREATE TRIGGER "+name+" "+timing+" ON vaccine_stock FOR EACH ROW BEGIN "+condition+
            "INSERT INTO stock_event(stock_id,institution_id,event_type,before_quantity,after_quantity,before_locked,after_locked,physical_delta,actor_id,actor_role,reason) VALUES(NEW.stock_id,NEW.institution_id,COALESCE(@wf_event,'EXTERNAL'),"+before+",NEW.quantity,"+locked+",NEW.locked_quantity,"+delta+",@wf_actor,@wf_role,@wf_reason); "+(condition.isEmpty()?"":"END IF; ")+"END");
    }
}
