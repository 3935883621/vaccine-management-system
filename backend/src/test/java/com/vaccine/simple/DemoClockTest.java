package com.vaccine.simple;

import com.vaccine.common.BusinessException;
import org.junit.jupiter.api.Test;
import java.time.*;
import static org.junit.jupiter.api.Assertions.*;

class DemoClockTest {
    static class MutableClock extends Clock {
        Instant value=Instant.parse("2026-12-09T00:00:00Z");
        public ZoneId getZone(){return ZoneOffset.UTC;}
        public Clock withZone(ZoneId zone){return Clock.fixed(value,zone);}
        public Instant instant(){return value;}
    }
    @Test void freezesRunsRewindsAndRestoresWithoutChangingRealTime(){
        var real=new MutableClock();var clock=new DemoClock(true,real);
        assertEquals("2026-12-09T08:00",clock.now().toString());
        var target=LocalDateTime.parse("2050-01-01T09:30:00");
        clock.move(DemoClock.Mode.FROZEN,target);real.value=real.value.plusSeconds(90);
        assertEquals(target,clock.now());
        clock.move(DemoClock.Mode.RUNNING,target);real.value=real.value.plusSeconds(45);
        assertEquals(target.plusSeconds(45),clock.now());
        assertEquals(clock.instant(),clock.withZone(ZoneOffset.UTC).instant());
        clock.move(DemoClock.Mode.FROZEN,target.minusYears(30));assertEquals(2020,clock.today().getYear());
        clock.reset();assertEquals(LocalDateTime.ofInstant(real.value,ZoneId.of("Asia/Shanghai")),clock.now());
        assertEquals("REAL",clock.snapshot().get("mode"));assertEquals(4L,clock.snapshot().get("revision"));
    }
    @Test void disabledAndInvalidTargetsCannotChangeTime(){
        var clock=new DemoClock(false,new MutableClock());
        assertThrows(BusinessException.class,()->clock.move(DemoClock.Mode.FROZEN,LocalDateTime.of(2050,1,1,0,0)));
        assertEquals("REAL",clock.snapshot().get("mode"));
        var enabled=new DemoClock(true,new MutableClock());
        assertThrows(BusinessException.class,()->enabled.move(DemoClock.Mode.FROZEN,LocalDateTime.of(999,1,1,0,0)));
        assertEquals(0L,enabled.snapshot().get("revision"));
    }
}
