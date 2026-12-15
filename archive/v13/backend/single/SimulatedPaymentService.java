package com.vaccine.single;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import static com.vaccine.single.Rules.*;

/** New reservations only. No network calls, real payment credentials, or real debits. */
@Service
@RequiredArgsConstructor
@Transactional(propagation=Propagation.MANDATORY)
public class SimulatedPaymentService {
    static final String POLICY="SIMULATED_20PCT_24H_V1";
    static final String TERMS="模拟付款：预约总费用20%预付，须在预约所示支付期限内付款，超时自动失效；现场核查通过后支付80%尾款；提前至少24小时取消全退，不足24小时取消或爽约不退预付款；机构取消、核查不通过及现场未接种全退；免费服务不收款。";
    private final JdbcTemplate db;
    private final DemoClock clock;
    LocalDateTime now() {return clock.now();}
    static BigDecimal deposit(BigDecimal total) {return money(total.multiply(new BigDecimal("0.20")));}
    static boolean earlyCancellation(LocalDateTime starts,LocalDateTime cancelled) {return !cancelled.isAfter(starts.minusHours(24));}
    static boolean prepaid(Map<String,Object> charge) {return POLICY.equals(charge.get("payment_policy"));}
    Map<String,Object> charge(long appointment) {var rows=db.queryForList("SELECT * FROM charge_order WHERE appointment_id=? FOR UPDATE",appointment);return rows.isEmpty()?null:rows.getFirst();}
    void createCharge(long appointment,Map<String,Object> shift,long actor) {
        BigDecimal total=money(amount(shift,"vaccine_fee").add(amount(shift,"service_fee"))),prepay=deposit(total);
        String status=total.signum()==0?"FREE":prepay.signum()==0?"PREPAID":"PREPAY_PENDING";
        db.update("INSERT INTO charge_order(appointment_id,charge_no,service_category,vaccine_fee,service_fee,receivable,price_basis,status,created_by,updated_by,updated_at,payment_policy,prepayment_amount,policy_snapshot,created_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",appointment,"C"+UUID.randomUUID().toString().replace("-",""),shift.get("service_category"),shift.get("vaccine_fee"),shift.get("service_fee"),total,shift.get("price_basis"),status,actor,actor,now(),POLICY,prepay,TERMS,now());
    }
    Map<String,Object> event(String type,long charge,BigDecimal value,Long original,long actor,String request,String reason) {
        var retry=db.queryForList("SELECT * FROM money_transaction WHERE request_key=?",request);
        if(!retry.isEmpty()) {
            var prior=retry.getFirst();check(type.equals(prior.get("type"))&&number(prior,"charge_id")==charge,"请求号与原支付业务不一致");return prior;
        }
        var existing=db.queryForList("SELECT * FROM money_transaction WHERE charge_id=? AND type=?",charge,type);
        if(!existing.isEmpty())return existing.getFirst();
        chronological(charge);
        check(value.signum()>0,"零元不产生模拟收付款流水");
        String voucher="SIM-"+UUID.randomUUID();
        db.update("INSERT INTO money_transaction(type,amount,channel,source_system,voucher,request_key,charge_id,original_money_id,reason,occurred_at,actor_id,simulated) VALUES(?,?,'模拟支付','SIMULATOR',?,?,?,?,?,?,?,1)",type,value,voucher,request,charge,original,reason,now(),actor);
        return db.queryForMap("SELECT * FROM money_transaction WHERE request_key=?",request);
    }
    Map<String,Object> payDeposit(Map<String,Object> appointment,long actor,String request) {
        var c=charge(number(appointment,"appointment_id"));check(c!=null&&prepaid(c),"该预约不适用模拟预付款");
        check("BOOKED".equals(appointment.get("status")),"预约已结束，不能支付");
        check(Set.of("PREPAY_PENDING","PREPAID","PAID").contains(c.get("status")),"当前状态不能预付");
        var result=event("PREPAYMENT",number(c,"charge_id"),amount(c,"prepayment_amount"),null,actor,request,"模拟预约预付款20%");
        db.update("UPDATE charge_order SET status='PREPAID',updated_by=?,updated_at=? WHERE charge_id=? AND status='PREPAY_PENDING'",actor,now(),c.get("charge_id"));return result;
    }
    Map<String,Object> payBalance(Map<String,Object> appointment,long actor,String request) {
        var c=charge(number(appointment,"appointment_id"));check(c!=null&&prepaid(c),"该预约不适用模拟尾款");
        check("BOOKED".equals(appointment.get("status"))&&"PASS".equals(appointment.get("precheck_result")),"请先完成现场专业核查");
        check(Set.of("PREPAID","PAID").contains(c.get("status")),"请先支付预付款");
        BigDecimal balance=money(amount(c,"receivable").subtract(amount(c,"prepayment_amount")));
        var result=event("COLLECTION",number(c,"charge_id"),balance,null,actor,request,"模拟接种尾款80%");
        db.update("UPDATE charge_order SET status='PAID',updated_by=?,updated_at=? WHERE charge_id=?",actor,now(),c.get("charge_id"));return result;
    }
    BigDecimal retained(Map<String,Object> c,String terminal,LocalDateTime starts,LocalDateTime at) {
        if(c==null||!prepaid(c))return BigDecimal.ZERO.setScale(2);
        boolean keep="NO_SHOW".equals(terminal)||("RESIDENT_CANCELLED".equals(terminal)&&!earlyCancellation(starts,at));
        if(!keep)return BigDecimal.ZERO.setScale(2);
        return db.queryForObject("SELECT COALESCE(SUM(amount),0) FROM money_transaction WHERE charge_id=? AND type='PREPAYMENT'",BigDecimal.class,c.get("charge_id"));
    }
    void settle(Map<String,Object> appointment,Map<String,Object> c,String terminal,String reason,LocalDateTime starts,LocalDateTime at,long actor) {
        long id=number(c,"charge_id");BigDecimal keep=retained(c,terminal,starts,at);boolean refunded=false;
        chronological(id);
        for(var paid:db.queryForList("SELECT * FROM money_transaction WHERE charge_id=? AND type IN ('PREPAYMENT','COLLECTION') FOR UPDATE",id)) {
            if("PREPAYMENT".equals(paid.get("type"))&&keep.signum()>0)continue;
            String type="PREPAYMENT".equals(paid.get("type"))?"PREPAY_REFUND":"REFUND";
            event(type,id,amount(paid,"amount"),number(paid,"money_id"),actor,"auto-refund-"+UUID.randomUUID(),reason+"；模拟退款");refunded=true;
        }
        String status=keep.signum()>0?"RETAINED":refunded?"REFUNDED":"VOID";
        db.update("UPDATE charge_order SET status=?,retained_amount=?,retained_reason=?,settled_at=?,final_receivable=?,refund_reason=?,updated_by=?,updated_at=? WHERE charge_id=?",status,keep,keep.signum()>0?terminal:null,at,keep,reason,actor,at,id);
    }
    private void chronological(long charge) {
        LocalDateTime created=db.queryForObject("SELECT created_at FROM charge_order WHERE charge_id=?",LocalDateTime.class,charge);
        LocalDateTime last=db.queryForObject("SELECT MAX(occurred_at) FROM money_transaction WHERE charge_id=?",LocalDateTime.class,charge);
        check(!now().isBefore(created)&&(last==null||!now().isBefore(last)),"当前演示时间早于该账单或资金记录，请将时间前移后再操作");
    }
    Map<String,Object> quote(Map<String,Object> appointment,LocalDateTime starts,LocalDateTime at) {
        var c=charge(number(appointment,"appointment_id"));BigDecimal keep=retained(c,"RESIDENT_CANCELLED",starts,at);
        BigDecimal paid=c==null?BigDecimal.ZERO:db.queryForObject("SELECT COALESCE(SUM(amount),0) FROM money_transaction WHERE charge_id=? AND type IN ('PREPAYMENT','COLLECTION')",BigDecimal.class,c.get("charge_id"));
        return Map.of("can_cancel","BOOKED".equals(appointment.get("status"))&&at.isBefore(starts),"paid",paid,"retained",keep,"refund",paid.subtract(keep),"cutoff",starts.minusHours(24),"server_time",at,"simulated",c!=null&&prepaid(c),"policy",c!=null&&prepaid(c)?TERMS:"原预约按旧版规则办理，未接种不收取消费");
    }
}
