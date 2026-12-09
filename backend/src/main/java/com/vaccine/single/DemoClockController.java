package com.vaccine.single;

import com.vaccine.common.BusinessException;
import com.vaccine.common.Result;
import com.vaccine.security.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDateTime;
import java.util.Map;
import static com.vaccine.single.Rules.*;

@RestController
@RequiredArgsConstructor
public class DemoClockController {
    private final DemoClock clock;
    private final JdbcTemplate db;
    // Public, read-only clock metadata lets login and all role pages share the same business time.
    @GetMapping("/api/demo-clock") public Result<?> current() {return Result.ok(clock.snapshot());}
    @RequireRole(Role.SUPER_ADMIN)
    @PutMapping("/api/demo-clock/control")
    @Transactional
    public Result<?> control(@RequestBody Map<String,Object> m) {
        if(UserContext.role()!=Role.SUPER_ADMIN)throw BusinessException.forbidden("仅超级管理员可以调整演示时间");
        // Serialize against booking, payment, clinical and closing transactions.
        db.queryForList("SELECT user_id FROM user_account WHERE role='SUPER_ADMIN' ORDER BY user_id LIMIT 1 FOR UPDATE");
        String action=text(m,"action",20);
        return switch(action) {
            case "SET" -> Result.ok(clock.move(DemoClock.Mode.valueOf(text(m,"mode",20)),time(m,"time")));
            case "PAUSE" -> Result.ok(clock.move(DemoClock.Mode.FROZEN,clock.now()));
            case "RESUME" -> Result.ok(clock.move(DemoClock.Mode.RUNNING,clock.now()));
            case "RESET" -> Result.ok(clock.move(DemoClock.Mode.REAL,null));
            case "SHIFT" -> {
                long seconds;
                try {seconds=Long.parseLong(text(m,"seconds",15));}catch(NumberFormatException e){throw BusinessException.badRequest("时间步长必须为整数秒");}
                check(seconds>=-315537897599L&&seconds<=315537897599L,"时间步长超出支持范围");
                LocalDateTime target=clock.now().plusSeconds(seconds);
                yield Result.ok(clock.move(DemoClock.Mode.FROZEN,target));
            }
            default -> throw BusinessException.badRequest("未知时间控制操作");
        };
    }
}
