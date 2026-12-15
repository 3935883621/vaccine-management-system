package com.vaccine.single;

import com.vaccine.common.BusinessException;
import com.vaccine.security.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.sql.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import static com.vaccine.single.Rules.*;

/** Single-site commands serialize on the bootstrap administrator row, then lock their business rows.
 * This deliberately modest concurrency strategy also protects empty interval queries on MySQL 8.0.11.
 * All state changes, source documents and ledgers participate in the same database transaction.
 */
@Service
@RequiredArgsConstructor
public class ClinicService {
    private final JdbcTemplate db;
    private final BCryptPasswordEncoder encoder;
    private final JwtUtil jwt;
    private final SingleSettings settings;
    private final SimulatedPaymentService simulated;
    private final DemoClock clock;
    private final RoomService rooms;
    private final AppointmentExpiryService expiry;
    private final PlatformTransactionManager transactions;
    LocalDateTime now() {return clock.now();}
    LocalDate today() {return clock.today();}
    private static final Set<Role> INTERNAL=Set.of(Role.SCHEDULER,Role.PURCHASER,Role.STAFF_MANAGER);
    private static final String APPOINTMENTS="SELECT a.*,r.name resident_name,r.phone,s.starts_at,s.ends_at,s.staff_id,s.batch_id,s.status shift_status,COALESCE(s.room_code_snapshot,rm.code) room_code,COALESCE(s.room_name_snapshot,rm.name) room_name,COALESCE(s.room_location_snapshot,rm.location) room_location,s.room_id,v.name vaccine_name,b.batch_no,f.name staff_name,c.charge_id,c.status charge_status,c.receivable,c.payment_policy,c.policy_snapshot,c.prepayment_amount,c.retained_amount,c.retained_reason,c.final_receivable,CASE WHEN c.status IN ('PREPAY_PENDING','PREPAID','PENDING') THEN GREATEST(c.receivable-COALESCE((SELECT SUM(p.amount) FROM money_transaction p WHERE p.charge_id=c.charge_id AND p.type IN ('PREPAYMENT','COLLECTION')),0),0) ELSE 0 END balance_due,c.vaccine_fee,c.service_fee,c.price_basis,vr.record_id,vr.actual_time,vr.trace_code,vr.vaccination_site,vr.administration_route,vr.dose_description,vr.vaccination_notes,vr.observation_start,vr.observation_end,vr.observation_result,vr.abnormal_ref,COALESCE((SELECT SUM(m.amount) FROM money_transaction m WHERE m.charge_id=c.charge_id AND m.type IN ('PREPAYMENT','COLLECTION')),0) collected,COALESCE((SELECT SUM(m.amount) FROM money_transaction m WHERE m.charge_id=c.charge_id AND m.type IN ('PREPAY_REFUND','REFUND')),0) refunded FROM appointment a JOIN resident r ON r.resident_id=a.resident_id JOIN shift s ON s.shift_id=a.shift_id JOIN vaccine_batch b ON b.batch_id=s.batch_id JOIN vaccine v ON v.vaccine_id=b.vaccine_id JOIN staff f ON f.staff_id=s.staff_id JOIN vaccination_room rm ON rm.room_id=s.room_id LEFT JOIN charge_order c ON c.appointment_id=a.appointment_id LEFT JOIN vaccination_record vr ON vr.appointment_id=a.appointment_id";

    void role(Role... roles) {if(!Arrays.asList(roles).contains(UserContext.role())) throw BusinessException.forbidden("无权执行此操作");}
    long actor() {if(UserContext.userId()==null) throw BusinessException.unauthorized("请登录"); return UserContext.userId();}
    void lock() {db.queryForList("SELECT user_id FROM user_account WHERE role='SUPER_ADMIN' ORDER BY user_id LIMIT 1 FOR UPDATE");}
    Map<String,Object> one(String sql,Object... args) {var rows=db.queryForList(sql,args);check(!rows.isEmpty(),"记录不存在");return rows.getFirst();}
    long count(String sql,Object... args) {return db.queryForObject(sql,Long.class,args);}
    long insert(String sql,Object... args) {
        var key=new GeneratedKeyHolder();db.update(c->{var p=c.prepareStatement(sql,Statement.RETURN_GENERATED_KEYS);for(int i=0;i<args.length;i++)p.setObject(i+1,args[i]);return p;},key);return Objects.requireNonNull(key.getKey()).longValue();
    }
    LocalDateTime dt(Map<String,Object> row,String key) {Object v=row.get(key);return v instanceof Timestamp t?t.toLocalDateTime():(LocalDateTime)v;}
    LocalDate ld(Map<String,Object> row,String key) {Object v=row.get(key);return v instanceof java.sql.Date d?d.toLocalDate():(LocalDate)v;}
    long resident() {return number(one("SELECT resident_id FROM resident WHERE user_id=?",actor()),"resident_id");}
    String request(Map<String,Object> m) {return text(m,"request_key",80);}
    String uuid(String prefix) {return prefix+UUID.randomUUID().toString().replace("-","");}
    void futureOrNow(LocalDateTime t) {check(!t.isAfter(now()),"实际发生时间不能在未来");}

    public Map<String,Object> login(Map<String,Object> m) {
        String username=text(m,"username",50),password=text(m,"password",100);
        var rows=db.queryForList("SELECT * FROM user_account WHERE username=?",username);
        String hash=rows.isEmpty()?"$2a$10$P794GrCoyBB3j2vNbdjRv.lkyE4q1fG03CpMyKZdj1WOZmjAB5WPy":rows.getFirst().get("password_hash").toString();
        boolean valid=encoder.matches(password,hash);
        if(rows.isEmpty()) throw BusinessException.unauthorized("用户不存在");
        var a=rows.getFirst();
        if(number(a,"enabled")!=1) throw BusinessException.unauthorized("账号已停用，请联系管理员");
        if(!valid) throw BusinessException.unauthorized("密码错误");
        Role role=Role.valueOf(a.get("role").toString());
        return Map.of("token",jwt.generateToken(number(a,"user_id"),role,number(a,"token_version")),"role",role.name(),"username",username,"realName",a.get("display_name"));
    }
    public Map<String,Object> me() {return one("SELECT user_id,username,display_name,role,enabled FROM user_account WHERE user_id=?",actor());}
    String password(Map<String,Object> m) {String p=text(m,"password",72);check(p.getBytes(java.nio.charset.StandardCharsets.UTF_8).length<=72&&p.length()>=10,"密码至少10位，UTF-8长度不超过72字节");return p;}
    @Transactional public Map<String,Object> register(Map<String,Object> m) {
        lock();String username=text(m,"username",50);String password=password(m);String name=text(m,"name",80);
        long id=insert("INSERT INTO user_account(username,password_hash,display_name,role) VALUES(?,?,?,'RESIDENT')",username,encoder.encode(password),name);
        profileWrite(id,m,false);return Map.of("user_id",id);
    }
    @Transactional public Map<String,Object> account(Map<String,Object> m) {
        role(Role.SUPER_ADMIN);lock();Role r=Role.valueOf(text(m,"role",20));check(INTERNAL.contains(r),"仅允许创建排班、采购或护士信息管理员；护士账号由护士信息管理员注册，不能创建超级管理员");
        long id=insert("INSERT INTO user_account(username,password_hash,display_name,role) VALUES(?,?,?,?)",text(m,"username",50),encoder.encode(password(m)),text(m,"display_name",80),r.name());return Map.of("user_id",id);
    }
    public List<Map<String,Object>> accounts() {role(Role.SUPER_ADMIN);return db.queryForList("SELECT user_id,username,display_name,role,enabled,created_at FROM user_account ORDER BY user_id");}
    @Transactional public void accountEnabled(long id,Map<String,Object> m) {
        role(Role.SUPER_ADMIN);lock();var a=one("SELECT * FROM user_account WHERE user_id=? FOR UPDATE",id);
        check(!"SUPER_ADMIN".equals(a.get("role")),"超级管理员为系统唯一账号，不允许启用或禁用");
        check(!"NURSE".equals(a.get("role")),"护士账号请由护士信息管理员在护士管理页启停");
        int enabled=Boolean.TRUE.equals(m.get("enabled"))?1:0;
        db.update("UPDATE user_account SET enabled=?,token_version=token_version+1 WHERE user_id=?",enabled,id);
    }
    @Transactional public void changePassword(Map<String,Object> m) {
        lock();var a=one("SELECT password_hash FROM user_account WHERE user_id=? FOR UPDATE",actor());
        check(encoder.matches(text(m,"old_password",100),a.get("password_hash").toString()),"原密码不正确");
        db.update("UPDATE user_account SET password_hash=?,token_version=token_version+1 WHERE user_id=?",encoder.encode(password(m)),actor());
    }
    public Map<String,Object> profile() {role(Role.RESIDENT);return one("SELECT resident_id,name,birth_date,phone,document_type,'已保护保存' document_mask FROM resident WHERE user_id=?",actor());}
    @Transactional public void profile(Map<String,Object> m) {role(Role.RESIDENT);lock();profileWrite(actor(),m,true);}
    void profileWrite(long user,Map<String,Object> m,boolean update) {
        String name=text(m,"name",80),phone=text(m,"phone",30);LocalDate birth=date(m,"birth_date");check(!birth.isAfter(today()),"出生日期不能在未来");
        String type=text(m,"document_type",20),document=optional(m,"document_no",80).toUpperCase(Locale.ROOT).replace(" ","");
        if(update&&document.isBlank()) {
            var original=one("SELECT document_type,birth_date FROM resident WHERE user_id=?",user);
            check(type.equals(original.get("document_type")),"变更证件类型时必须填写证件号");
            check(birth.equals(ld(original,"birth_date")),"修改出生日期时须重新核实证件号码");
            db.update("UPDATE resident SET name=?,birth_date=?,phone=? WHERE user_id=?",name,birth,phone,user);
        } else {
            check(Set.of("ID_CARD","PASSPORT","OTHER").contains(type),"证件类型无效");check(document.length()>=6,"证件号码格式无效");
            if("ID_CARD".equals(type)) validateId(document,birth);
            String digest=settings.digest(type,document),cipher=settings.encrypt(document);
            if(update) {
                var old=one("SELECT identity_digest FROM resident WHERE user_id=?",user);
                check(old.get("identity_digest").equals(digest)||count("SELECT COUNT(*) FROM appointment a JOIN resident r ON r.resident_id=a.resident_id WHERE r.user_id=?",user)==0,"已有预约历史的身份不可自助变更");
                db.update("UPDATE resident SET name=?,birth_date=?,phone=?,document_type=?,document_cipher=?,identity_digest=? WHERE user_id=?",name,birth,phone,type,cipher,digest,user);
            } else insert("INSERT INTO resident(user_id,name,birth_date,phone,document_type,document_cipher,identity_digest) VALUES(?,?,?,?,?,?,?)",user,name,birth,phone,type,cipher,digest);
        }
        db.update("UPDATE user_account SET display_name=? WHERE user_id=?",name,user);
    }
    void validateId(String document,LocalDate birth) {
        check(document.matches("[0-9]{17}[0-9X]"),"身份证号格式无效");
        check(LocalDate.parse(document.substring(6,14),java.time.format.DateTimeFormatter.BASIC_ISO_DATE).equals(birth),"出生日期与证件不一致");
        int[] w={7,9,10,5,8,4,2,1,6,3,7,9,10,5,8,4,2};String code="10X98765432";int sum=0;
        for(int i=0;i<17;i++)sum+=(document.charAt(i)-'0')*w[i];check(code.charAt(sum%11)==document.charAt(17),"身份证校验码无效");
    }

    public List<Map<String,Object>> vaccines() {role(Role.SUPER_ADMIN,Role.SCHEDULER,Role.PURCHASER);return db.queryForList("SELECT * FROM vaccine ORDER BY vaccine_id");}
    private static final String STAFF="SELECT s.*,u.username,u.enabled account_enabled FROM staff s LEFT JOIN user_account u ON u.user_id=s.user_id";
    public List<Map<String,Object>> staff() {
        role(Role.SUPER_ADMIN,Role.SCHEDULER,Role.STAFF_MANAGER,Role.NURSE);
        return UserContext.role()==Role.NURSE?db.queryForList(STAFF+" WHERE s.user_id=?",actor()):db.queryForList(STAFF+" ORDER BY s.staff_id");
    }
    long nurse() {role(Role.NURSE);return number(one("SELECT staff_id FROM staff WHERE user_id=? AND enabled=1",actor()),"staff_id");}
    public Map<String,Object> nurseProfile() {long id=nurse();return one(STAFF+" WHERE s.staff_id=?",id);}
    void assignedNurse(Map<String,Object> appointment) {
        long staff=nurse();
        if(count("SELECT COUNT(*) FROM shift WHERE shift_id=? AND staff_id=?",appointment.get("shift_id"),staff)!=1)throw BusinessException.forbidden("只能处理本人负责班次的预约");
    }
    void availableNurse(long staff) {check(count("SELECT COUNT(*) FROM staff s JOIN user_account u ON u.user_id=s.user_id WHERE s.staff_id=? AND s.enabled=1 AND u.enabled=1 AND u.role='NURSE'",staff)==1,"请先由护士信息管理员为该人员注册并启用护士账号");}
    @Transactional public Map<String,Object> vaccine(Map<String,Object> m) {
        role(Role.SUPER_ADMIN);lock();return Map.of("vaccine_id",insert("INSERT INTO vaccine(name,specification) VALUES(?,?)",text(m,"name",100),text(m,"specification",100)));
    }
    @Transactional public Map<String,Object> staff(Map<String,Object> m) {
        role(Role.STAFF_MANAGER);lock();String name=text(m,"name",80),phone=nursePhone(m);
        long user=insert("INSERT INTO user_account(username,password_hash,display_name,role) VALUES(?,?,?,'NURSE')",text(m,"username",50),encoder.encode(password(m)),name);
        long staff=insert("INSERT INTO staff(name,qualification_ref,training_ref,phone,user_id) VALUES(?,?,?,?,?)",name,text(m,"qualification_ref",500),text(m,"training_ref",500),phone,user);
        return Map.of("staff_id",staff,"user_id",user);
    }
    String nursePhone(Map<String,Object> m) {String phone=text(m,"phone",30);check(phone.matches("1[3-9][0-9]{9}"),"护士联系电话须为11位有效手机号");return phone;}
    @Transactional public void staffUpdate(long id,Map<String,Object> m) {
        role(Role.STAFF_MANAGER);lock();var s=one("SELECT * FROM staff WHERE staff_id=? FOR UPDATE",id);
        String name=text(m,"name",80);db.update("UPDATE staff SET name=?,qualification_ref=?,training_ref=?,phone=? WHERE staff_id=?",name,text(m,"qualification_ref",500),text(m,"training_ref",500),nursePhone(m),id);
        if(s.get("user_id")!=null)db.update("UPDATE user_account SET display_name=? WHERE user_id=?",name,s.get("user_id"));
    }
    @Transactional public Map<String,Object> nurseAccount(long id,Map<String,Object> m) {
        role(Role.STAFF_MANAGER);lock();var s=one("SELECT * FROM staff WHERE staff_id=? FOR UPDATE",id);check(s.get("user_id")==null,"此护士已绑定账号，不可重复注册");
        String phone=nursePhone(m);
        long user=insert("INSERT INTO user_account(username,password_hash,display_name,role,enabled) VALUES(?,?,?,'NURSE',?)",text(m,"username",50),encoder.encode(password(m)),s.get("name"),s.get("enabled"));
        db.update("UPDATE staff SET user_id=?,phone=? WHERE staff_id=?",user,phone,id);return Map.of("staff_id",id,"user_id",user);
    }
    @Transactional public void resourceEnabled(String table,long id,Map<String,Object> m) {
        check(Set.of("vaccine","staff").contains(table),"资源无效");role("staff".equals(table)?Role.STAFF_MANAGER:Role.SUPER_ADMIN);lock();
        if("staff".equals(table)) {
            var s=one("SELECT * FROM staff WHERE staff_id=? FOR UPDATE",id);
            check(!Boolean.TRUE.equals(m.get("enabled"))||s.get("user_id")!=null,"请先注册护士账号再启用");
            if(s.get("user_id")!=null)db.update("UPDATE user_account SET enabled=?,token_version=token_version+1 WHERE user_id=?",Boolean.TRUE.equals(m.get("enabled"))?1:0,s.get("user_id"));
        }
        check(db.update("UPDATE "+table+" SET enabled=? WHERE "+table+"_id=?",Boolean.TRUE.equals(m.get("enabled"))?1:0,id)==1,"记录不存在");
    }
    public List<Map<String,Object>> batches() {
        role(Role.SUPER_ADMIN,Role.SCHEDULER,Role.PURCHASER);
        return db.queryForList("SELECT b.*,v.name vaccine_name,CASE WHEN b.expiry_date<=? THEN 0 ELSE b.physical_quantity-b.reserved_quantity END available_quantity FROM vaccine_batch b JOIN vaccine v ON v.vaccine_id=b.vaccine_id ORDER BY b.expiry_date,b.batch_id",today());
    }
    @Transactional public Map<String,Object> receipt(Map<String,Object> m) {
        role(Role.PURCHASER);lock();String voucher=text(m,"voucher_line",120);
        var old=db.queryForList("SELECT receipt_id FROM stock_receipt WHERE voucher_line=?",voucher);if(!old.isEmpty())return old.getFirst();
        long vaccine=id(m,"vaccine_id");check(number(one("SELECT enabled FROM vaccine WHERE vaccine_id=?",vaccine),"enabled")==1,"疫苗已停用");
        String manufacturer=text(m,"manufacturer",100),holder=text(m,"license_holder",100),batch=text(m,"batch_no",80),category=text(m,"service_category",20);
        check(Set.of("PROGRAM","NON_PROGRAM").contains(category),"服务类别无效");
        LocalDate expiry=date(m,"expiry_date");check(expiry.isAfter(today()),"不能入库已失效批次");int qty=positive(m,"quantity");
        String mode=text(m,"mode",20);check(Set.of("PURCHASE","ALLOCATION").contains(mode),"入库方式无效");
        BigDecimal unit=decimal(m,"unit_price",4),other=decimal(m,"other_amount",2);String otherBasis=optional(m,"other_basis",500);
        if("PURCHASE".equals(mode))check(unit.signum()>0,"有偿采购必须填写已核实的正数单价");
        else check(unit.signum()==0,"免费调拨的疫苗单价应为0");
        check(other.signum()==0||!otherBasis.isBlank(),"其他应付费用须有依据");
        var rows=db.queryForList("SELECT * FROM vaccine_batch WHERE vaccine_id=? AND manufacturer=? AND batch_no=? AND service_category=? FOR UPDATE",vaccine,manufacturer,batch,category);
        long batchId;
        if(rows.isEmpty()) batchId=insert("INSERT INTO vaccine_batch(vaccine_id,manufacturer,license_holder,batch_no,expiry_date,service_category) VALUES(?,?,?,?,?,?)",vaccine,manufacturer,holder,batch,expiry,category);
        else {var b=rows.getFirst();check(ld(b,"expiry_date").equals(expiry)&&holder.equals(b.get("license_holder")),"同一批次效期或上市许可持有人不一致");batchId=number(b,"batch_id");}
        LocalDateTime received=time(m,"received_at");futureOrNow(received);check(received.toLocalDate().isBefore(expiry),"到货时间必须早于失效日期");
        BigDecimal vaccineAmount=money(unit.multiply(BigDecimal.valueOf(qty))),payable=money(vaccineAmount.add(other));
        long receiptId=insert("INSERT INTO stock_receipt(batch_id,voucher_line,mode,quantity,packaging,unit_price,vaccine_amount,other_amount,other_basis,payable,source_cdc,distributor,acceptance_ref,temperature_ref,settlement_ref,received_at,actor_id) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",batchId,voucher,mode,qty,text(m,"packaging",500),unit,vaccineAmount,other,otherBasis,payable,text(m,"source_cdc",150),text(m,"distributor",150),text(m,"acceptance_ref",500),text(m,"temperature_ref",500),text(m,"settlement_ref",200),received,actor());
        check(db.update("UPDATE vaccine_batch SET physical_quantity=physical_quantity+?,version=version+1 WHERE batch_id=? AND physical_quantity<=?",qty,batchId,Integer.MAX_VALUE-qty)==1,"库存数量超过上限");
        insert("INSERT INTO inventory_transaction(batch_id,type,quantity,receipt_id,actor_id,occurred_at) VALUES(?,'RECEIPT',?,?,?,?)",batchId,qty,receiptId,actor(),received);
        return Map.of("receipt_id",receiptId,"batch_id",batchId,"payable",payable);
    }
    public List<Map<String,Object>> receipts() {role(Role.PURCHASER,Role.SUPER_ADMIN);return db.queryForList("SELECT r.*,b.batch_no,v.name vaccine_name,COALESCE(m.amount,0) paid,m.voucher payment_voucher,m.occurred_at paid_at FROM stock_receipt r JOIN vaccine_batch b ON b.batch_id=r.batch_id JOIN vaccine v ON v.vaccine_id=b.vaccine_id LEFT JOIN money_transaction m ON m.receipt_id=r.receipt_id ORDER BY r.receipt_id DESC");}
    @Transactional public void price(long batchId,Map<String,Object> m) {
        role(Role.SUPER_ADMIN);lock();var b=one("SELECT * FROM vaccine_batch WHERE batch_id=? FOR UPDATE",batchId);
        BigDecimal vf=decimal(m,"vaccine_fee",2),sf=decimal(m,"service_fee",2);
        check(!"PROGRAM".equals(b.get("service_category"))||(vf.signum()==0&&sf.signum()==0),"免疫规划疫苗费和服务费必须为0");money(vf.add(sf));
        LocalDate from=date(m,"price_valid_from"),to=date(m,"price_valid_to");check(!to.isBefore(from),"收费有效期无效");
        db.update("UPDATE vaccine_batch SET vaccine_fee=?,service_fee=?,price_basis=?,price_region=?,price_valid_from=?,price_valid_to=?,price_verified_by=?,version=version+1 WHERE batch_id=?",vf,sf,text(m,"price_basis",500),text(m,"price_region",100),from,to,actor(),batchId);
    }
    void validPrice(Map<String,Object> row,LocalDate serviceDate) {
        check(row.get("vaccine_fee")!=null&&row.get("service_fee")!=null&&row.get("price_basis")!=null,"尚未核实收费或免费依据");
        check(!today().isBefore(ld(row,"price_valid_from"))&&!today().isAfter(ld(row,"price_valid_to"))&&!serviceDate.isBefore(ld(row,"price_valid_from"))&&!serviceDate.isAfter(ld(row,"price_valid_to")),"收费依据未生效或已过期");
    }
    void draftCapacity(long batch,int capacity){var b=one("SELECT * FROM vaccine_batch WHERE batch_id=?",batch);check(today().isBefore(ld(b,"expiry_date"))&&capacity<=number(b,"physical_quantity")-number(b,"reserved_quantity"),"预约容量超过批次当前可用库存");}
    @Transactional public Map<String,Object> draft(Map<String,Object> m) {
        role(Role.SCHEDULER);lock();long staff=id(m,"staff_id"),batch=id(m,"batch_id");LocalDateTime start=time(m,"starts_at"),end=time(m,"ends_at");
        check(start.isAfter(now())&&end.isAfter(start)&&start.toLocalDate().equals(end.toLocalDate()),"班次必须为未来同一天的连续时段");
        int capacity=positive(m,"capacity");rooms.requireConfigured(id(m,"room_id"),capacity);availableNurse(staff);draftCapacity(batch,capacity);
        return Map.of("shift_id",insert("INSERT INTO shift(staff_id,batch_id,starts_at,ends_at,capacity,created_by,room_id) VALUES(?,?,?,?,?,?,?)",staff,batch,start,end,capacity,actor(),id(m,"room_id")));
    }
    @Transactional public void deleteDraft(long id) {role(Role.SCHEDULER);lock();check(db.update("DELETE FROM shift WHERE shift_id=? AND status='DRAFT'",id)==1,"仅草稿可删除");}
    @Transactional public void updateDraft(long id,Map<String,Object> m) {
        role(Role.SCHEDULER);lock();var s=one("SELECT * FROM shift WHERE shift_id=? FOR UPDATE",id);check("DRAFT".equals(s.get("status")),"已发布班次不可直接编辑");
        long staff=id(m,"staff_id"),batch=id(m,"batch_id");LocalDateTime start=time(m,"starts_at"),end=time(m,"ends_at");
        check(start.isAfter(now())&&end.isAfter(start)&&start.toLocalDate().equals(end.toLocalDate()),"班次必须为未来同一天的连续时段");
        availableNurse(staff);rooms.requireConfigured(id(m,"room_id"),positive(m,"capacity"));draftCapacity(batch,positive(m,"capacity"));
        db.update("UPDATE shift SET staff_id=?,batch_id=?,starts_at=?,ends_at=?,capacity=?,room_id=?,version=version+1 WHERE shift_id=?",staff,batch,start,end,positive(m,"capacity"),id(m,"room_id"),id);
    }
    @Transactional public Map<String,Object> publish(long id) {
        role(Role.SCHEDULER);lock();var s=one("SELECT * FROM shift WHERE shift_id=? FOR UPDATE",id);
        if("PUBLISHED".equals(s.get("status")))return s;
        check("DRAFT".equals(s.get("status")),"仅草稿可发布");check(dt(s,"starts_at").isAfter(now()),"班次已开始");
        availableNurse(number(s,"staff_id"));
        var b=one("SELECT b.* FROM vaccine_batch b JOIN vaccine v ON v.vaccine_id=b.vaccine_id WHERE b.batch_id=? AND v.enabled=1 FOR UPDATE",s.get("batch_id"));
        check(dt(s,"starts_at").toLocalDate().isBefore(ld(b,"expiry_date")),"批次不能覆盖服务日期");validPrice(b,dt(s,"starts_at").toLocalDate());
        var room=rooms.requireConfigured(number(s,"room_id"),((Number)s.get("capacity")).intValue());
        rooms.conflicts(id,number(s,"room_id"),number(s,"staff_id"),dt(s,"starts_at"),dt(s,"ends_at"));
        int capacity=((Number)s.get("capacity")).intValue();
        check(db.update("UPDATE vaccine_batch SET reserved_quantity=reserved_quantity+?,version=version+1 WHERE batch_id=? AND physical_quantity-reserved_quantity>=?",capacity,s.get("batch_id"),capacity)==1,"批次可用库存不足");
        db.update("UPDATE shift SET status='PUBLISHED',service_category=?,vaccine_fee=?,service_fee=?,price_basis=?,price_region=?,price_valid_from=?,price_valid_to=?,room_code_snapshot=?,room_name_snapshot=?,room_location_snapshot=?,room_capacity_snapshot=?,version=version+1 WHERE shift_id=?",b.get("service_category"),b.get("vaccine_fee"),b.get("service_fee"),b.get("price_basis"),b.get("price_region"),b.get("price_valid_from"),b.get("price_valid_to"),room.get("code"),room.get("name"),room.get("location"),room.get("max_shift_capacity"),id);
        return one("SELECT * FROM shift WHERE shift_id=?",id);
    }
    public List<Map<String,Object>> shifts(){return shifts(Map.of());}
    public List<Map<String,Object>> shifts(Map<String,Object> m) {
        role(Role.RESIDENT,Role.SCHEDULER,Role.SUPER_ADMIN,Role.NURSE);expiry.sweep();
        boolean resident=UserContext.role()==Role.RESIDENT;var args=new ArrayList<Object>();
        var sql=new StringBuilder("SELECT s.*,b.vaccine_id,v.name vaccine_name,v.specification,b.manufacturer,b.batch_no,b.expiry_date,f.name staff_name,COALESCE(s.room_code_snapshot,rm.code) room_code,COALESCE(s.room_name_snapshot,rm.name) room_name,COALESCE(s.room_location_snapshot,rm.location) room_location,s.capacity-(SELECT COUNT(*) FROM appointment a WHERE a.shift_id=s.shift_id AND a.status NOT IN ('RESIDENT_CANCELLED','INSTITUTION_CANCELLED','PAYMENT_EXPIRED')) remaining FROM shift s JOIN vaccine_batch b ON b.batch_id=s.batch_id JOIN vaccine v ON v.vaccine_id=b.vaccine_id JOIN staff f ON f.staff_id=s.staff_id JOIN vaccination_room rm ON rm.room_id=s.room_id WHERE 1=1");
        if(resident){sql.append(" AND s.status='PUBLISHED' AND s.starts_at>? AND b.expiry_date>DATE(s.starts_at) AND b.expiry_date>? AND v.enabled=1 AND f.enabled=1 AND rm.enabled=1 AND EXISTS(SELECT 1 FROM user_account u WHERE u.user_id=f.user_id AND u.enabled=1 AND u.role='NURSE') AND s.price_valid_from<=? AND s.price_valid_to>=? AND DATE(s.starts_at) BETWEEN s.price_valid_from AND s.price_valid_to");args.add(now());args.add(today());args.add(today());args.add(today());}
        if(UserContext.role()==Role.NURSE){sql.append(" AND s.staff_id=?");args.add(nurse());}
        queryFilters(m,sql,args,false);sql.append(" ORDER BY s.starts_at DESC,s.shift_id");
        var rows=db.queryForList(sql.toString(),args.toArray());if(!resident)return rows;
        var safe=new ArrayList<Map<String,Object>>();
        for(var row:rows){var out=new LinkedHashMap<String,Object>();for(String key:List.of("shift_id","vaccine_id","vaccine_name","specification","manufacturer","batch_no","expiry_date","staff_name","room_id","room_code","room_name","room_location","starts_at","ends_at","capacity","remaining","status","service_category","vaccine_fee","service_fee","price_basis","price_region"))out.put(key,row.get(key));safe.add(out);}return safe;
    }
    void queryFilters(Map<String,Object> m,StringBuilder sql,List<Object> args,boolean appointments){
        for(var filter:Map.of("vaccine_id","b.vaccine_id","room_id","s.room_id").entrySet())if(!optional(m,filter.getKey(),30).isBlank()){sql.append(" AND ").append(filter.getValue()).append("=?");args.add(id(m,filter.getKey()));}
        String q=optional(m,"q",100);if(!q.isBlank()){sql.append(" AND (v.name LIKE ? OR v.specification LIKE ?)");args.add("%"+q+"%");args.add("%"+q+"%");}
        String category=optional(m,"service_category",20);if(!category.isBlank()){check(Set.of("PROGRAM","NON_PROGRAM").contains(category),"服务类别无效");sql.append(" AND s.service_category=?");args.add(category);}
        String from=optional(m,"from",10),to=optional(m,"to",10);LocalDate first=from.isBlank()?null:date(m,"from"),last=to.isBlank()?null:date(m,"to");if(first!=null&&last!=null)check(!last.isBefore(first),"日期范围无效");
        if(first!=null){sql.append(" AND DATE(s.starts_at)>=?");args.add(first);}if(last!=null){sql.append(" AND DATE(s.starts_at)<=?");args.add(last);}
        String status=optional(m,"status",30);if(!status.isBlank()){check((appointments?Set.of("BOOKED","COMPLETED","RESIDENT_CANCELLED","INSTITUTION_CANCELLED","NOT_VACCINATED","NO_SHOW","PAYMENT_EXPIRED"):Set.of("DRAFT","PUBLISHED","CANCELLED","ENDED")).contains(status),"状态无效");sql.append(appointments?" AND a.status=?":" AND s.status=?");args.add(status);}
    }
    public Map<String,Object> book(Map<String,Object> m) {
        role(Role.RESIDENT);expiry.sweep();return new TransactionTemplate(transactions).execute(status->bookLocked(m));
    }
    private Map<String,Object> bookLocked(Map<String,Object> m) {
        role(Role.RESIDENT);lock();long resident=resident(),shift=id(m,"shift_id");String request=request(m);
        one("SELECT resident_id FROM resident WHERE resident_id=? FOR UPDATE",resident);
        var existing=db.queryForList("SELECT * FROM appointment WHERE request_key=?",request);
        if(!existing.isEmpty()) {var a=existing.getFirst();check(number(a,"resident_id")==resident&&number(a,"shift_id")==shift,"请求号与原预约不一致");expiry.expireLocked(number(a,"appointment_id"),now());return one("SELECT * FROM appointment WHERE appointment_id=?",a.get("appointment_id"));}
        check(Boolean.TRUE.equals(m.get("accept_payment_policy"))&&SimulatedPaymentService.POLICY.equals(m.get("payment_policy")),"请先阅读并确认20%模拟预付款及取消/爽约规则");
        var s=one("SELECT * FROM shift WHERE shift_id=? FOR UPDATE",shift);check("PUBLISHED".equals(s.get("status"))&&dt(s,"starts_at").isAfter(now()),"班次不可预约或已经开始");
        expiry.expireShiftLocked(shift,now());
        var b=one("SELECT b.* FROM vaccine_batch b JOIN vaccine v ON v.vaccine_id=b.vaccine_id WHERE b.batch_id=? AND v.enabled=1",s.get("batch_id"));
        availableNurse(number(s,"staff_id"));
        check(today().isBefore(ld(b,"expiry_date"))&&dt(s,"starts_at").toLocalDate().isBefore(ld(b,"expiry_date")),"批次已失效");
        validPrice(s,dt(s,"starts_at").toLocalDate());
        check(count("SELECT COUNT(*) FROM appointment a JOIN shift s ON s.shift_id=a.shift_id WHERE a.resident_id=? AND DATE(s.starts_at)=? AND a.status NOT IN ('RESIDENT_CANCELLED','INSTITUTION_CANCELLED','PAYMENT_EXPIRED')",resident,dt(s,"starts_at").toLocalDate())==0,"同一天已有未取消的预约记录");
        check(count("SELECT COUNT(*) FROM appointment WHERE shift_id=? AND status NOT IN ('RESIDENT_CANCELLED','INSTITUTION_CANCELLED','PAYMENT_EXPIRED')",shift)<number(s,"capacity"),"班次名额已满");
        long id=insert("INSERT INTO appointment(appointment_no,resident_id,shift_id,request_key) VALUES(?,?,?,?)",uuid("A"),resident,shift,request);
        rooms.requireOpen(number(s,"room_id"));
        simulated.createCharge(id,s,actor());expiry.assignDeadline(id,dt(s,"starts_at"));
        return one("SELECT * FROM appointment WHERE appointment_id=?",id);
    }
    public Map<String,Object> prepay(long id,Map<String,Object> m) {
        role(Role.RESIDENT);long residentId=resident();
        return expiry.pay(id,residentId,at->{
            var a=lockedAppointment(id);var s=one("SELECT * FROM shift WHERE shift_id=?",a.get("shift_id"));
            check("PUBLISHED".equals(s.get("status"))&&dt(s,"starts_at").isAfter(at),"班次已开始或关闭，不能支付预付款");
            paymentResources(s);validPrice(s,dt(s,"starts_at").toLocalDate());return simulated.payDeposit(a,actor(),request(m));
        });
    }
    @Transactional public Map<String,Object> simulateBalance(long id,Map<String,Object> m) {
        role(Role.RESIDENT,Role.SCHEDULER);lock();var a=lockedAppointment(id);
        if(UserContext.role()==Role.RESIDENT)check(number(a,"resident_id")==resident(),"只能支付本人预约");
        var s=activeClinical(a);paymentResources(s);return simulated.payBalance(a,actor(),request(m));
    }
    void paymentResources(Map<String,Object> shift) {
        rooms.requireOpen(number(shift,"room_id"));
        availableNurse(number(shift,"staff_id"));
        var b=one("SELECT b.* FROM vaccine_batch b JOIN vaccine v ON v.vaccine_id=b.vaccine_id WHERE b.batch_id=? AND v.enabled=1",shift.get("batch_id"));
        check(today().isBefore(ld(b,"expiry_date"))&&dt(shift,"starts_at").toLocalDate().isBefore(ld(b,"expiry_date")),"批次已失效或不能覆盖服务日期");
    }
    public Map<String,Object> cancellationQuote(long id) {
        role(Role.RESIDENT);expiry.sweep();return new TransactionTemplate(transactions).execute(status->quoteLocked(id));
    }
    private Map<String,Object> quoteLocked(long id) {
        role(Role.RESIDENT);lock();var a=lockedAppointment(id);check(number(a,"resident_id")==resident(),"只能查询本人预约");
        expiry.expireLocked(id,now());a=lockedAppointment(id);var s=one("SELECT * FROM shift WHERE shift_id=?",a.get("shift_id"));return simulated.quote(a,dt(s,"starts_at"),now());
    }
    Map<String,Object> lockedAppointment(long id) {
        var a=one("SELECT * FROM appointment WHERE appointment_id=? FOR UPDATE",id);
        one("SELECT * FROM shift WHERE shift_id=? FOR UPDATE",a.get("shift_id"));return a;
    }
    public void cancel(long id,Map<String,Object> m) {
        role(Role.RESIDENT);expiry.sweep();new TransactionTemplate(transactions).executeWithoutResult(status->cancelLocked(id,m));
    }
    private void cancelLocked(long id,Map<String,Object> m) {
        role(Role.RESIDENT);lock();var a=lockedAppointment(id);check(number(a,"resident_id")==resident(),"只能取消本人预约");
        if(expiry.expireLocked(id,now()))return;
        if("RESIDENT_CANCELLED".equals(a.get("status")))return;
        check("BOOKED".equals(a.get("status")),"仅已预约记录可取消");
        var s=one("SELECT * FROM shift WHERE shift_id=?",a.get("shift_id"));check(dt(s,"starts_at").isAfter(now()),"开始后不能自助取消");
        LocalDateTime at=now();var charge=simulated.charge(id);
        if(charge!=null&&SimulatedPaymentService.prepaid(charge))check(decimal(m,"expected_retained",2).compareTo(simulated.retained(charge,"RESIDENT_CANCELLED",dt(s,"starts_at"),at))==0,"取消费用已变化，请重新确认取消结果");
        terminal(a,"RESIDENT_CANCELLED",text(m,"reason",500),at);
    }
    void terminal(Map<String,Object> a,String status,String reason) {
        terminal(a,status,reason,now());
    }
    void terminal(Map<String,Object> a,String status,String reason,LocalDateTime at) {
        var c=simulated.charge(number(a,"appointment_id"));
        if(c!=null&&SimulatedPaymentService.prepaid(c)) {
            var s=one("SELECT * FROM shift WHERE shift_id=?",a.get("shift_id"));simulated.settle(a,c,status,reason,dt(s,"starts_at"),at,actor());
        }
        db.update("UPDATE appointment SET status=?,cancel_reason=?,result_at=?,operator_id=?,termination_source='USER' WHERE appointment_id=?",status,reason,at,actor(),a.get("appointment_id"));
        if(c!=null&&SimulatedPaymentService.prepaid(c))return;
        db.update("UPDATE charge_order SET status=CASE WHEN status='PAID' THEN 'REFUND_PENDING' ELSE 'VOID' END,refund_reason=?,updated_by=?,updated_at=? WHERE appointment_id=? AND status IN ('PAID','PENDING','FREE')",reason,actor(),now(),a.get("appointment_id"));
    }
    public List<Map<String,Object>> appointments(){return appointments(Map.of());}
    public List<Map<String,Object>> appointments(Map<String,Object> m) {
        role(Role.RESIDENT,Role.SCHEDULER,Role.SUPER_ADMIN,Role.NURSE);expiry.sweep();var sql=new StringBuilder(APPOINTMENTS+" WHERE 1=1");var args=new ArrayList<Object>();
        if(UserContext.role()==Role.NURSE){sql.append(" AND s.staff_id=?");args.add(nurse());}
        if(UserContext.role()==Role.RESIDENT){sql.append(" AND r.user_id=?");args.add(actor());}
        queryFilters(m,sql,args,true);sql.append(" ORDER BY a.appointment_id DESC");return db.queryForList(sql.toString(),args.toArray());
    }
    @Transactional public void precheck(long id,Map<String,Object> m) {
        role(Role.SCHEDULER,Role.NURSE);lock();var a=lockedAppointment(id);activeClinical(a);
        if(UserContext.role()==Role.NURSE)assignedNurse(a);
        var payment=simulated.charge(id);
        if(payment!=null&&SimulatedPaymentService.prepaid(payment))check(Set.of("PREPAID","PAID","FREE").contains(payment.get("status")),"请先完成模拟预付款");
        check(a.get("precheck_result")==null,"核查结果已经登记，不可覆盖");
        long professional=id(m,"professional_id");one("SELECT staff_id FROM staff WHERE staff_id=? AND enabled=1",professional);
        if(UserContext.role()==Role.NURSE)check(professional==nurse(),"护士只能以本人身份登记核查");
        String result=text(m,"result",20);check(Set.of("PASS","FAIL").contains(result),"核查结果无效");
        String consent="PASS".equals(result)?text(m,"consent_ref",500):optional(m,"consent_ref",500);
        db.update("UPDATE appointment SET precheck_result=?,precheck_at=?,professional_id=?,consent_ref=?,precheck_ref=?,operator_id=? WHERE appointment_id=?",result,now(),professional,consent,text(m,"precheck_ref",500),actor(),id);
        if("FAIL".equals(result))terminal(a,"NOT_VACCINATED",text(m,"reason",500));
    }
    Map<String,Object> activeClinical(Map<String,Object> a) {
        check(a.get("payment_deadline")==null||now().isBefore(dt(a,"payment_deadline"))||count("SELECT COUNT(*) FROM charge_order WHERE appointment_id=? AND payment_policy=? AND status='PREPAY_PENDING'",a.get("appointment_id"),SimulatedPaymentService.POLICY)==0,"预付款已超时，不能登记现场服务，请刷新预约状态");
        check("BOOKED".equals(a.get("status")),"预约已为终态");var s=one("SELECT * FROM shift WHERE shift_id=?",a.get("shift_id"));rooms.requireOpen(number(s,"room_id"));
        check("PUBLISHED".equals(s.get("status"))&&!now().isBefore(dt(s,"starts_at")),"尚未开始或班次已关闭");return s;
    }
    @Transactional public Map<String,Object> charge(long id) {
        role(Role.SCHEDULER);lock();var a=lockedAppointment(id);var s=activeClinical(a);
        var old=db.queryForList("SELECT * FROM charge_order WHERE appointment_id=?",id);if(!old.isEmpty())return old.getFirst();
        check("PASS".equals(a.get("precheck_result")),"专业核查与告知尚未通过");validPrice(s,dt(s,"starts_at").toLocalDate());
        BigDecimal total=money(amount(s,"vaccine_fee").add(amount(s,"service_fee")));
        long charge=insert("INSERT INTO charge_order(appointment_id,charge_no,service_category,vaccine_fee,service_fee,receivable,price_basis,status,created_by,updated_by,updated_at,created_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?)",id,uuid("C"),s.get("service_category"),s.get("vaccine_fee"),s.get("service_fee"),total,s.get("price_basis"),total.signum()==0?"FREE":"PENDING",actor(),actor(),now(),now());
        return one("SELECT * FROM charge_order WHERE charge_id=?",charge);
    }
    @Transactional public void notVaccinated(long id,Map<String,Object> m) {role(Role.SCHEDULER,Role.NURSE);lock();var a=lockedAppointment(id);if(UserContext.role()==Role.NURSE)assignedNurse(a);activeClinical(a);terminal(a,"NOT_VACCINATED",text(m,"reason",500));}
    @Transactional public Map<String,Object> complete(long id,Map<String,Object> m) {
        role(Role.NURSE);lock();var a=lockedAppointment(id);assignedNurse(a);
        var existing=db.queryForList("SELECT * FROM vaccination_record WHERE appointment_id=?",id);if(!existing.isEmpty())return existing.getFirst();
        var s=activeClinical(a);check("PASS".equals(a.get("precheck_result")),"核查未通过");
        var c=one("SELECT * FROM charge_order WHERE appointment_id=? FOR UPDATE",id);check(Set.of("PAID","FREE").contains(c.get("status")),"尚未收款或收费单已作废/退款");
        LocalDateTime actual=time(m,"actual_time");futureOrNow(actual);check(!actual.isBefore(dt(s,"starts_at"))&&actual.isBefore(dt(s,"ends_at")),"实际接种时间必须在班次起止时段内");
        long staff=nurse();if(m.get("staff_id")!=null)check(id(m,"staff_id")==staff,"不能冒用其他护士身份");check(staff==number(s,"staff_id"),"实际接种人员须与班次一致");availableNurse(staff);
        var b=one("SELECT b.* FROM vaccine_batch b JOIN vaccine v ON v.vaccine_id=b.vaccine_id WHERE b.batch_id=? AND v.enabled=1 FOR UPDATE",s.get("batch_id"));
        check(today().isBefore(ld(b,"expiry_date"))&&actual.toLocalDate().isBefore(ld(b,"expiry_date")),"批次已失效");
        long record=insert("INSERT INTO vaccination_record(appointment_id,staff_id,batch_id,charge_id,actual_time,trace_code,operator_id,vaccination_site,administration_route,dose_description,vaccination_notes) VALUES(?,?,?,?,?,?,?,?,?,?,?)",id,staff,s.get("batch_id"),c.get("charge_id"),actual,text(m,"trace_code",200),actor(),text(m,"vaccination_site",100),text(m,"administration_route",100),text(m,"dose_description",100),optional(m,"vaccination_notes",500));
        check(db.update("UPDATE vaccine_batch SET physical_quantity=physical_quantity-1,reserved_quantity=reserved_quantity-1,version=version+1 WHERE batch_id=? AND physical_quantity>0 AND reserved_quantity>0",s.get("batch_id"))==1,"库存或预留异常");
        insert("INSERT INTO inventory_transaction(batch_id,type,quantity,record_id,actor_id,occurred_at) VALUES(?,'CONSUMPTION',1,?,?,?)",s.get("batch_id"),record,actor(),actual);
        db.update("UPDATE appointment SET status='COMPLETED',result_at=?,operator_id=?,termination_source='USER' WHERE appointment_id=?",now(),actor(),id);
        db.update("UPDATE charge_order SET final_receivable=receivable,settled_at=? WHERE charge_id=? AND payment_policy=?",now(),c.get("charge_id"),SimulatedPaymentService.POLICY);
        return one("SELECT * FROM vaccination_record WHERE record_id=?",record);
    }
    @Transactional public void observation(long record,Map<String,Object> m) {
        role(Role.NURSE);lock();var r=one("SELECT * FROM vaccination_record WHERE record_id=? FOR UPDATE",record);
        if(number(r,"staff_id")!=nurse())throw BusinessException.forbidden("只能登记本人接种记录的留观结果");
        check(r.get("observation_end")==null,"留观结果已登记，不可覆盖");
        LocalDateTime start=time(m,"observation_start"),end=time(m,"observation_end");futureOrNow(end);
        check(!start.isBefore(dt(r,"actual_time"))&&!end.isBefore(start.plusMinutes(30)),"留观起止须在接种后且至少30分钟");
        db.update("UPDATE vaccination_record SET observation_start=?,observation_end=?,observation_result=?,abnormal_ref=? WHERE record_id=?",start,end,text(m,"observation_result",500),optional(m,"abnormal_ref",500),record);
    }
    public void close(long id,Map<String,Object> m,boolean cancel) {
        role(Role.SCHEDULER);expiry.sweep();new TransactionTemplate(transactions).executeWithoutResult(status->closeLocked(id,m,cancel));
    }
    private void closeLocked(long id,Map<String,Object> m,boolean cancel) {
        role(Role.SCHEDULER);lock();var s=one("SELECT * FROM shift WHERE shift_id=? FOR UPDATE",id);String target=cancel?"CANCELLED":"ENDED";
        if(target.equals(s.get("status")))return;check("PUBLISHED".equals(s.get("status")),"仅已发布班次可关闭");
        check(cancel?dt(s,"starts_at").isAfter(now()):!now().isBefore(dt(s,"ends_at")),cancel?"开始后不能取消班次":"尚未到班次结束时间");
        check(cancel||Boolean.TRUE.equals(m.get("service_checked")),"请先核对实际接种及现场服务登记");
        if(!cancel)check(count("SELECT COUNT(*) FROM vaccination_record r JOIN appointment a ON a.appointment_id=r.appointment_id WHERE a.shift_id=? AND r.observation_end IS NULL",id)==0,"尚有未完成留观登记");
        String reason=cancel?text(m,"reason",500):"班次结束未到场";
        long completed=count("SELECT COUNT(*) FROM appointment WHERE shift_id=? AND status='COMPLETED'",id);
        long release=number(s,"capacity")-completed;
        check(db.update("UPDATE vaccine_batch SET reserved_quantity=reserved_quantity-?,version=version+1 WHERE batch_id=? AND reserved_quantity>=?",release,s.get("batch_id"),release)==1,"预留量异常");
        for(var a:db.queryForList("SELECT * FROM appointment WHERE shift_id=? AND status='BOOKED' FOR UPDATE",id))if(!expiry.expireLocked(number(a,"appointment_id"),now()))terminal(a,cancel?"INSTITUTION_CANCELLED":"NO_SHOW",reason);
        db.update("UPDATE shift SET status=?,cancel_reason=?,closed_by=?,closed_at=?,version=version+1 WHERE shift_id=?",target,cancel?reason:null,actor(),now(),id);
    }

    @Transactional public Map<String,Object> payReceipt(long receipt,Map<String,Object> m) {
        role(Role.SUPER_ADMIN);lock();var r=one("SELECT * FROM stock_receipt WHERE receipt_id=? FOR UPDATE",receipt);
        check(amount(r,"payable").signum()>0,"0元应付不产生付款流水");
        return moneyCommand("PURCHASE_PAYMENT",receipt,null,null,amount(r,"payable"),m,dt(r,"received_at"));
    }
    @Transactional public Map<String,Object> collect(long charge,Map<String,Object> m) {
        role(Role.SCHEDULER);lock();var c=one("SELECT * FROM charge_order WHERE charge_id=? FOR UPDATE",charge);
        check(!SimulatedPaymentService.prepaid(c),"新预约请使用模拟支付尾款，不重复登记全额实收");
        var previous=moneyRetry("COLLECTION",null,charge,m);if(previous!=null)return previous;
        var a=lockedAppointment(number(c,"appointment_id"));activeClinical(a);check("PENDING".equals(c.get("status")),"仅待收款单可登记实收");
        var result=moneyCommand("COLLECTION",null,charge,null,amount(c,"receivable"),m,dt(c,"created_at"));
        db.update("UPDATE charge_order SET status='PAID',updated_by=?,updated_at=? WHERE charge_id=?",actor(),now(),charge);return result;
    }
    @Transactional public Map<String,Object> refund(long charge,Map<String,Object> m) {
        role(Role.SUPER_ADMIN);lock();var c=one("SELECT * FROM charge_order WHERE charge_id=? FOR UPDATE",charge);
        check(!SimulatedPaymentService.prepaid(c),"模拟预付款按预约取消或未接种规则自动结算，不能重复手工退款");
        var previous=moneyRetry("REFUND",null,charge,m);if(previous!=null)return previous;
        check("REFUND_PENDING".equals(c.get("status")),"仅待退款单允许退款");
        var a=lockedAppointment(number(c,"appointment_id"));check(!"COMPLETED".equals(a.get("status"))&&count("SELECT COUNT(*) FROM vaccination_record WHERE appointment_id=?",a.get("appointment_id"))==0,"已接种不能办理未接种退款");
        var original=one("SELECT * FROM money_transaction WHERE charge_id=? AND type='COLLECTION' FOR UPDATE",charge);
        text(m,"reason",500);
        var result=moneyCommand("REFUND",null,charge,number(original,"money_id"),amount(original,"amount"),m,dt(original,"occurred_at"));
        db.update("UPDATE charge_order SET status='REFUNDED',refund_reason=?,updated_by=?,updated_at=? WHERE charge_id=?",text(m,"reason",500),actor(),now(),charge);return result;
    }
    Map<String,Object> moneyRetry(String type,Long receipt,Long charge,Map<String,Object> m) {
        var rows=db.queryForList("SELECT * FROM money_transaction WHERE request_key=?",request(m));
        if(rows.isEmpty())return null;var old=rows.getFirst();
        check(type.equals(old.get("type"))&&Objects.equals(receipt,old.get("receipt_id")==null?null:number(old,"receipt_id"))&&Objects.equals(charge,old.get("charge_id")==null?null:number(old,"charge_id")),"请求号与原收付款业务不一致");
        check(amount(old,"amount").compareTo(decimal(m,"amount",2))==0&&old.get("voucher").equals(text(m,"voucher",120))&&old.get("source_system").equals(text(m,"source_system",80)),"重试的金额或凭据与原记录不一致");return old;
    }
    Map<String,Object> moneyCommand(String type,Long receipt,Long charge,Long original,BigDecimal expected,Map<String,Object> m,LocalDateTime earliest) {
        var old=moneyRetry(type,receipt,charge,m);if(old!=null)return old;
        BigDecimal actual=decimal(m,"amount",2);check(actual.signum()>0&&actual.compareTo(expected)==0,"本期必须按原单金额一次全额登记");
        LocalDateTime occurred=time(m,"occurred_at");futureOrNow(occurred);check(!occurred.isBefore(earliest),"资金发生时间不能早于来源业务");
        long id=insert("INSERT INTO money_transaction(type,amount,channel,source_system,voucher,request_key,receipt_id,charge_id,original_money_id,reason,occurred_at,actor_id) VALUES(?,?,?,?,?,?,?,?,?,?,?,?)",type,actual,text(m,"channel",50),text(m,"source_system",80),text(m,"voucher",120),request(m),receipt,charge,original,optional(m,"reason",500),occurred,actor());
        return one("SELECT * FROM money_transaction WHERE money_id=?",id);
    }
    public List<Map<String,Object>> ledger() {role(Role.SUPER_ADMIN,Role.PURCHASER);return db.queryForList("SELECT t.* FROM inventory_transaction t ORDER BY transaction_id DESC");}

    public Map<String,Object> finance(Map<String,Object> m) {
        role(Role.SUPER_ADMIN);expiry.sweep();LocalDate from=date(m,"from"),to=date(m,"to");check(!to.isBefore(from),"日期范围无效");
        Long vaccine=m.get("vaccine_id")==null||m.get("vaccine_id").toString().isBlank()?null:id(m,"vaccine_id");
        Long batch=m.get("batch_id")==null||m.get("batch_id").toString().isBlank()?null:id(m,"batch_id");
        String filter=" AND (? IS NULL OR b.vaccine_id=?) AND (? IS NULL OR b.batch_id=?)";
        var receipts=db.queryForList("SELECT r.*,b.batch_no,v.name vaccine_name FROM stock_receipt r JOIN vaccine_batch b ON b.batch_id=r.batch_id JOIN vaccine v ON v.vaccine_id=b.vaccine_id WHERE DATE(r.received_at) BETWEEN ? AND ?"+filter+" ORDER BY r.receipt_id DESC",from,to,vaccine,vaccine,batch,batch);
        var charges=db.queryForList("SELECT c.*,a.appointment_no,b.batch_no,v.name vaccine_name,a.status vaccination_status FROM charge_order c JOIN appointment a ON a.appointment_id=c.appointment_id JOIN shift s ON s.shift_id=a.shift_id JOIN vaccine_batch b ON b.batch_id=s.batch_id JOIN vaccine v ON v.vaccine_id=b.vaccine_id WHERE DATE(c.created_at) BETWEEN ? AND ?"+filter+" ORDER BY c.charge_id DESC",from,to,vaccine,vaccine,batch,batch);
        var money=db.queryForList("SELECT m.*,b.batch_no,v.name vaccine_name FROM money_transaction m LEFT JOIN stock_receipt r ON r.receipt_id=m.receipt_id LEFT JOIN charge_order c ON c.charge_id=m.charge_id LEFT JOIN appointment a ON a.appointment_id=c.appointment_id LEFT JOIN shift s ON s.shift_id=a.shift_id JOIN vaccine_batch b ON b.batch_id=COALESCE(r.batch_id,s.batch_id) JOIN vaccine v ON v.vaccine_id=b.vaccine_id WHERE DATE(m.occurred_at) BETWEEN ? AND ?"+filter+" ORDER BY m.occurred_at DESC,m.money_id DESC",from,to,vaccine,vaccine,batch,batch);
        var unpaid=db.queryForList("SELECT r.receipt_id,r.voucher_line,r.payable,b.batch_no,v.name vaccine_name FROM stock_receipt r JOIN vaccine_batch b ON b.batch_id=r.batch_id JOIN vaccine v ON v.vaccine_id=b.vaccine_id WHERE DATE(r.received_at)<=? AND r.payable>0 AND NOT EXISTS(SELECT 1 FROM money_transaction m WHERE m.receipt_id=r.receipt_id AND DATE(m.occurred_at)<=?)"+filter,to,to,vaccine,vaccine,batch,batch);
        var open=db.queryForList("SELECT c.charge_id,c.charge_no,c.status,c.receivable,c.refund_reason,a.appointment_no,b.batch_no FROM charge_order c JOIN appointment a ON a.appointment_id=c.appointment_id JOIN shift s ON s.shift_id=a.shift_id JOIN vaccine_batch b ON b.batch_id=s.batch_id WHERE c.status IN ('PENDING','PREPAY_PENDING','PREPAID','REFUND_PENDING')"+filter,vaccine,vaccine,batch,batch);
        var summary=new LinkedHashMap<String,Object>();BigDecimal payable=BigDecimal.ZERO,purchasePayable=BigDecimal.ZERO,allocationPayable=BigDecimal.ZERO,receivable=BigDecimal.ZERO,paid=BigDecimal.ZERO,collected=BigDecimal.ZERO,refunded=BigDecimal.ZERO;long allocation=0,free=0;
        for(var r:receipts) {payable=payable.add(amount(r,"payable"));if("PURCHASE".equals(r.get("mode")))purchasePayable=purchasePayable.add(amount(r,"payable"));else {allocation+=number(r,"quantity");allocationPayable=allocationPayable.add(amount(r,"payable"));}}
        for(var c:charges) {if(!"VOID".equals(c.get("status")))receivable=receivable.add(c.get("final_receivable")==null?amount(c,"receivable"):amount(c,"final_receivable"));if("FREE".equals(c.get("status")))free++;}
        for(var entry:money) switch(entry.get("type").toString()) {case "PURCHASE_PAYMENT"->paid=paid.add(amount(entry,"amount"));case "COLLECTION","PREPAYMENT"->collected=collected.add(amount(entry,"amount"));case "REFUND","PREPAY_REFUND"->refunded=refunded.add(amount(entry,"amount"));default->throw new IllegalStateException("未知流水类型");}
        summary.put("payable",payable);summary.put("paid",paid);summary.put("receivable",receivable);summary.put("collected",collected);summary.put("refunded",refunded);summary.put("net_collected",collected.subtract(refunded));summary.put("allocation_quantity",allocation);summary.put("free_count",free);
        var fees=db.queryForList("SELECT c.retained_reason,COALESCE(SUM(c.retained_amount),0) amount FROM charge_order c JOIN appointment a ON a.appointment_id=c.appointment_id JOIN shift s ON s.shift_id=a.shift_id JOIN vaccine_batch b ON b.batch_id=s.batch_id WHERE DATE(c.settled_at) BETWEEN ? AND ?"+filter+" GROUP BY c.retained_reason",from,to,vaccine,vaccine,batch,batch);
        summary.put("cancellation_fee",BigDecimal.ZERO);summary.put("no_show_fee",BigDecimal.ZERO);
        for(var fee:fees)if("RESIDENT_CANCELLED".equals(fee.get("retained_reason")))summary.put("cancellation_fee",fee.get("amount"));else if("NO_SHOW".equals(fee.get("retained_reason")))summary.put("no_show_fee",fee.get("amount"));
        summary.put("purchase_payable",purchasePayable);summary.put("allocation_other_payable",allocationPayable);
        summary.put("unpaid",unpaid.stream().map(r->amount(r,"payable")).reduce(BigDecimal.ZERO,BigDecimal::add));
        return Map.of("summary",summary,"receipts",receipts,"charges",charges,"transactions",money,"unpaid",unpaid,"open_charges",open);
    }
}
