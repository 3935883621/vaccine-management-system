package com.vaccine.simple;
import org.junit.jupiter.api.Test;
import java.time.*;
import static org.junit.jupiter.api.Assertions.*;
class ShiftTimetableTest {
    @Test void fixedPeriodsRequireSixtyMinutesAndExactStart(){
        var timetable=new ShiftTimetable("09:00,10:15,14:00");var start=LocalDateTime.of(2030,1,2,9,0);
        assertTrue(timetable.matches(start,start.plusMinutes(60)));
        assertFalse(timetable.matches(start,start.plusMinutes(59)));
        assertFalse(timetable.matches(start.plusSeconds(1),start.plusMinutes(60).plusSeconds(1)));
        assertFalse(timetable.matches(start.plusMinutes(1),start.plusMinutes(61)));
        assertEquals(8,timetable.metadata().get("recommended_capacity"));
    }
    @Test void configurationRejectsShortGapsDuplicatesAndCrossMidnight(){
        assertThrows(Exception.class,()->new ShiftTimetable("09:00,10:14"));
        assertThrows(Exception.class,()->new ShiftTimetable("09:00,09:00"));
        assertThrows(Exception.class,()->new ShiftTimetable("23:00"));
        assertThrows(Exception.class,()->new ShiftTimetable("09:00:01"));
        assertDoesNotThrow(()->new ShiftTimetable("10:15,09:00"));
    }
}
