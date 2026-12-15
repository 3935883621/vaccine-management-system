package com.vaccine.simple;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import java.time.*;
import java.util.*;
import static com.vaccine.simple.Input.check;

/** Daily fixed service periods; rooms share the clock, never their staff or stock reservations. */
@Component
public class ShiftTimetable {
    public static final int DURATION_MINUTES=60, GAP_MINUTES=15, RECOMMENDED_CAPACITY=8;
    private final List<LocalTime> starts;
    public ShiftTimetable(@Value("${simple.timetable-starts:09:00,10:15,11:30,14:00,15:15,16:30}") String configured) {
        starts=Arrays.stream(configured.split(",")).map(String::trim).map(LocalTime::parse).sorted().toList();
        check(!starts.isEmpty(),"课表至少需要一个时段");
        for(int i=0;i<starts.size();i++){
            var time=starts.get(i);check(time.getSecond()==0&&time.getNano()==0&&time.isBefore(LocalTime.of(23,0)),"课表须按整分钟配置且不能跨日");
            if(i>0)check(Duration.between(starts.get(i-1),time).toMinutes()>=DURATION_MINUTES+GAP_MINUTES,"课表班次60分钟，间隔至少15分钟");
        }
    }
    public boolean matches(LocalDateTime start,LocalDateTime end){return starts.contains(start.toLocalTime())&&end.equals(start.plusMinutes(DURATION_MINUTES));}
    public void validate(LocalDateTime start,LocalDateTime end){check(matches(start,end),"请选择课表固定时段：每班60分钟，班间至少15分钟");}
    public Map<String,Object> metadata(){return Map.of("duration_minutes",DURATION_MINUTES,"minimum_gap_minutes",GAP_MINUTES,"recommended_capacity",RECOMMENDED_CAPACITY,"timezone","Asia/Shanghai","slots",starts.stream().map(t->Map.of("start",t.toString(),"end",t.plusMinutes(DURATION_MINUTES).toString(),"label",t+"–"+t.plusMinutes(DURATION_MINUTES))).toList());}
}
