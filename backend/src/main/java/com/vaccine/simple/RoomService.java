package com.vaccine.simple;
import com.vaccine.security.Role;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;
import static com.vaccine.simple.Input.*;
@Service @RequiredArgsConstructor
public class RoomService {
    private final SimpleAccess a;
    public List<Map<String,Object>> list(){a.allow(Role.SUPER_ADMIN,Role.SCHEDULER,Role.NURSE,Role.RESIDENT);return a.db.queryForList("SELECT * FROM vaccination_room ORDER BY room_id");}
    public Map<String,Object> usable(long id){var r=a.one("SELECT * FROM vaccination_room WHERE room_id=?",id);check(enabled(r),"接种室已停用");return r;}
    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public Map<String,Object> save(Long id,Map<String,Object> m){
        a.allow(Role.SUPER_ADMIN);a.lock();String code=text(m,"code",40).toUpperCase(Locale.ROOT),name=text(m,"name",80),location=text(m,"location",200);int cap=quantity(m,"max_shift_capacity");
        check(code.matches("[A-Z0-9_-]+"),"接种室编号须为字母数字、下划线或连字符");
        if(id==null)return Map.of("room_id",a.insert("INSERT INTO vaccination_room(code,name,location,max_shift_capacity) VALUES (?,?,?,?)",code,name,location,cap));
        var old=a.one("SELECT * FROM vaccination_room WHERE room_id=? FOR UPDATE",id);
        check(old.get("code").equals(code),"接种室编号不能修改");
        if(a.count("SELECT COUNT(*) FROM shift WHERE room_id=? AND status='PUBLISHED'",id)>0){check(old.get("name").equals(name)&&old.get("location").equals(location),"请先处理未关闭班次再修改接种室名称或位置");check(a.count("SELECT COUNT(*) FROM shift WHERE room_id=? AND status='PUBLISHED' AND capacity>?",id,cap)==0,"容量不能低于已发布班次人数");}
        a.db.update("UPDATE vaccination_room SET name=?,location=?,max_shift_capacity=? WHERE room_id=?",name,location,cap,id);return Map.of("room_id",id);
    }
    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public void enable(long id,Map<String,Object> m){a.allow(Role.SUPER_ADMIN);a.lock();a.one("SELECT room_id FROM vaccination_room WHERE room_id=? FOR UPDATE",id);check(m.get("enabled") instanceof Boolean,"enabled须为布尔值");if(!Boolean.TRUE.equals(m.get("enabled")))check(a.count("SELECT COUNT(*) FROM shift WHERE room_id=? AND status='PUBLISHED'",id)==0,"请先处理未关闭班次再停用接种室");a.db.update("UPDATE vaccination_room SET enabled=? WHERE room_id=?",m.get("enabled"),id);}
}
