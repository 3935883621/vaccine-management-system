package com.vaccine.single;

import com.vaccine.common.BusinessException;
import com.vaccine.security.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.*;
import static com.vaccine.single.Rules.*;

@Service
@RequiredArgsConstructor
public class RoomService {
    private final JdbcTemplate db;
    private final DemoClock clock;
    void role(Role... roles){if(!Arrays.asList(roles).contains(UserContext.role()))throw BusinessException.forbidden("无权管理接种室");}
    void lock(){db.queryForList("SELECT user_id FROM user_account WHERE role='SUPER_ADMIN' ORDER BY user_id LIMIT 1 FOR UPDATE");}
    long count(String sql,Object... args){return db.queryForObject(sql,Long.class,args);}
    Map<String,Object> row(long id){var rows=db.queryForList("SELECT * FROM vaccination_room WHERE room_id=? FOR UPDATE",id);check(!rows.isEmpty(),"接种室不存在");return rows.getFirst();}
    String code(Map<String,Object> m){String value=text(m,"code",40).toUpperCase(Locale.ROOT);check(value.matches("[A-Z0-9][A-Z0-9_-]{0,39}"),"接种室编号只允许字母、数字、下划线或连字符");return value;}
    public List<Map<String,Object>> list(){role(Role.SUPER_ADMIN,Role.SCHEDULER);return db.queryForList("SELECT r.*,(SELECT COUNT(*) FROM shift s WHERE s.room_id=r.room_id AND s.status='PUBLISHED') published_count FROM vaccination_room r ORDER BY r.room_id");}
    @Transactional public Map<String,Object> create(Map<String,Object> m){
        role(Role.SUPER_ADMIN);lock();String code=code(m),name=text(m,"name",80),location=text(m,"location",200);int capacity=positive(m,"max_shift_capacity");
        var key=new GeneratedKeyHolder();db.update(c->{var p=c.prepareStatement("INSERT INTO vaccination_room(code,name,location,max_shift_capacity,remark,created_by,updated_by) VALUES(?,?,?,?,?,?,?)",Statement.RETURN_GENERATED_KEYS);p.setString(1,code);p.setString(2,name);p.setString(3,location);p.setInt(4,capacity);p.setString(5,optional(m,"remark",500));p.setLong(6,UserContext.userId());p.setLong(7,UserContext.userId());return p;},key);
        return Map.of("room_id",Objects.requireNonNull(key.getKey()).longValue());
    }
    @Transactional public void update(long id,Map<String,Object> m){
        role(Role.SUPER_ADMIN);lock();var r=row(id);String code=code(m),name=text(m,"name",80),location=text(m,"location",200);int capacity=positive(m,"max_shift_capacity");
        boolean used=count("SELECT COUNT(*) FROM shift WHERE room_id=?",id)>0;
        check(!used||code.equals(r.get("code")),"已使用的接种室编号不能修改");
        boolean published=count("SELECT COUNT(*) FROM shift WHERE room_id=? AND status='PUBLISHED'",id)>0;
        check(!published||(name.equals(r.get("name"))&&location.equals(r.get("location"))),"该室有未关闭已发布班次，不能修改名称或位置");
        check(count("SELECT COUNT(*) FROM shift WHERE room_id=? AND status='PUBLISHED' AND capacity>?",id,capacity)==0,"接种室上限不能低于未关闭班次容量");
        db.update("UPDATE vaccination_room SET code=?,name=?,location=?,max_shift_capacity=?,remark=?,updated_by=?,updated_at=CURRENT_TIMESTAMP WHERE room_id=?",code,name,location,capacity,optional(m,"remark",500),UserContext.userId(),id);
    }
    @Transactional public void enabled(long id,Map<String,Object> m){
        role(Role.SUPER_ADMIN);lock();var r=row(id);boolean enabled=Boolean.TRUE.equals(m.get("enabled"));
        check(!enabled||r.get("max_shift_capacity")!=null,"请先核实并填写接种室每班最大人数");
        check(enabled||count("SELECT COUNT(*) FROM shift WHERE room_id=? AND status='PUBLISHED'",id)==0,"该室有未关闭已发布班次，请先处理班次再停用");
        db.update("UPDATE vaccination_room SET enabled=?,updated_by=?,updated_at=CURRENT_TIMESTAMP WHERE room_id=?",enabled?1:0,UserContext.userId(),id);
    }
    Map<String,Object> requireConfigured(long id,int capacity){var r=row(id);check(number(r,"enabled")==1,"接种室已停用");check(r.get("max_shift_capacity")!=null,"接种室容量待核实，不能用于新排班或发布");check(capacity<=number(r,"max_shift_capacity"),"预约容量超过接种室每班人数上限");return r;}
    void requireOpen(long id){check(count("SELECT COUNT(*) FROM vaccination_room WHERE room_id=? AND enabled=1",id)==1,"接种室已停用或不存在");}
    void conflicts(long shift,long room,long staff,LocalDateTime start,LocalDateTime end){
        check(count("SELECT COUNT(*) FROM shift WHERE room_id=? AND shift_id<>? AND status IN ('PUBLISHED','ENDED') AND starts_at<? AND ends_at>?",room,shift,end,start)==0,"该接种室已有重叠班次");
        check(count("SELECT COUNT(*) FROM shift WHERE staff_id=? AND shift_id<>? AND status IN ('PUBLISHED','ENDED') AND starts_at<? AND ends_at>?",staff,shift,end,start)==0,"该护士同期已有班次，不能跨室重复排班");
    }
    public List<Map<String,Object>> availability(Map<String,Object> m){
        role(Role.SUPER_ADMIN,Role.SCHEDULER);LocalDateTime start=time(m,"starts_at"),end=time(m,"ends_at");check(start.isAfter(clock.now())&&end.isAfter(start)&&start.toLocalDate().equals(end.toLocalDate()),"请查询未来同一天的有效时段");
        long exclude=m.get("exclude_shift_id")==null?0:id(m,"exclude_shift_id");var rows=list();
        for(var r:rows){long conflicts=count("SELECT COUNT(*) FROM shift WHERE room_id=? AND shift_id<>? AND status IN ('PUBLISHED','ENDED') AND starts_at<? AND ends_at>?",r.get("room_id"),exclude,end,start);r.put("available",number(r,"enabled")==1&&r.get("max_shift_capacity")!=null&&conflicts==0);r.put("conflict_count",conflicts);r.put("unavailable_reason",number(r,"enabled")!=1?"已停用":r.get("max_shift_capacity")==null?"容量待核实":conflicts>0?"时段已有班次":"");}
        return rows;
    }
}
