package com.vaccine.simple;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.Clock;
import java.time.LocalDateTime;

/** Ends only unhandled appointments; stock and the shift's manual service check remain untouched. */
@Service
public class AppointmentTimeoutService {
    private final JdbcTemplate db;
    private final Clock clock;
    private final TransactionTemplate transaction;
    public AppointmentTimeoutService(JdbcTemplate db,Clock clock,PlatformTransactionManager manager) {
        this.db=db;this.clock=clock;transaction=new TransactionTemplate(manager);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }
    public int sweep() {
        return transaction.execute(status->{
            db.queryForObject("SELECT user_id FROM user_account WHERE role='SUPER_ADMIN' FOR UPDATE",Long.class);
            LocalDateTime now=LocalDateTime.now(clock).withNano(0);
            return db.update("UPDATE appointment a JOIN shift s ON s.shift_id=a.shift_id SET a.status='UNHANDLED',a.termination_reason='班次已结束，尚未登记服务结果（非爽约）',a.timeout_at=? WHERE a.status='BOOKED' AND s.status='PUBLISHED' AND s.ends_at<=?",now,now);
        });
    }
}
