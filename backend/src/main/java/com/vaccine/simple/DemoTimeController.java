package com.vaccine.simple;

import com.vaccine.common.Result;
import com.vaccine.security.Role;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
@RequiredArgsConstructor
public class DemoTimeController {
    private final DemoClock clock;
    private final SimpleAccess access;
    @GetMapping("/api/business-time") public Result<?> businessTime() {
        access.allow(Role.SUPER_ADMIN,Role.NURSE,Role.RESIDENT,Role.SCHEDULER,Role.WAREHOUSE_ADMIN);
        var state=clock.snapshot();return Result.ok(Map.of("business_time",state.get("business_time"),"mode",state.get("mode")));
    }
    @GetMapping("/api/demo-clock") public Result<?> current() { access.allow(Role.SUPER_ADMIN);return Result.ok(clock.snapshot()); }
    private final AppointmentTimeoutService timeout;
    private final org.springframework.transaction.PlatformTransactionManager transactions;
    @PutMapping("/api/demo-clock/control") public Result<?> control(@RequestBody Map<String,Object> m) {
        access.allow(Role.SUPER_ADMIN);
        var result=new org.springframework.transaction.support.TransactionTemplate(transactions).execute(status->{
        access.lock();
        String action=Input.text(m,"action",20);
        return switch(action) {
            case "SET" -> {var mode=DemoClock.Mode.valueOf(Input.text(m,"mode",20));Input.check(mode!=DemoClock.Mode.REAL,"恢复真实时间请用RESET");yield clock.move(mode,Input.time(m,"time"));}
            case "RESET" -> clock.move(DemoClock.Mode.REAL,null);
            case "PAUSE" -> clock.move(DemoClock.Mode.FROZEN,clock.now());
            case "RESUME" -> clock.move(DemoClock.Mode.RUNNING,clock.now());
            case "SHIFT" -> {long seconds=Long.parseLong(Input.text(m,"seconds",15));Input.check(Math.abs(seconds)<=315360000L,"步长不能超过十年");yield clock.move(DemoClock.Mode.FROZEN,clock.now().plusSeconds(seconds));}
            default -> throw com.vaccine.common.BusinessException.badRequest("未知调时操作");
        };
        });
        timeout.sweep();
        return Result.ok(result);
    }
}
