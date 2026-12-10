package com.vaccine.single;

import com.vaccine.common.BusinessException;
import com.vaccine.common.Result;
import com.vaccine.security.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.LinkedHashMap;
import static com.vaccine.single.Rules.*;

@RestController
@RequiredArgsConstructor
public class DemoClockController {
    private final DemoClock clock;
    private final JdbcTemplate db;
    private final AppointmentExpiryService expiry;
    private final PlatformTransactionManager transactions;
    private final SingleSchema schema;
    // Public, read-only clock metadata lets login and all role pages share the same business time.
    @GetMapping("/api/demo-clock") public Result<?> current() {return Result.ok(snapshot());}
    private Map<String,Object> snapshot(){var state=new LinkedHashMap<>(clock.snapshot());long pending=schema.ready()?expiry.pendingCount():0;state.put("expiry_pending",pending);state.put("expiry_warning",pending>0?"仍有到期待处理预约，后台将重试；已过期预约不能付款":"");return state;}
    @RequireRole(Role.SUPER_ADMIN)
    @PutMapping("/api/demo-clock/control")
    public Result<?> control(@RequestBody Map<String,Object> m) {
        if(UserContext.role()!=Role.SUPER_ADMIN)throw BusinessException.forbidden("仅超级管理员可以调整演示时间");
        new TransactionTemplate(transactions).execute(status->move(m));
        // Global DB lock must be released before independent expiry transactions acquire it.
        expiry.sweep();return Result.ok(snapshot());
    }
    private Map<String,Object> move(Map<String,Object> m) {
        // Serialize against booking, payment, clinical and closing transactions.
        db.queryForList("SELECT user_id FROM user_account WHERE role='SUPER_ADMIN' ORDER BY user_id LIMIT 1 FOR UPDATE");
        String action=text(m,"action",20);
        return switch(action) {
            case "SET" -> clock.move(DemoClock.Mode.valueOf(text(m,"mode",20)),time(m,"time"));
            case "PAUSE" -> clock.move(DemoClock.Mode.FROZEN,clock.now());
            case "RESUME" -> clock.move(DemoClock.Mode.RUNNING,clock.now());
            case "RESET" -> clock.move(DemoClock.Mode.REAL,null);
            case "SHIFT" -> {
                long seconds;
                try {seconds=Long.parseLong(text(m,"seconds",15));}catch(NumberFormatException e){throw BusinessException.badRequest("时间步长必须为整数秒");}
                check(seconds>=-315537897599L&&seconds<=315537897599L,"时间步长超出支持范围");
                LocalDateTime target=clock.now().plusSeconds(seconds);
                yield clock.move(DemoClock.Mode.FROZEN,target);
            }
            default -> throw BusinessException.badRequest("未知时间控制操作");
        };
    }
}
