package com.vaccine.workflow;

import com.vaccine.common.BusinessException;
import com.vaccine.security.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.sql.*;
import java.time.*;
import java.util.*;

@Service @RequiredArgsConstructor
public class WorkflowSupport {
    private final JdbcTemplate db;
    public JdbcTemplate jdbc() { return db; }
    /** Prototype-wide write serialization. All business write entry points acquire this first. */
    @Transactional(propagation=Propagation.MANDATORY)
    public void lock() {
        db.queryForObject("SELECT id FROM workflow_mutex WHERE id=1 FOR UPDATE",Integer.class);
        db.update("SET @wf_actor=?, @wf_role=?, @wf_event='BUSINESS', @wf_reason=NULL",UserContext.userId(),UserContext.role()==null?"SYSTEM":UserContext.role().name());
    }
    public void event(String type,String reason) { db.update("SET @wf_event=?, @wf_reason=?",type,reason); }
    public Map<String,Object> one(String sql,Object... args) {
        var rows=db.queryForList(sql,args); if(rows.isEmpty()) throw BusinessException.badRequest("记录不存在或已变更"); return rows.getFirst();
    }
    public long id(Map<String,Object> m,String key) { Object v=m.get(key); return v==null?0:((Number)v).longValue(); }
    public long count(String sql,Object... args) { return Objects.requireNonNull(db.queryForObject(sql,Long.class,args)); }
    public long insert(String sql,Object... args) {
        var key=new org.springframework.jdbc.support.GeneratedKeyHolder();
        db.update(c->{var p=c.prepareStatement(sql,Statement.RETURN_GENERATED_KEYS);for(int i=0;i<args.length;i++) p.setObject(i+1,args[i]);return p;},key);
        return Objects.requireNonNull(key.getKey()).longValue();
    }
    public void require(boolean condition,String message) { if(!condition) throw BusinessException.badRequest(message); }
    public void role(Role... roles) { if(Arrays.stream(roles).noneMatch(r->r==UserContext.role())) throw BusinessException.forbidden("无权进行此操作"); }
    public long institution() { role(Role.INSTITUTION_ADMIN);return id(one("SELECT institution_id FROM institution_admin WHERE admin_id=?",UserContext.userId()),"institution_id"); }
    public void ownInstitution(long id) { if(institution()!=id) throw BusinessException.forbidden("无权操作其他机构数据"); }
    public void recipient(long id) {
        role(Role.USER);
        if(count("SELECT COUNT(*) FROM recipient_link WHERE recipient_id=? AND user_id=? AND status='ACTIVE'",id,UserContext.userId())==0) throw BusinessException.forbidden("未获得有效受种者授权");
    }
    public long self() {
        db.update("INSERT IGNORE INTO recipient(self_user_id,name,document_type,document_no,birth_date,gender) SELECT user_id,real_name,'ID_CARD',id_card,birth_date,gender FROM `user` WHERE user_id=?",UserContext.userId());
        long id=id(one("SELECT id FROM recipient WHERE self_user_id=?",UserContext.userId()),"id");
        db.update("INSERT IGNORE INTO recipient_link(recipient_id,user_id,relation,status) VALUES(?,?,'SELF','ACTIVE')",id,UserContext.userId());return id;
    }
    public void availableBatch(long batch) { require(count("SELECT COUNT(*) FROM batch WHERE batch_id=? AND recalled=0 AND production_date<=CURDATE() AND expiry_date>=CURDATE()",batch)==1,"批次已召回、未生产或已过期"); }
    public void notice(String key,Long recipient,Long user,String title,String content) {
        db.update("INSERT IGNORE INTO workflow_notice(event_key,recipient_id,user_id,title,content) VALUES(?,?,?,?,?)",key,recipient,user,title,content);
    }
    public LocalDate date(Object value) { return value==null?null: value instanceof java.sql.Date d?d.toLocalDate():LocalDate.parse(value.toString().substring(0,10)); }
    public LocalDateTime time(Object value) { return value instanceof Timestamp t?t.toLocalDateTime(): value instanceof LocalDateTime t?t:LocalDateTime.parse(value.toString().replace(' ','T')); }
}
