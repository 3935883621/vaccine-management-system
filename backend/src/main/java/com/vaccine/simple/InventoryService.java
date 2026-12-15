package com.vaccine.simple;

import com.vaccine.security.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.util.*;
import static com.vaccine.simple.Input.*;

@Service
@RequiredArgsConstructor
public class InventoryService {
    private final SimpleAccess a;
    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED) public Map<String,Object> save(Long id,Map<String,Object> m) {
        a.allow(Role.WAREHOUSE_ADMIN,Role.SUPER_ADMIN);a.lock();a.noAuditOverrides(m);
        Object[] fields={text(m,"name",100),text(m,"specification",100),text(m,"manufacturer",100),text(m,"license_holder",100),text(m,"batch_no",80),date(m,"expiry_date"),text(m,"service_category",20)};
        check(Set.of("PROGRAM","NON_PROGRAM").contains(fields[6]),"类别无效");check(!((LocalDate)fields[5]).isBefore(a.now().toLocalDate()),"疫苗效期不能早于今天");
        if(id==null)return Map.of("vaccine_id",a.insert("INSERT INTO vaccine(name,specification,manufacturer,license_holder,batch_no,expiry_date,service_category,warehouse_user_id,created_at) VALUES (?,?,?,?,?,?,?,?,?)",fields[0],fields[1],fields[2],fields[3],fields[4],fields[5],fields[6],a.actor(),a.now()));
        var old=a.one("SELECT * FROM vaccine WHERE vaccine_id=? FOR UPDATE",id);
        if(a.count("SELECT COUNT(*) FROM stock_receipt WHERE vaccine_id=?",id)>0) {
            String[] keys={"name","specification","manufacturer","license_holder","batch_no","expiry_date","service_category"};
            for(int i=0;i<keys.length;i++)check(fields[i].toString().equals(old.get(keys[i]).toString()),"入库后批次身份字段不可覆盖，请新建真实批次");
        }
        a.db.update("UPDATE vaccine SET name=?,specification=?,manufacturer=?,license_holder=?,batch_no=?,expiry_date=?,service_category=?,warehouse_user_id=?,version=version+1 WHERE vaccine_id=?",fields[0],fields[1],fields[2],fields[3],fields[4],fields[5],fields[6],a.actor(),id);return Map.of("vaccine_id",id);
    }
    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED) public void enable(long id,Map<String,Object> m) {
        a.allow(Role.WAREHOUSE_ADMIN,Role.SUPER_ADMIN);a.lock();a.one("SELECT vaccine_id FROM vaccine WHERE vaccine_id=? FOR UPDATE",id);check(m.get("enabled") instanceof Boolean,"enabled须为布尔值");
        if(!(Boolean)m.get("enabled"))check(a.count("SELECT COUNT(*) FROM shift WHERE vaccine_id=? AND status='PUBLISHED'",id)==0,"请先处理该疫苗未关闭班次");
        a.db.update("UPDATE vaccine SET enabled=?,warehouse_user_id=?,version=version+1 WHERE vaccine_id=?",m.get("enabled"),a.actor(),id);
    }
    public List<Map<String,Object>> vaccines() { a.allow(Role.WAREHOUSE_ADMIN,Role.SCHEDULER,Role.SUPER_ADMIN);return a.db.queryForList("SELECT *,physical_quantity-reserved_quantity available_quantity FROM vaccine ORDER BY vaccine_id DESC"); }
    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED) public Map<String,Object> receipt(Map<String,Object> m) {
        a.allow(Role.WAREHOUSE_ADMIN,Role.SUPER_ADMIN);a.lock();a.noAuditOverrides(m);
        String key=text(m,"request_key",80),voucher=text(m,"voucher_line",100);long vaccine=id(m,"vaccine_id");int quantity=quantity(m,"quantity");
        String[] keys={"packaging","source_cdc","distributor","acceptance_ref","temperature_ref"};var values=new ArrayList<String>();for(String k:keys)values.add(text(m,k,k.equals("packaging")?100:200));
        LocalDateTime received=time(m,"received_at");check(!received.isAfter(a.now()),"到货时间不能在未来");
        var duplicate=a.db.queryForList("SELECT * FROM stock_receipt WHERE request_key=? OR voucher_line=?",key,voucher);
        if(!duplicate.isEmpty()) {
            check(duplicate.size()==1,"请求号与凭据行对应不同记录");var r=duplicate.getFirst();
            check(n(r,"vaccine_id")==vaccine&&n(r,"quantity")==quantity&&n(r,"warehouse_user_id")==a.actor()&&key.equals(r.get("request_key"))&&voucher.equals(r.get("voucher_line"))&&received.equals(dt(r,"received_at")),"相同请求或凭据的内容不一致");
            for(int i=0;i<keys.length;i++)check(values.get(i).equals(r.get(keys[i])),"重复入库内容不一致");return r;
        }
        var v=a.one("SELECT * FROM vaccine WHERE vaccine_id=? FOR UPDATE",vaccine);check(enabled(v),"疫苗已停用");check(!date(v,"expiry_date").isBefore(received.toLocalDate())&&!date(v,"expiry_date").isBefore(a.now().toLocalDate()),"不能登记过期疫苗");check(n(v,"physical_quantity")+quantity<=10000000,"库存超过上限");
        long id=a.insert("INSERT INTO stock_receipt(vaccine_id,warehouse_user_id,request_key,voucher_line,quantity,packaging,source_cdc,distributor,acceptance_ref,temperature_ref,received_at,created_at) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)",vaccine,a.actor(),key,voucher,quantity,values.get(0),values.get(1),values.get(2),values.get(3),values.get(4),received,a.now());
        a.db.update("UPDATE vaccine SET physical_quantity=physical_quantity+?,version=version+1 WHERE vaccine_id=?",quantity,vaccine);return Map.of("receipt_id",id);
    }
    public List<Map<String,Object>> receipts() { a.allow(Role.WAREHOUSE_ADMIN,Role.SUPER_ADMIN);return a.db.queryForList("SELECT r.*,v.name vaccine_name,v.batch_no,u.display_name warehouse_name FROM stock_receipt r JOIN vaccine v ON v.vaccine_id=r.vaccine_id JOIN user_account u ON u.user_id=r.warehouse_user_id ORDER BY r.receipt_id DESC"); }
    public List<Map<String,Object>> checkInventory() {
        a.allow(Role.WAREHOUSE_ADMIN,Role.SUPER_ADMIN);
        return a.db.queryForList("SELECT q.*,q.physical_quantity-q.expected_physical physical_difference,q.reserved_quantity-q.expected_reserved reserved_difference FROM (SELECT v.vaccine_id,v.name,v.batch_no,v.physical_quantity,v.reserved_quantity,v.physical_quantity-v.reserved_quantity available_quantity,(SELECT COUNT(*) FROM appointment a JOIN shift s ON s.shift_id=a.shift_id WHERE s.vaccine_id=v.vaccine_id AND a.status='COMPLETED') used_quantity,COALESCE((SELECT SUM(r.quantity) FROM stock_receipt r WHERE r.vaccine_id=v.vaccine_id),0)-(SELECT COUNT(*) FROM appointment a JOIN shift s ON s.shift_id=a.shift_id WHERE s.vaccine_id=v.vaccine_id AND a.status='COMPLETED') expected_physical,COALESCE((SELECT SUM(s.capacity-(SELECT COUNT(*) FROM appointment a WHERE a.shift_id=s.shift_id AND a.status='COMPLETED')) FROM shift s WHERE s.vaccine_id=v.vaccine_id AND s.status='PUBLISHED'),0) expected_reserved FROM vaccine v) q ORDER BY vaccine_id");
    }
}
