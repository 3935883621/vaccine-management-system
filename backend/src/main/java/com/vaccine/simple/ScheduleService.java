package com.vaccine.simple;

import com.vaccine.common.BusinessException;
import com.vaccine.security.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.util.*;
import static com.vaccine.simple.Input.*;

@Service
@RequiredArgsConstructor
public class ScheduleService {
    private final SimpleAccess a;
    private final SimpleSettings settings;
    private final RoomService rooms;
    private final ShiftTimetable timetable;
    private final AppointmentTimeoutService timeout;
    private static final String SHIFTS="SELECT s.*,COALESCE(s.room_name_snapshot,room.name) room_name,v.name vaccine_name,v.specification,v.batch_no,v.expiry_date,v.service_category,COALESCE(s.nurse_name_snapshot,n.name) nurse_name,s.capacity-(SELECT COUNT(*) FROM appointment ap WHERE ap.shift_id=s.shift_id AND ap.status NOT IN ('RESIDENT_CANCELLED','INSTITUTION_CANCELLED')) remaining FROM shift s JOIN vaccination_room room ON room.room_id=s.room_id JOIN vaccine v ON v.vaccine_id=s.vaccine_id JOIN nurse n ON n.nurse_id=s.nurse_id JOIN user_account u ON u.user_id=n.user_id WHERE 1=1";
    private static final String APPOINTMENTS="SELECT ap.*,r.name resident_name,r.phone resident_phone,s.starts_at,s.ends_at,s.status shift_status,s.nurse_id,s.vaccine_id,s.room_id,s.room_name_snapshot,s.room_location_snapshot,s.location_snapshot,COALESCE(s.nurse_name_snapshot,n.name) scheduled_nurse,v.name vaccine_name,v.specification,v.batch_no FROM appointment ap JOIN resident r ON r.resident_id=ap.resident_id JOIN shift s ON s.shift_id=ap.shift_id JOIN nurse n ON n.nurse_id=s.nurse_id JOIN vaccine v ON v.vaccine_id=s.vaccine_id WHERE 1=1";
    private Map<String,Object> shift(long id) { return a.one("SELECT * FROM shift WHERE shift_id=? FOR UPDATE",id); }
    private void creator(Map<String,Object> s) { if(UserContext.role()!=Role.SUPER_ADMIN && n(s,"scheduler_user_id")!=a.actor())throw BusinessException.forbidden("仅创建排班员可编辑、删除或发布此草稿"); }
    private Map<String,Object> resource(Map<String,Object> s) {
        var v=a.one("SELECT * FROM vaccine WHERE vaccine_id=? FOR UPDATE",s.get("vaccine_id"));check(enabled(v),"疫苗已停用");
        var nurse=a.one("SELECT n.*,u.enabled,u.role FROM nurse n JOIN user_account u ON u.user_id=n.user_id WHERE n.nurse_id=?",s.get("nurse_id"));
        check(enabled(nurse)&&"NURSE".equals(nurse.get("role")),"接种护士不可用");check(!date(v,"expiry_date").isBefore(dt(s,"starts_at").toLocalDate()),"疫苗在服务日已过期");return v;
    }
    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED) public Map<String,Object> draft(Long id,Map<String,Object> m) {
        a.allow(Role.SCHEDULER,Role.SUPER_ADMIN);a.lock();a.noAuditOverrides(m);
        var old=id==null?null:shift(id);if(old!=null){creator(old);check(old.get("status").equals("DRAFT"),"仅草稿可编辑");}
        var price=m.containsKey("service_price")?money(m,"service_price"):old==null?java.math.BigDecimal.ZERO:old.get("service_price");
        LocalDateTime start=time(m,"starts_at"),end=time(m,"ends_at");
        check(start.isAfter(a.now())&&end.isAfter(start)&&start.toLocalDate().equals(end.toLocalDate()),"班次须为未来同一天的连续时段，格式YYYY-MM-DDTHH:mm:ss");
        timetable.validate(start,end);
        long roomId=id(m,"room_id"),nurse=id(m,"nurse_id"),vaccine=id(m,"vaccine_id");var room=rooms.usable(roomId);int capacity=quantity(m,"capacity");
        var candidate=new LinkedHashMap<String,Object>();candidate.put("nurse_id",nurse);candidate.put("vaccine_id",vaccine);candidate.put("starts_at",start);
        var v=resource(candidate);check(capacity<=n(room,"max_shift_capacity")&&capacity<=n(v,"physical_quantity")-n(v,"reserved_quantity"),"容量超过接种室上限或疫苗可用库存");
        if(id==null)id=a.insert("INSERT INTO shift(room_id,nurse_id,vaccine_id,scheduler_user_id,starts_at,ends_at,capacity,service_price,created_at) VALUES (?,?,?,?,?,?,?,?,?)",roomId,nurse,vaccine,a.actor(),start,end,capacity,price,a.now());
        else a.db.update("UPDATE shift SET room_id=?,nurse_id=?,vaccine_id=?,starts_at=?,ends_at=?,capacity=?,service_price=?,version=version+1 WHERE shift_id=?",roomId,nurse,vaccine,start,end,capacity,price,id);
        return Map.of("shift_id",id);
    }
    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED) public void price(long id,Map<String,Object> m) {
        a.allow(Role.SCHEDULER,Role.SUPER_ADMIN);a.lock();a.noAuditOverrides(m);var s=shift(id);creator(s);
        check(Set.of("DRAFT","PUBLISHED").contains(s.get("status"))&&dt(s,"starts_at").isAfter(a.now()),"仅未开始的草稿或已发布班次可调价");
        a.db.update("UPDATE shift SET service_price=?,version=version+1 WHERE shift_id=?",money(m,"service_price"),id);
    }
    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED) public void settlement(long id,Map<String,Object> m) {
        a.allow(Role.SCHEDULER,Role.SUPER_ADMIN);a.lock();a.noAuditOverrides(m);var ap=a.one("SELECT * FROM appointment WHERE appointment_id=? FOR UPDATE",id);
        check(m.containsKey("settlement_reference"),"须提交settlement_reference，空字符串表示解除关联");String reference=optional(m,"settlement_reference",80);check(reference.isEmpty()||reference.matches("[A-Za-z0-9][A-Za-z0-9_-]{0,79}"),"模拟结算单编号限80位字母数字、下划线或连字符");
        if(Objects.equals(ap.get("settlement_reference"),reference.isEmpty()?null:reference))return;
        a.db.update("UPDATE appointment SET settlement_reference=?,registration_history=JSON_ARRAY_APPEND(COALESCE(registration_history,JSON_ARRAY()),'$',JSON_OBJECT('operation','SETTLEMENT_REFERENCE_UPDATED','operator_user_id',?,'operator_role',?,'previous_reference',?,'new_reference',?,'business_recorded_at',?,'real_recorded_at',?)) WHERE appointment_id=?",reference.isEmpty()?null:reference,a.actor(),UserContext.role().name(),ap.get("settlement_reference"),reference,a.now().toString(),LocalDateTime.now(ZoneId.of("Asia/Shanghai")).withNano(0).toString(),id);
    }
    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED) public void delete(long id) { a.allow(Role.SCHEDULER,Role.SUPER_ADMIN);a.lock();var s=shift(id);creator(s);check(s.get("status").equals("DRAFT"),"仅可删除本人草稿");a.db.update("DELETE FROM shift WHERE shift_id=?",id); }
    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED) public void publish(long id) {
        a.allow(Role.SCHEDULER,Role.SUPER_ADMIN);a.lock();var s=shift(id);creator(s);if(s.get("status").equals("PUBLISHED"))return;
        check(s.get("status").equals("DRAFT"),"仅草稿可发布");check(dt(s,"starts_at").isAfter(a.now()),"班次已开始");timetable.validate(dt(s,"starts_at"),dt(s,"ends_at"));var v=resource(s);var room=rooms.usable(n(s,"room_id"));
        check(n(s,"capacity")<=n(room,"max_shift_capacity")&&n(s,"capacity")<=n(v,"physical_quantity")-n(v,"reserved_quantity"),"容量超过接种室上限或可用库存");
        check(a.count("SELECT COUNT(*) FROM shift WHERE shift_id<>? AND room_id=? AND status IN ('PUBLISHED','ENDED') AND starts_at<? AND ends_at>?",id,s.get("room_id"),dt(s,"ends_at").plusMinutes(15),dt(s,"starts_at").minusMinutes(15))==0,"接种室时段冲突或班间不足15分钟");
        check(a.count("SELECT COUNT(*) FROM shift WHERE shift_id<>? AND nurse_id=? AND status IN ('PUBLISHED','ENDED') AND starts_at<? AND ends_at>?",id,s.get("nurse_id"),dt(s,"ends_at").plusMinutes(15),dt(s,"starts_at").minusMinutes(15))==0,"护士时段冲突或班间不足15分钟");
        String nurse=a.one("SELECT name FROM nurse WHERE nurse_id=?",s.get("nurse_id")).get("name").toString();
        a.db.update("UPDATE vaccine SET reserved_quantity=reserved_quantity+?,version=version+1 WHERE vaccine_id=?",s.get("capacity"),s.get("vaccine_id"));
        a.db.update("UPDATE shift SET status='PUBLISHED',room_name_snapshot=?,room_location_snapshot=?,location_snapshot=?,location_capacity_snapshot=?,nurse_name_snapshot=?,version=version+1 WHERE shift_id=?",room.get("name"),room.get("location"),settings.location()+" · "+room.get("name")+" · "+room.get("location"),room.get("max_shift_capacity"),nurse,id);
    }
    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED) public void close(long id,boolean cancel,Map<String,Object> m) {
        a.allow(Role.SCHEDULER,Role.SUPER_ADMIN);a.lock();a.noAuditOverrides(m);var s=shift(id);String target=cancel?"CANCELLED":"ENDED";
        if(s.get("status").equals(target))return;check(s.get("status").equals("PUBLISHED"),"仅已发布班次可办理关闭");
        String reason=cancel?text(m,"reason",200):"班次已关闭，尚未登记服务结果（非爽约）";
        if(cancel)check(a.now().isBefore(dt(s,"starts_at")),"班次开始后不能机构取消");
        else {check(!a.now().isBefore(dt(s,"ends_at")),"尚未到班次结束时间");check(Boolean.TRUE.equals(m.get("service_checked")),"请先核对实际服务");}
        long completed=a.count("SELECT COUNT(*) FROM appointment WHERE shift_id=? AND status='COMPLETED'",id),release=n(s,"capacity")-completed;
        a.one("SELECT vaccine_id FROM vaccine WHERE vaccine_id=? FOR UPDATE",s.get("vaccine_id"));
        check(a.db.update("UPDATE vaccine SET reserved_quantity=reserved_quantity-?,version=version+1 WHERE vaccine_id=? AND reserved_quantity>=?",release,s.get("vaccine_id"),release)==1,"预留库存异常");
        a.db.update("UPDATE appointment SET status=?,termination_reason=?,result_at=? WHERE shift_id=? AND status='BOOKED'",cancel?"INSTITUTION_CANCELLED":"UNHANDLED",reason,a.now(),id);
        if(!cancel)a.db.update("UPDATE appointment SET result_at=NULL,timeout_at=COALESCE(timeout_at,?) WHERE shift_id=? AND status='UNHANDLED'",s.get("ends_at"),id);
        a.db.update("UPDATE shift SET status=?,closed_by_user_id=?,closed_at=?,close_reason=?,version=version+1 WHERE shift_id=?",target,a.actor(),a.now(),reason,id);
    }
    public List<Map<String,Object>> shifts(Map<String,Object> m) {
        a.allow(Role.SCHEDULER,Role.NURSE,Role.RESIDENT,Role.SUPER_ADMIN);StringBuilder sql=new StringBuilder(SHIFTS);var args=new ArrayList<Object>();
        if(!optional(m,"room_id",20).isEmpty()){sql.append(" AND s.room_id=?");args.add(id(m,"room_id"));}
        if(UserContext.role()==Role.NURSE){sql.append(" AND n.user_id=?");args.add(a.actor());}
        if(UserContext.role()==Role.RESIDENT){sql.append(" AND s.status='PUBLISHED' AND s.starts_at>? AND v.enabled=1 AND u.enabled=1 AND u.role='NURSE' AND v.expiry_date>=DATE(s.starts_at)");args.add(a.now());}
        filter(sql,args,m,"s.starts_at","s.status");
        if(m.containsKey("vaccine_id")&&!Objects.toString(m.get("vaccine_id"),"").isBlank()){sql.append(" AND s.vaccine_id=?");args.add(id(m,"vaccine_id"));}
        String q=optional(m,"q",100);if(!q.isEmpty()){sql.append(" AND (v.name LIKE ? OR v.specification LIKE ? OR v.batch_no LIKE ?)");for(int i=0;i<3;i++)args.add("%"+q+"%");}
        var rows=a.db.queryForList(sql+" ORDER BY s.starts_at DESC,s.shift_id DESC",args.toArray());
        if(UserContext.role()!=Role.RESIDENT)return rows;
        return rows.stream().filter(r->timetable.matches(dt(r,"starts_at"),dt(r,"ends_at"))).map(r->safe(r,List.of("shift_id","service_price","vaccine_id","vaccine_name","specification","batch_no","expiry_date","service_category","starts_at","ends_at","capacity","remaining","nurse_name","location_snapshot","room_id","room_name_snapshot","room_location_snapshot"))).toList();
    }
    private static Map<String,Object> safe(Map<String,Object> row,List<String> keys) { var out=new LinkedHashMap<String,Object>();for(String key:keys)out.put(key,row.get(key));return out; }
    private void filter(StringBuilder sql,List<Object> args,Map<String,Object> m,String time,String status) {
        for(String key:List.of("from","to"))if(!optional(m,key,10).isEmpty()){sql.append(" AND ").append(time).append(key.equals("from")?">=?":"<?");args.add(date(m,key).plusDays(key.equals("to")?1:0).atStartOfDay());}
        String state=optional(m,"status",30);if(!state.isEmpty()){sql.append(" AND ").append(status).append("=?");args.add(state);}
    }
    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED) public Map<String,Object> book(Map<String,Object> m) {
        a.allow(Role.RESIDENT);a.lock();check(!m.containsKey("service_price_snapshot")&&!m.containsKey("settlement_reference")&&!m.containsKey("service_price"),"费用快照和模拟结算单编号由系统生成");String key=text(m,"request_key",80);long shift=id(m,"shift_id");
        var resident=a.one("SELECT resident_id FROM resident WHERE user_id=?",a.actor());long residentId=n(resident,"resident_id");
        var existing=a.db.queryForList("SELECT * FROM appointment WHERE request_key=?",key);
        if(!existing.isEmpty()){var old=existing.getFirst();check(n(old,"resident_id")==residentId&&n(old,"shift_id")==shift,"预约请求号与原内容不一致");return safe(old,List.of("appointment_id","appointment_no","status","service_price_snapshot","settlement_reference"));}
        var s=shift(shift);check(s.get("status").equals("PUBLISHED")&&dt(s,"starts_at").isAfter(a.now()),"班次不可预约");timetable.validate(dt(s,"starts_at"),dt(s,"ends_at"));resource(s);
        check(a.count("SELECT COUNT(*) FROM appointment WHERE shift_id=? AND status NOT IN ('RESIDENT_CANCELLED','INSTITUTION_CANCELLED')",shift)<n(s,"capacity"),"班次已约满");
        check(a.count("SELECT COUNT(*) FROM appointment ap JOIN shift s ON s.shift_id=ap.shift_id WHERE ap.resident_id=? AND s.starts_at<? AND s.ends_at>? AND ap.status NOT IN ('RESIDENT_CANCELLED','INSTITUTION_CANCELLED')",residentId,dt(s,"ends_at").plusMinutes(15),dt(s,"starts_at").minusMinutes(15))==0,"与本人已有预约或服务历史时段重叠或间隔不足15分钟");
        var vaccine=a.one("SELECT name,specification FROM vaccine WHERE vaccine_id=?",s.get("vaccine_id"));
        check(a.count("SELECT COUNT(*) FROM appointment ap JOIN shift s ON s.shift_id=ap.shift_id JOIN vaccine v ON v.vaccine_id=s.vaccine_id WHERE ap.resident_id=? AND DATE(s.starts_at)=? AND v.name=? AND v.specification=? AND ap.status NOT IN ('RESIDENT_CANCELLED','INSTITUTION_CANCELLED')",residentId,dt(s,"starts_at").toLocalDate(),vaccine.get("name"),vaccine.get("specification"))==0,"同日已有相同疫苗（同名称、规格）的预约或服务历史");
        String no="S-"+UUID.randomUUID(),reference="SIM-"+UUID.randomUUID().toString().replace("-","");long id=a.insert("INSERT INTO appointment(appointment_no,resident_id,shift_id,request_key,service_price_snapshot,settlement_reference,created_at) VALUES (?,?,?,?,?,?,?)",no,residentId,shift,key,s.get("service_price"),reference,a.now());return Map.of("appointment_id",id,"appointment_no",no,"status","BOOKED","service_price_snapshot",s.get("service_price"),"settlement_reference",reference);
    }
    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED) public void cancel(long id,Map<String,Object> m) {
        a.allow(Role.RESIDENT,Role.SUPER_ADMIN);a.lock();var ap=a.one("SELECT ap.*,r.user_id FROM appointment ap JOIN resident r ON r.resident_id=ap.resident_id WHERE ap.appointment_id=? FOR UPDATE",id);
        if(UserContext.role()!=Role.SUPER_ADMIN && n(ap,"user_id")!=a.actor())throw BusinessException.forbidden("只能取消本人预约");if(ap.get("status").equals("RESIDENT_CANCELLED"))return;
        var s=shift(n(ap,"shift_id"));check(ap.get("status").equals("BOOKED")&&s.get("status").equals("PUBLISHED")&&a.now().isBefore(dt(s,"starts_at")),"仅班次开始前的有效预约可取消");
        a.db.update("UPDATE appointment SET status='RESIDENT_CANCELLED',termination_reason=?,result_at=? WHERE appointment_id=?",text(m,"reason",200),a.now(),id);
    }
    private Map<String,Object> clinical(long id) {
        a.allow(Role.NURSE,Role.SUPER_ADMIN);var ap=a.one("SELECT ap.*,s.starts_at,s.ends_at,s.status shift_status,s.vaccine_id,n.user_id nurse_user_id,n.name nurse_name FROM appointment ap JOIN shift s ON s.shift_id=ap.shift_id JOIN nurse n ON n.nurse_id=s.nurse_id WHERE ap.appointment_id=? FOR UPDATE",id);
        if(UserContext.role()!=Role.SUPER_ADMIN && n(ap,"nurse_user_id")!=a.actor())throw BusinessException.forbidden("只能处理本人负责班次");if(UserContext.role()==Role.SUPER_ADMIN)ap.put("nurse_name","超管代办 #"+a.actor());return ap;
    }
    private String lateReason(Map<String,Object> ap,Map<String,Object> m) {
        boolean late=!a.now().isBefore(dt(ap,"ends_at"))||"UNHANDLED".equals(ap.get("status"))||"ENDED".equals(ap.get("shift_status"));
        return late?text(m,"late_reason",200):optional(m,"late_reason",200);
    }
    private void audit(Map<String,Object> ap,String operation,String late) {
        a.db.update("UPDATE appointment SET recorded_at=?,late_registration_reason=?,registration_history=JSON_ARRAY_APPEND(COALESCE(registration_history,JSON_ARRAY()),'$',JSON_OBJECT('operation',?,'previous_status',?,'operator_user_id',?,'operator_role',?,'business_recorded_at',?,'real_recorded_at',?,'late_reason',?)) WHERE appointment_id=?",
            LocalDateTime.now(ZoneId.of("Asia/Shanghai")).withNano(0),late,operation,ap.get("status"),a.actor(),UserContext.role().name(),a.now().toString(),LocalDateTime.now(ZoneId.of("Asia/Shanghai")).withNano(0).toString(),late,ap.get("appointment_id"));
    }
    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED) public void noShow(long id,Map<String,Object> m) {
        a.allow(Role.NURSE);a.lock();var ap=clinical(id);active(ap);
        check(!a.now().isBefore(dt(ap,"ends_at")),"班次尚未结束，不能登记爽约");
        check(ap.get("precheck_result")==null,"已有到场核查，不能认定爽约，请核实接种或未种结果");
        String reason=text(m,"reason",80),evidence=text(m,"evidence_ref",100);
        audit(ap,"NURSE_CONFIRMED_NO_SHOW",reason+"；核实依据："+evidence);
        a.db.update("UPDATE appointment SET status='NO_SHOW',termination_reason=?,nurse_name_snapshot=?,result_at=? WHERE appointment_id=?",reason+"；核实依据："+evidence,ap.get("nurse_name"),a.now(),id);
    }
    private void active(Map<String,Object> ap) { check(Set.of("BOOKED","UNHANDLED").contains(ap.get("status"))&&Set.of("PUBLISHED","ENDED").contains(ap.get("shift_status")),"预约已终结或班次已取消，不能覆盖结果");check(!a.now().isBefore(dt(ap,"starts_at")),"尚未到服务开始时间"); }
    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED) public void precheck(long id,Map<String,Object> m) {
        a.allow(Role.NURSE,Role.SUPER_ADMIN);a.lock();var ap=clinical(id);active(ap);String late=lateReason(ap,m);String result=text(m,"result",10);check(Set.of("PASS","FAIL").contains(result),"核查结果无效");
        check(ap.get("prechecked_at")==null,"核查已登记，不能覆盖");String ref=text(m,"precheck_ref",200),consent=result.equals("PASS")?text(m,"consent_ref",200):"";
        String reason=result.equals("FAIL")?text(m,"reason",200):null;
        LocalDateTime actual=m.containsKey("precheck_actual_time")?time(m,"precheck_actual_time"):a.now();
        check(!actual.isBefore(dt(ap,"starts_at"))&&actual.isBefore(dt(ap,"ends_at"))&&!actual.isAfter(a.now()),"实际核查时间须在班次内且不晚于当前时间");
        a.db.update("UPDATE appointment SET precheck_actual_time=? WHERE appointment_id=?",actual,id);
        a.db.update("UPDATE appointment SET precheck_result=?,precheck_ref=?,consent_ref=?,prechecked_at=?,nurse_name_snapshot=? WHERE appointment_id=?",result,ref,consent,a.now(),ap.get("nurse_name"),id);
        audit(ap,"PRECHECK_"+result,late);
        if(result.equals("FAIL"))a.db.update("UPDATE appointment SET status='NOT_VACCINATED',termination_reason=?,result_at=? WHERE appointment_id=?",reason,a.now(),id);
    }
    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED) public void notVaccinated(long id,Map<String,Object> m) {
        a.allow(Role.NURSE,Role.SUPER_ADMIN);a.lock();var ap=clinical(id);active(ap);String late=lateReason(ap,m);audit(ap,"NOT_VACCINATED",late);
        a.db.update("UPDATE appointment SET status='NOT_VACCINATED',nurse_name_snapshot=?,termination_reason=?,result_at=? WHERE appointment_id=?",ap.get("nurse_name"),text(m,"reason",200),a.now(),id);
    }
    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED) public Map<String,Object> complete(long id,Map<String,Object> m) {
        a.allow(Role.NURSE,Role.SUPER_ADMIN);a.lock();var ap=clinical(id);
        // Repeated completion is a read of the immutable result, never another stock mutation.
        if(ap.get("status").equals("COMPLETED"))return safe(ap,List.of("appointment_id","status","actual_time"));
        active(ap);String late=lateReason(ap,m);check("PASS".equals(ap.get("precheck_result")),"须先核查通过并登记知情告知");
        LocalDateTime actual=time(m,"actual_time");check(!actual.isBefore(dt(ap,"starts_at"))&&actual.isBefore(dt(ap,"ends_at"))&&!actual.isAfter(a.now()),"接种时间须在班次[开始,结束)内且不晚于当前时间");
        if(ap.get("precheck_actual_time")!=null)check(!actual.isBefore(dt(ap,"precheck_actual_time")),"接种实际时间不能早于实际核查时间");
        String site=text(m,"vaccination_site",100),route=text(m,"administration_route",100),dose=text(m,"dose_description",100),trace=text(m,"trace_code",100),notes=optional(m,"vaccination_notes",300);
        a.one("SELECT vaccine_id FROM vaccine WHERE vaccine_id=? FOR UPDATE",ap.get("vaccine_id"));
        boolean closed="ENDED".equals(ap.get("shift_status"));
        String stockSql=closed?"UPDATE vaccine SET physical_quantity=physical_quantity-1,version=version+1 WHERE vaccine_id=? AND physical_quantity>reserved_quantity":"UPDATE vaccine SET physical_quantity=physical_quantity-1,reserved_quantity=reserved_quantity-1,version=version+1 WHERE vaccine_id=? AND physical_quantity>0 AND reserved_quantity>0";
        check(a.db.update(stockSql,ap.get("vaccine_id"))==1,"库存不足或预留异常；已关班补录须先核实并腾出可用库存，不能挪用其他班次预留");
        audit(ap,"COMPLETED",late);
        a.db.update("UPDATE appointment SET status='COMPLETED',actual_time=?,vaccination_site=?,administration_route=?,dose_description=?,trace_code=?,vaccination_notes=?,nurse_name_snapshot=?,result_at=? WHERE appointment_id=?",actual,site,route,dose,trace,notes,ap.get("nurse_name"),a.now(),id);
        return Map.of("appointment_id",id,"status","COMPLETED");
    }
    public List<Map<String,Object>> appointments(Map<String,Object> m) {
        a.allow(Role.RESIDENT,Role.NURSE,Role.SCHEDULER,Role.SUPER_ADMIN);timeout.sweep();
        a.allow(Role.RESIDENT,Role.NURSE,Role.SCHEDULER,Role.SUPER_ADMIN);StringBuilder sql=new StringBuilder(APPOINTMENTS);var args=new ArrayList<Object>();
        if(UserContext.role()==Role.RESIDENT){sql.append(" AND r.user_id=?");args.add(a.actor());}
        if(UserContext.role()==Role.NURSE){sql.append(" AND n.user_id=?");args.add(a.actor());}
        filter(sql,args,m,"s.starts_at","ap.status");
        if(!optional(m,"room_id",20).isEmpty()){sql.append(" AND s.room_id=?");args.add(id(m,"room_id"));}
        if(!optional(m,"shift_id",20).isEmpty()){sql.append(" AND ap.shift_id=?");args.add(id(m,"shift_id"));}
        String q=optional(m,"q",100);if(!q.isEmpty()){sql.append(" AND (v.name LIKE ? OR r.name LIKE ?)");args.add("%"+q+"%");args.add("%"+q+"%");}
        var rows=a.db.queryForList(sql+" ORDER BY ap.appointment_id DESC",args.toArray());
        if(UserContext.role()==Role.SCHEDULER)return rows.stream().map(r->safe(r,List.of("appointment_id","appointment_no","service_price_snapshot","settlement_reference","resident_name","resident_phone","starts_at","ends_at","location_snapshot","room_id","room_name_snapshot","room_location_snapshot","vaccine_name","batch_no","scheduled_nurse","status","precheck_result","actual_time","termination_reason"))).toList();
        return rows;
    }
    public List<Map<String,Object>> catalogue(Map<String,Object> m) {
        a.allow(Role.RESIDENT);String q=optional(m,"q",100),category=optional(m,"service_category",20);
        var rows=a.db.queryForList("SELECT vaccine_id,name,specification,manufacturer,batch_no,expiry_date,service_category FROM vaccine WHERE enabled=1 AND expiry_date>=? AND (name LIKE ? OR specification LIKE ?) AND (?='' OR service_category=?) ORDER BY name,vaccine_id",a.now().toLocalDate(),"%"+q+"%","%"+q+"%",category,category);
        var shifts=shifts(m);
        for(var row:rows){var matching=shifts.stream().filter(s->n(s,"vaccine_id")==n(row,"vaccine_id")).toList();row.put("available_shifts",matching);row.put("remaining",matching.stream().mapToLong(s->n(s,"remaining")).sum());}
        return rows;
    }
    public Map<String,Object> summary() {
        a.allow(Role.SUPER_ADMIN);
        return Map.of("accounts",a.count("SELECT COUNT(*) FROM user_account"),"nurses",a.count("SELECT COUNT(*) FROM nurse"),"vaccines",a.count("SELECT COUNT(*) FROM vaccine"),"receipts",a.count("SELECT COUNT(*) FROM stock_receipt"),"shifts",a.count("SELECT COUNT(*) FROM shift"),"appointments",a.count("SELECT COUNT(*) FROM appointment"),"completed",a.count("SELECT COUNT(*) FROM appointment WHERE status='COMPLETED'"));
    }
}
