package com.vaccine.workflow;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.scheduling.annotation.Scheduled;
import java.time.*;

@Service @RequiredArgsConstructor
public class ReminderTask {
    private final WorkflowSupport w;
    @Scheduled(initialDelayString="${vaccine.reminder-ms:3600000}",fixedDelayString="${vaccine.reminder-ms:3600000}")
    @Transactional public void remind() {
        w.lock();
        for(var c:w.jdbc().queryForList("SELECT c.*,r.birth_date FROM recipient_course c JOIN recipient r ON r.id=c.recipient_id JOIN immunization_program p ON p.id=c.program_id WHERE p.active=1")) {
            long recipient=w.id(c,"recipient_id"),vaccine=w.id(c,"vaccine_id");
            if(c.get("birth_date")==null||w.count("SELECT COUNT(*) FROM appointment WHERE recipient_id=? AND vaccine_id=? AND status=1",recipient,vaccine)>0)continue;
            var history=w.jdbc().queryForList("SELECT * FROM vaccination_record WHERE recipient_id=? AND vaccine_id=? AND valid=1 ORDER BY dose_number DESC LIMIT 1",recipient,vaccine);
            if(history.isEmpty())continue;
            var last=history.getFirst();int next=(int)w.id(last,"dose_number")+1;
            var doses=w.jdbc().queryForList("SELECT * FROM program_dose WHERE program_id=? AND dose_number=?",c.get("program_id"),next);if(doses.isEmpty())continue;
            var d=doses.getFirst();LocalDate due=w.date(last.get("actual_time")).plusDays(w.id(d,"min_interval_days"));
            LocalDate age=w.date(c.get("birth_date")).plusMonths(w.id(d,"min_age_months"));if(age.isAfter(due))due=age;
            if(d.get("max_age_months")!=null&&!LocalDate.now().isBefore(w.date(c.get("birth_date")).plusMonths(w.id(d,"max_age_months")+1)))continue;
            if(!due.isAfter(LocalDate.now().plusDays(7)))w.notice("dose:"+recipient+":"+c.get("program_id")+":"+next+":"+last.get("id"),recipient,null,"下一剂接种提醒","根据本系统内程序与记录，下一剂最早日期为"+due+"；请联系门诊核实适用性。");
        }
    }
}
