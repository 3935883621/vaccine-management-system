package com.vaccine.simple;

import com.vaccine.common.BusinessException;
import com.vaccine.security.*;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.util.*;
import static com.vaccine.simple.Input.*;

@Service
@RequiredArgsConstructor
public class AccountService {
    private final SimpleAccess a;
    private final BCryptPasswordEncoder encoder;
    private final JwtUtil jwt;
    private final SimpleSettings settings;
    public Map<String,Object> login(Map<String,Object> m) {
        var rows=a.db.queryForList("SELECT * FROM user_account WHERE username=?",text(m,"username",50));
        if(rows.isEmpty())throw BusinessException.unauthorized("用户不存在");
        var row=rows.getFirst();if(!enabled(row))throw BusinessException.forbidden("账号已停用");
        if(!encoder.matches(text(m,"password",72),row.get("password_hash").toString()))throw BusinessException.unauthorized("密码错误");
        Role role=Role.valueOf(row.get("role").toString());
        check(Set.of(Role.SUPER_ADMIN,Role.SCHEDULER,Role.WAREHOUSE_ADMIN,Role.NURSE,Role.RESIDENT).contains(role),"旧角色不可登录简化版本");
        return Map.of("user_id",row.get("user_id"),"token",jwt.generateToken(n(row,"user_id"),role,n(row,"token_version")),"role",role.name(),"username",row.get("username"),"realName",row.get("display_name"));
    }
    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED) public Map<String,Object> register(Map<String,Object> m) {
        a.lockAnonymous();String name=text(m,"name",80),phone=phone(m);LocalDate birth=date(m,"birth_date");check(!birth.isAfter(a.now().toLocalDate()),"出生日期不能在未来");
        String type=documentType(m),document=document(m,type);
        long user=a.insert("INSERT INTO user_account(username,password_hash,display_name,phone,role,created_at) VALUES (?,?,?,?,?,?)",username(m),encoder.encode(Input.password(m,"password")),name,phone,"RESIDENT",a.now());
        long id=a.insert("INSERT INTO resident(user_id,name,phone,birth_date,document_type,document_cipher,document_digest) VALUES (?,?,?,?,?,?,?)",user,name,phone,birth,type,settings.encrypt(document),settings.digest(type,document));
        return Map.of("user_id",user,"resident_id",id);
    }
    private String documentType(Map<String,Object> m) { String type=text(m,"document_type",20);check(Set.of("ID_CARD","PASSPORT","OTHER").contains(type),"证件类型无效");return type; }
    private String document(Map<String,Object> m,String type) {
        String value=text(m,"document_no",80).toUpperCase(Locale.ROOT);
        check(type.equals("ID_CARD")?value.matches("[1-9][0-9]{16}[0-9X]"):value.matches("[A-Z0-9][A-Z0-9-]{4,79}"),"证件格式无效：身份证18位，护照/其他证件5—80位字母数字或连字符");return value;
    }
    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED) public Map<String,Object> create(Map<String,Object> m) {
        a.allow(Role.SUPER_ADMIN);a.lock();a.noAuditOverrides(m);
        Role role=Role.valueOf(text(m,"role",30));check(Set.of(Role.NURSE,Role.SCHEDULER,Role.WAREHOUSE_ADMIN).contains(role),"仅可创建护士、排班员或仓库管理员");
        String name=text(m,"display_name",80),phone=phone(m);
        long id=a.insert("INSERT INTO user_account(username,password_hash,display_name,phone,role,created_by_user_id,created_at) VALUES (?,?,?,?,?,?,?)",username(m),encoder.encode(Input.password(m,"password")),name,phone,role.name(),a.actor(),a.now());
        if(role==Role.NURSE) a.insert("INSERT INTO nurse(user_id,name,phone,qualification_ref,training_ref) VALUES (?,?,?,?,?)",id,name,phone,text(m,"qualification_ref",200),text(m,"training_ref",200));
        return Map.of("user_id",id);
    }
    public List<Map<String,Object>> accounts() { a.allow(Role.SUPER_ADMIN);return a.db.queryForList("SELECT user_id,username,display_name,phone,role,enabled,created_by_user_id,created_at FROM user_account ORDER BY user_id"); }
    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED) public void enable(long id,Map<String,Object> m) {
        a.allow(Role.SUPER_ADMIN);a.lock();var row=a.one("SELECT * FROM user_account WHERE user_id=? FOR UPDATE",id);
        check(Set.of("SCHEDULER","WAREHOUSE_ADMIN","NURSE").contains(row.get("role")),"只能启停内部业务账号，不能启停超管或居民");
        check(m.get("enabled") instanceof Boolean,"enabled须为布尔值");boolean on=(Boolean)m.get("enabled");
        if(!on && row.get("role").equals("NURSE"))check(a.count("SELECT COUNT(*) FROM shift s JOIN nurse n ON s.nurse_id=n.nurse_id WHERE n.user_id=? AND s.status='PUBLISHED'",id)==0,"护士尚有未关闭班次，请排班员先处理");
        a.db.update("UPDATE user_account SET enabled=?,token_version=token_version+1 WHERE user_id=?",on,id);
    }
    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED) public void password(Map<String,Object> m) {
        a.allow(Role.SUPER_ADMIN,Role.SCHEDULER,Role.WAREHOUSE_ADMIN,Role.NURSE,Role.RESIDENT);a.lock();var row=a.one("SELECT password_hash FROM user_account WHERE user_id=? FOR UPDATE",a.actor());
        check(encoder.matches(text(m,"old_password",72),row.get("password_hash").toString()),"原密码错误");
        a.db.update("UPDATE user_account SET password_hash=?,token_version=token_version+1 WHERE user_id=?",encoder.encode(Input.password(m,"new_password")),a.actor());
    }
    public Map<String,Object> me() {
        a.allow(Role.SUPER_ADMIN,Role.SCHEDULER,Role.WAREHOUSE_ADMIN,Role.NURSE,Role.RESIDENT);
        var row=a.one("SELECT user_id,username,display_name,phone,role FROM user_account WHERE user_id=?",a.actor());
        if(UserContext.role()==Role.RESIDENT)row.put("profile",a.one("SELECT resident_id,name,phone,birth_date,document_type FROM resident WHERE user_id=?",a.actor()));
        return row;
    }
    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED) public void profile(Map<String,Object> m) {
        a.allow(Role.RESIDENT);a.lock();var row=a.one("SELECT * FROM resident WHERE user_id=? FOR UPDATE",a.actor());
        String name=text(m,"name",80),phone=phone(m);LocalDate birth=date(m,"birth_date");check(!birth.isAfter(a.now().toLocalDate()),"出生日期不能在未来");
        String type=Objects.toString(row.get("document_type")),cipher=Objects.toString(row.get("document_cipher")),digest=Objects.toString(row.get("document_digest"));
        if(m.containsKey("document_no")&&!optional(m,"document_no",80).isEmpty()){type=documentType(m);String document=document(m,type);cipher=settings.encrypt(document);digest=settings.digest(type,document);}
        if(a.count("SELECT COUNT(*) FROM appointment WHERE resident_id=?",row.get("resident_id"))>0)check(name.equals(row.get("name"))&&birth.equals(((java.sql.Date)row.get("birth_date")).toLocalDate())&&digest.equals(row.get("document_digest"))&&type.equals(row.get("document_type")),"已有预约后姓名、生日和证件身份不可变更");
        a.db.update("UPDATE resident SET name=?,phone=?,birth_date=?,document_type=?,document_cipher=?,document_digest=? WHERE resident_id=?",name,phone,birth,type,cipher,digest,row.get("resident_id"));
        a.db.update("UPDATE user_account SET display_name=?,phone=? WHERE user_id=?",name,phone,a.actor());
    }
    public List<Map<String,Object>> nurses() {
        a.allow(Role.SUPER_ADMIN,Role.SCHEDULER);
        if(UserContext.role()==Role.SCHEDULER)return a.db.queryForList("SELECT n.nurse_id,n.name,u.enabled FROM nurse n JOIN user_account u ON u.user_id=n.user_id WHERE u.role='NURSE' ORDER BY n.nurse_id");
        return a.db.queryForList("SELECT n.*,u.username,u.enabled FROM nurse n JOIN user_account u ON u.user_id=n.user_id ORDER BY n.nurse_id");
    }
    public Map<String,Object> nurseProfile() { a.allow(Role.NURSE);return a.one("SELECT nurse_id,name,phone,qualification_ref,training_ref FROM nurse WHERE user_id=?",a.actor()); }
    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED) public void nurse(long id,Map<String,Object> m) {
        a.allow(Role.SUPER_ADMIN);a.lock();var row=a.one("SELECT * FROM nurse WHERE nurse_id=? FOR UPDATE",id);
        String name=text(m,"name",80),phone=phone(m);
        a.db.update("UPDATE nurse SET name=?,phone=?,qualification_ref=?,training_ref=? WHERE nurse_id=?",name,phone,text(m,"qualification_ref",200),text(m,"training_ref",200),id);
        a.db.update("UPDATE user_account SET display_name=?,phone=? WHERE user_id=?",name,phone,row.get("user_id"));
    }
}
