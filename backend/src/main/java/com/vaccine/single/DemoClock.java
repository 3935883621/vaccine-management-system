package com.vaccine.single;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import static com.vaccine.single.Rules.check;

/** Application business time only. JWT, OS time and database audit timestamps remain real. */
@Component
public final class DemoClock extends Clock {
    enum Mode { REAL, FROZEN, RUNNING }
    private record State(Mode mode,LocalDateTime target,Instant anchor,long revision) {}
    private final boolean enabled;
    private final Clock real;
    private final String instance=java.util.UUID.randomUUID().toString();
    private final AtomicReference<State> state=new AtomicReference<>(new State(Mode.REAL,null,Instant.EPOCH,0));
    private static final DateTimeFormatter FORMAT=DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");
    @Autowired public DemoClock(@Value("${single.demo-clock-enabled:true}") boolean enabled) {this(enabled,Clock.systemUTC());}
    DemoClock(boolean enabled,Clock real) {this.enabled=enabled;this.real=real;}
    @Override public ZoneId getZone() {return Rules.ZONE;}
    @Override public Clock withZone(ZoneId zone) {
        if(zone.equals(getZone()))return this;
        return new Clock() {public ZoneId getZone(){return zone;}public Clock withZone(ZoneId value){return DemoClock.this.withZone(value);}public Instant instant(){return DemoClock.this.instant();}};
    }
    private Instant instant(State s,Instant actual) {
        if(!enabled||s.mode==Mode.REAL)return actual;
        Instant target=s.target.atZone(getZone()).toInstant();
        return s.mode==Mode.FROZEN?target:target.plus(Duration.between(s.anchor,actual));
    }
    @Override public Instant instant() {return instant(state.get(),real.instant());}
    public LocalDateTime now() {return LocalDateTime.ofInstant(instant(),getZone()).withNano(0);}
    public LocalDate today() {return now().toLocalDate();}
    public Map<String,Object> snapshot() {
        State s=state.get();Instant actual=real.instant();
        return Map.of("enabled",enabled,"mode",enabled?s.mode.name():"REAL","business_time",LocalDateTime.ofInstant(instant(s,actual),getZone()).withNano(0).format(FORMAT),"real_time",LocalDateTime.ofInstant(actual,getZone()).withNano(0).format(FORMAT),"timezone",getZone().getId(),"revision",s.revision,"instance_id",instance);
    }
    synchronized Map<String,Object> move(Mode mode,LocalDateTime target) {
        check(enabled,"演示时间控制已关闭");
        if(mode!=Mode.REAL)check(target!=null&&target.getYear()>=1000&&target.getYear()<=9999,"请选择1000年至9999年范围内的有效演示时间");
        State previous=state.get();state.set(new State(mode,target==null?null:target.withNano(0),real.instant(),previous.revision+1));return snapshot();
    }
    synchronized void reset() {State previous=state.get();state.set(new State(Mode.REAL,null,Instant.EPOCH,previous.revision+1));}
}
