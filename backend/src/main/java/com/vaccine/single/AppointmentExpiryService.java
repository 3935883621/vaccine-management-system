package com.vaccine.single;

import com.vaccine.common.BusinessException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Function;
import static com.vaccine.single.Rules.*;

/** System transitions never impersonate a logged-in user. Each expiry commits independently. */
@Service
public class AppointmentExpiryService {
    private static final Logger LOG=LoggerFactory.getLogger(AppointmentExpiryService.class);
    private final JdbcTemplate db;
    private final DemoClock clock;
    private final TransactionTemplate tx;
    private final int minutes;
    public AppointmentExpiryService(JdbcTemplate db,DemoClock clock,PlatformTransactionManager manager,@Value("${single.prepay-timeout-minutes:15}") int minutes){
        check(minutes>0&&minutes<=10080,"预付款时限配置须为1至10080分钟");this.db=db;this.clock=clock;this.minutes=minutes;tx=new TransactionTemplate(manager);tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }
    public int timeoutMinutes(){return minutes;}
    public long pendingCount(){return db.queryForObject("SELECT COUNT(*) FROM appointment a JOIN charge_order c ON c.appointment_id=a.appointment_id WHERE a.status='BOOKED' AND a.payment_deadline<=? AND c.status='PREPAY_PENDING' AND c.payment_policy=?",Long.class,clock.now(),SimulatedPaymentService.POLICY);}
    void lock(){db.queryForList("SELECT user_id FROM user_account WHERE role='SUPER_ADMIN' ORDER BY user_id LIMIT 1 FOR UPDATE");}
    void assignDeadline(long appointment,LocalDateTime start){
        LocalDateTime deadline=clock.now().plusMinutes(minutes);if(start.isBefore(deadline))deadline=start;
        db.update("UPDATE appointment a JOIN charge_order c ON c.appointment_id=a.appointment_id SET a.payment_deadline=? WHERE a.appointment_id=? AND c.payment_policy=? AND c.status='PREPAY_PENDING'",deadline,appointment,SimulatedPaymentService.POLICY);
    }
    boolean expireLocked(long id,LocalDateTime at){
        var rows=db.queryForList("SELECT a.*,c.charge_id,c.status charge_status,c.payment_policy FROM appointment a JOIN charge_order c ON c.appointment_id=a.appointment_id WHERE a.appointment_id=? FOR UPDATE",id);
        if(rows.isEmpty())return false;var a=rows.getFirst();
        if(!"BOOKED".equals(a.get("status"))||!"PREPAY_PENDING".equals(a.get("charge_status"))||!SimulatedPaymentService.POLICY.equals(a.get("payment_policy"))||a.get("payment_deadline")==null)return false;
        LocalDateTime deadline=db.queryForObject("SELECT payment_deadline FROM appointment WHERE appointment_id=?",LocalDateTime.class,id);if(at.isBefore(deadline))return false;
        long evidence=db.queryForObject("SELECT (SELECT COUNT(*) FROM money_transaction WHERE charge_id=?)+(SELECT COUNT(*) FROM vaccination_record WHERE appointment_id=?)",Long.class,a.get("charge_id"),id);
        if(evidence!=0){LOG.error("Unpaid appointment {} contains payment/clinical evidence; expiry skipped",id);return false;}
        db.update("UPDATE appointment SET status='PAYMENT_EXPIRED',cancel_reason='预付款超时未支付，预约已失效',result_at=?,operator_id=NULL,termination_source='SYSTEM_TIMEOUT' WHERE appointment_id=?",at,id);
        db.update("UPDATE charge_order SET status='VOID',final_receivable=0,retained_amount=0,retained_reason=NULL,settled_at=?,refund_reason='预付款超时未支付',updated_by=NULL,updated_source='SYSTEM_TIMEOUT',updated_at=? WHERE charge_id=?",at,at,a.get("charge_id"));
        return true;
    }
    void expireShiftLocked(long shift,LocalDateTime at){
        for(long id:db.queryForList("SELECT appointment_id FROM appointment WHERE shift_id=? AND status='BOOKED' AND payment_deadline<=?",Long.class,shift,at))expireLocked(id,at);
    }
    public int sweep(){
        int expired=0;long cursor=0;
        while(true){
            final long after=cursor;
            // Candidate reads must not establish a stale REPEATABLE READ snapshot in the caller's
            // booking transaction before it obtains the global serialization lock.
            var ids=Objects.requireNonNull(tx.execute(status->db.queryForList("SELECT a.appointment_id FROM appointment a JOIN charge_order c ON c.appointment_id=a.appointment_id WHERE a.appointment_id>? AND a.status='BOOKED' AND a.payment_deadline<=? AND c.status='PREPAY_PENDING' AND c.payment_policy=? ORDER BY a.appointment_id LIMIT 100",Long.class,after,clock.now(),SimulatedPaymentService.POLICY)));
            if(ids.isEmpty())break;
            for(long id:ids){cursor=id;try{Boolean done=tx.execute(status->{lock();return expireLocked(id,clock.now());});if(Boolean.TRUE.equals(done))expired++;}catch(RuntimeException e){LOG.error("Expiry failed for appointment {}; periodic scan will retry",id,e);}}
        }
        return expired;
    }
    private record PaymentResult(boolean expired,Map<String,Object> result){}
    public Map<String,Object> pay(long id,long resident,Function<LocalDateTime,Map<String,Object>> action){
        PaymentResult result=tx.execute(status->{
            lock();var rows=db.queryForList("SELECT resident_id,status FROM appointment WHERE appointment_id=? FOR UPDATE",id);check(!rows.isEmpty(),"预约不存在");check(number(rows.getFirst(),"resident_id")==resident,"只能支付本人预约");
            LocalDateTime at=clock.now();boolean expired=expireLocked(id,at)||"PAYMENT_EXPIRED".equals(rows.getFirst().get("status"));
            return expired?new PaymentResult(true,null):new PaymentResult(false,action.apply(at));
        });
        // Throw only after the expiry transaction committed, so the released seat is not rolled back.
        if(Objects.requireNonNull(result).expired)throw BusinessException.badRequest("预付款已超过支付期限，预约已失效，请重新预约");return result.result;
    }
}
