package com.vaccine.single;

import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

@Component
@ConditionalOnProperty(prefix="single",name="expiry-scheduling-enabled",havingValue="true",matchIfMissing=true)
@RequiredArgsConstructor
public class AppointmentExpiryJob {
    private final AppointmentExpiryService expiry;
    private final SingleSchema schema;
    @EventListener(ApplicationReadyEvent.class) public void recover(){if(schema.ready())expiry.sweep();}
    @Scheduled(fixedDelayString="${single.expiry-scan-ms:5000}",initialDelayString="${single.expiry-scan-ms:5000}")
    public void scan(){if(schema.ready())expiry.sweep();}
}
