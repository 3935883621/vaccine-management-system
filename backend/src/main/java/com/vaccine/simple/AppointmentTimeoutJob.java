package com.vaccine.simple;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name="simple.appointment-timeout-enabled",havingValue="true",matchIfMissing=true)
public class AppointmentTimeoutJob {
    private final AppointmentTimeoutService timeout;
    private final SimpleSchema schema;
    @EventListener(ApplicationReadyEvent.class)
    public void recover() { scan(); }
    @Scheduled(fixedDelayString="${simple.appointment-timeout-scan-ms:5000}")
    public void scan() {
        if(!schema.ready())return;
        try { timeout.sweep(); } catch(Exception e) { log.error("预约超时处理失败，将在下轮重试",e); }
    }
}
