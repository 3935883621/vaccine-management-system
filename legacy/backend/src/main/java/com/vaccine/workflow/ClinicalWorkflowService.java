package com.vaccine.workflow;

import com.vaccine.entity.*;
import com.vaccine.dto.AppointmentRequest;
import com.vaccine.mapper.*;
import com.vaccine.security.*;
import com.vaccine.service.UserService;
import com.vaccine.vo.AppointmentVO;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.util.*;

@Service @RequiredArgsConstructor
public class ClinicalWorkflowService {
    private final WorkflowSupport w;
    private final RecipientProgramService programs;
    private final AppointmentMapper appointments;
    private final ObjectProvider<UserService> users;
    private final ObjectMapper json;
    @Value("${vaccine.no-show-grace-minutes:0}") int grace;
    @Value("${vaccine.observation-minutes:30}") int observationMinutes;
    @Value("${vaccine.cancel-deadline-hours:24}") int cancelHours;
    public int cancelHours() { return cancelHours; }
    public int grace() { return grace; }
    public int observationMinutes() { return observationMinutes; }

    public void ensureRecipient(Appointment a) {
        if(a.getRecipientId()==null) {
            w.jdbc().update("INSERT IGNORE INTO recipient(self_user_id,name,document_type,document_no,birth_date,gender) SELECT user_id,real_name,'ID_CARD',id_card,birth_date,gender FROM `user` WHERE user_id=?",a.getUserId());
            a.setRecipientId(w.id(w.one("SELECT id FROM recipient WHERE self_user_id=?",a.getUserId()),"id"));
            w.jdbc().update("UPDATE appointment SET recipient_id=? WHERE appointment_id=?",a.getRecipientId(),a.getAppointmentId());
        }
    }
    public void checkCompletion(Appointment a,LocalDateTime actual) {
        ensureRecipient(a);
        var stock=w.one("SELECT * FROM vaccine_stock WHERE stock_id=?",a.getStockId());
        var b=w.one("SELECT * FROM batch WHERE batch_id=?",stock.get("batch_id"));
        w.require(w.id(b,"recalled")==0,"批次已召回，不能接种");
        w.require(!actual.toLocalDate().isBefore(w.date(b.get("production_date")))&&!actual.toLocalDate().isAfter(w.date(stock.get("expiry_date"))),"实际接种日期不在批次有效范围");
        long done=w.count("SELECT COUNT(*) FROM vaccination_record WHERE recipient_id=? AND vaccine_id=? AND valid=1 AND dose_number>=?",a.getRecipientId(),a.getVaccineId(),a.getDoseNumber());
        w.require(done==0,"该剂次或后续剂次已有记录，请先复核");
        Long program=a.getProgramId();
        if(program!=null) {
            var previous=w.jdbc().queryForList("SELECT actual_time FROM vaccination_record WHERE recipient_id=? AND vaccine_id=? AND valid=1 AND dose_number=?",a.getRecipientId(),a.getVaccineId(),a.getDoseNumber()-1);
            programs.validateDose(a.getRecipientId(),program,a.getDoseNumber(),actual.toLocalDate(),previous.isEmpty()?null:w.date(previous.getFirst().get("actual_time")));
        }
    }
    public long saveRecord(Appointment a,Long nurseId,LocalDateTime actual,String source,String code) {
        // The schema stores DATETIME(0). Truncate, rather than let MySQL round into the next second.
        actual=actual.withNano(0);
        w.require(nurseId!=null,"请选择实际接种护士");
        var nurse=w.one("SELECT * FROM nurse WHERE nurse_id=? AND institution_id=?",nurseId,a.getInstitutionId());
        var stock=w.one("SELECT * FROM vaccine_stock WHERE stock_id=?",a.getStockId());
        var vaccine=w.one("SELECT * FROM vaccine WHERE vaccine_id=?",a.getVaccineId());
        var inst=w.one("SELECT * FROM institution WHERE institution_id=?",a.getInstitutionId());
        Long unit=null;
        if(w.id(stock,"unit_tracked")==1) {
            w.require(code!=null&&!code.isBlank(),"此库存实行逐支管理，请扫描实际包装码");
            unit=w.id(w.one("SELECT * FROM vaccine_unit WHERE code=? AND stock_id=? AND status='AVAILABLE' FOR UPDATE",code,a.getStockId()),"id");
        } else w.require(code==null||code.isBlank(),"该库存为批次管理，不能直接关联未经建档的码");
        long id=w.insert("INSERT INTO vaccination_record(appointment_id,recipient_id,vaccine_id,institution_id,stock_id,dose_number,actual_nurse_id,nurse_name,vaccine_name,institution_name,batch_no,expiry_date,doses_required,actual_time,recorded_by,source,program_id) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
            a.getAppointmentId(),a.getRecipientId(),a.getVaccineId(),a.getInstitutionId(),a.getStockId(),a.getDoseNumber(),nurseId,nurse.get("name"),vaccine.get("name"),inst.get("name"),stock.get("batch_no"),stock.get("expiry_date"),vaccine.get("doses_required"),actual,UserContext.userId(),source,a.getProgramId());
        if(unit!=null) {w.jdbc().update("UPDATE vaccine_unit SET status='CONSUMED',record_id=? WHERE id=?",id,unit);w.jdbc().update("INSERT INTO unit_event(unit_id,kind,from_stock,actor_id) VALUES(?,'CONSUMED',?,?)",unit,a.getStockId(),UserContext.userId());}
        if("NORMAL".equals(source)) w.jdbc().update("INSERT INTO observation_record(record_id,institution_id,started_at,expected_end,actor_id) VALUES(?,?,?,?,?)",id,a.getInstitutionId(),actual,actual.plusMinutes(observationMinutes),UserContext.userId());
        w.notice("vaccinated:"+id,a.getRecipientId(),null,"接种记录已生成","接种事实已登记，可在接种记录查看；请按门诊要求完成留观。");
        return id;
    }
    public void release(Appointment a,String reason,int status) {
        w.require(a.getStatus()==1,"仅待接种预约可结束");
        w.event(status==4?"NO_SHOW":"CANCEL",reason+"；预约"+a.getAppointmentId());
        int s=w.jdbc().update("UPDATE vaccine_stock SET quantity=quantity+1,locked_quantity=locked_quantity-1 WHERE stock_id=? AND locked_quantity>0",a.getStockId());
        int h=w.jdbc().update("UPDATE shift SET current_count=current_count-1 WHERE shift_id=? AND current_count>0",a.getShiftId());
        w.require(s==1&&h==1,"预约资源计数异常，操作回滚");
        w.jdbc().update("UPDATE appointment SET status=?,cancel_reason=? WHERE appointment_id=? AND status=1",status,reason,a.getAppointmentId());
        ensureRecipient(a);w.notice("end:"+a.getAppointmentId(),a.getRecipientId(),null,status==4?"预约已超时结束":"预约已取消",reason);
    }
    @Transactional public void cancel(long id,String reason) {
        w.lock();var a=appointments.selectByIdForUpdate(id);w.require(a!=null,"预约不存在");w.ownInstitution(a.getInstitutionId());
        w.require(reason!=null&&!reason.isBlank()&&reason.length()<=100,"请填写1至100字原因");release(a,reason,3);
    }
    @Transactional public AppointmentVO reschedule(long id,long target,String reason) {
        w.lock();var a=appointments.selectByIdForUpdate(id);w.require(a!=null,"预约不存在");w.ownInstitution(a.getInstitutionId());ensureRecipient(a);
        w.require(w.id(w.one("SELECT institution_id FROM shift WHERE shift_id=?",target),"institution_id")==a.getInstitutionId(),"首期只支持本机构内改约");
        w.require(!Objects.equals(a.getShiftId(),target),"请选择不同班次");
        release(a,"改约："+reason,3);
        // createForRecipient retains the real operator and uses the same transaction.
        var req=new AppointmentRequest();req.setRecipientId(a.getRecipientId());req.setVaccineId(a.getVaccineId());req.setShiftId(target);
        var result=users.getObject().createForRecipient(req,a.getUserId(),false);
        w.jdbc().update("UPDATE appointment SET previous_appointment_id=? WHERE appointment_id=?",id,result.getAppointmentId());return result;
    }
    @Transactional @Scheduled(initialDelayString="${vaccine.no-show-scan-ms:60000}",fixedDelayString="${vaccine.no-show-scan-ms:60000}")
    public int sweep() {
        w.lock();return sweepLocked(null);
    }
    public int sweepLocked(Long recipient) {
        var rows=w.jdbc().queryForList("SELECT a.appointment_id FROM appointment a JOIN shift s ON s.shift_id=a.shift_id WHERE a.status=1 AND TIMESTAMP(s.shift_date,s.end_time)<=? "+(recipient==null?"":"AND a.recipient_id=? ")+"ORDER BY a.appointment_id LIMIT 200",recipient==null?new Object[]{LocalDateTime.now().minusMinutes(grace)}:new Object[]{LocalDateTime.now().minusMinutes(grace),recipient});
        for(var row:rows) {var a=appointments.selectByIdForUpdate(w.id(row,"appointment_id"));if(a!=null&&a.getStatus()==1)release(a,"班次结束未登记接种；如已接种请申请补录",4);}return rows.size();
    }
    @Transactional public long requestRecord(long appointment,Long record,boolean correction,Long nurse,LocalDateTime actual,String reason,String evidence) {
        return requestRecord(appointment,record,correction,nurse,actual,reason,evidence,false);
    }
    @Transactional public long requestRecord(long appointment,Long record,boolean correction,Long nurse,LocalDateTime actual,String reason,String evidence,boolean voidFact) {
        w.lock();var a=appointments.selectByIdForUpdate(appointment);w.require(a!=null,"预约不存在");w.ownInstitution(a.getInstitutionId());ensureRecipient(a);
        w.require(actual!=null&&!actual.isAfter(LocalDateTime.now()),"实际接种时间不能在未来");
        w.require(reason!=null&&!reason.isBlank()&&reason.length()<=500&&evidence!=null&&!evidence.isBlank()&&evidence.length()<=500,"请填写原因和核实凭据");
        w.one("SELECT nurse_id FROM nurse WHERE nurse_id=? AND institution_id=?",nurse,a.getInstitutionId());
        w.require(w.count("SELECT COUNT(*) FROM workflow_request WHERE target_id=? AND kind IN ('SUPPLEMENT','CORRECTION') AND status='PENDING'",appointment)==0,"已有待审核申请");
        if(correction)w.one("SELECT id FROM vaccination_record WHERE id=? AND appointment_id=? AND valid=1",record,appointment);
        else w.require(w.count("SELECT COUNT(*) FROM vaccination_record WHERE appointment_id=?",appointment)==0,"已有接种记录，请使用更正");
        return request(correction?"CORRECTION":"SUPPLEMENT",a.getInstitutionId(),null,appointment,Map.of("nurseId",nurse,"actualTime",actual.toString(),"recordId",record==null?0:record,"evidence",evidence,"voidFact",voidFact),reason);
    }
    public long request(String kind,Long institution,Long manufacturer,Long target,Object payload,String reason) {
        try {return w.insert("INSERT INTO workflow_request(kind,institution_id,manufacturer_id,target_id,submitted_by,submitted_role,payload,reason) VALUES(?,?,?,?,?,?,?,?)",kind,institution,manufacturer,target,UserContext.userId(),UserContext.role().name(),json.writeValueAsString(payload),reason);}
        catch(com.fasterxml.jackson.core.JsonProcessingException e){throw new IllegalArgumentException(e);}
    }
    public void approveRecord(Map<String,Object> request,Map<String,Object> p) throws Exception {
        long appt=w.id(request,"target_id");var a=appointments.selectByIdForUpdate(appt);ensureRecipient(a);
        LocalDateTime actual=LocalDateTime.parse(p.get("actualTime").toString());
        w.require(!actual.isAfter(LocalDateTime.now()),"实际接种时间不能在未来");
        var sh=w.one("SELECT * FROM shift WHERE shift_id=?",a.getShiftId());
        w.require(actual.toLocalDate().equals(w.date(sh.get("shift_date"))),"实际日期与原预约不符，需线下核实后重新申请");
        if("CORRECTION".equals(request.get("kind"))) {
            var before=w.one("SELECT * FROM vaccination_record WHERE id=? AND appointment_id=? AND valid=1",p.get("recordId"),appt);
            w.require(w.count("SELECT COUNT(*) FROM vaccination_record WHERE recipient_id=? AND vaccine_id=? AND valid=1 AND dose_number>?",a.getRecipientId(),a.getVaccineId(),a.getDoseNumber())==0,"已有后续剂次，请先核实关联记录，不能直接更正");
            w.require(w.count("SELECT COUNT(*) FROM appointment WHERE recipient_id=? AND vaccine_id=? AND status=1 AND appointment_id<>?",a.getRecipientId(),a.getVaccineId(),appt)==0,"存在待接种续程，请先处置关联预约");
            if(Boolean.TRUE.equals(p.get("voidFact"))) {
                w.jdbc().update("UPDATE vaccination_record SET valid=0 WHERE id=?",before.get("id"));
                w.jdbc().update("UPDATE appointment SET status=3,cancel_reason='误确认事实已撤销；原扣减需库存盘点核实' WHERE appointment_id=?",appt);
                var after=w.one("SELECT * FROM vaccination_record WHERE id=?",before.get("id"));
                w.jdbc().update("INSERT INTO vaccination_revision(record_id,request_id,before_value,after_value,reason,actor_id) VALUES(?,?,?,?,?,?)",before.get("id"),request.get("id"),json.writeValueAsString(before),json.writeValueAsString(after),request.get("reason"),UserContext.userId());
                w.notice("void:"+request.get("id"),a.getRecipientId(),null,"接种记录已更正","原误确认已撤销，原记录保留审计；请与机构核实后续安排。");
                return;
            }
            // Hide only inside the transaction while revalidating the corrected fact.
            w.jdbc().update("UPDATE vaccination_record SET valid=0 WHERE id=?",before.get("id"));checkCompletion(a,actual);
            var n=w.one("SELECT name FROM nurse WHERE nurse_id=? AND institution_id=?",p.get("nurseId"),a.getInstitutionId());
            w.jdbc().update("UPDATE vaccination_record SET valid=1,actual_time=?,actual_nurse_id=?,nurse_name=? WHERE id=?",actual,p.get("nurseId"),n.get("name"),before.get("id"));
            var after=w.one("SELECT * FROM vaccination_record WHERE id=?",before.get("id"));
            w.jdbc().update("INSERT INTO vaccination_revision(record_id,request_id,before_value,after_value,reason,actor_id) VALUES(?,?,?,?,?,?)",before.get("id"),request.get("id"),json.writeValueAsString(before),json.writeValueAsString(after),request.get("reason"),UserContext.userId());
            w.jdbc().update("UPDATE appointment SET vaccination_time=? WHERE appointment_id=?",actual,appt);
            return;
        }
        w.require(w.count("SELECT COUNT(*) FROM vaccination_record WHERE appointment_id=?",appt)==0,"已有记录，不能重复补录");
        w.require(w.count("SELECT COUNT(*) FROM appointment WHERE recipient_id=? AND vaccine_id=? AND status=1 AND appointment_id<>?",a.getRecipientId(),a.getVaccineId(),appt)==0,"另有待接种预约，请先处置避免疗程冲突");
        checkCompletion(a,actual);w.event("SUPPLEMENT","补录审批"+request.get("id"));
        var stock=w.one("SELECT * FROM vaccine_stock WHERE stock_id=? FOR UPDATE",a.getStockId());
        w.require(w.id(stock,"unit_tracked")==0,"逐支库存补录需核实实际包装码，暂不自动过账");
        if(a.getStatus()==1) {
            w.require(w.jdbc().update("UPDATE vaccine_stock SET locked_quantity=locked_quantity-1 WHERE stock_id=? AND locked_quantity>0",a.getStockId())==1,"锁定计数异常");
            w.require(w.jdbc().update("UPDATE shift SET current_count=current_count-1 WHERE shift_id=? AND current_count>0",a.getShiftId())==1,"班次计数异常");
        } else {
            w.require(w.id(stock,"status")!=4,"原库存已销毁，需先进行账实核实，不能自动补录扣减");
            w.require(w.jdbc().update("UPDATE vaccine_stock SET quantity=quantity-1 WHERE stock_id=? AND quantity>0",a.getStockId())==1,"原实物余额不足，需先处理账实异常");
        }
        saveRecord(a,((Number)p.get("nurseId")).longValue(),actual,"SUPPLEMENT",null);
        w.jdbc().update("UPDATE appointment SET status=2,vaccination_time=? WHERE appointment_id=?",actual,appt);
    }
    public void decorate(AppointmentVO vo,Appointment a) {
        vo.setRecipientId(a.getRecipientId());
        if(a.getRecipientId()!=null)vo.setRecipientName(String.valueOf(w.one("SELECT name FROM recipient WHERE id=?",a.getRecipientId()).get("name")));
        var r=w.jdbc().queryForList("SELECT * FROM vaccination_record WHERE appointment_id=? AND valid=1",a.getAppointmentId());
        if(!r.isEmpty()) {var v=r.getFirst();vo.setRecordId(w.id(v,"id"));vo.setRecordSource(String.valueOf(v.get("source")));vo.setVaccineName((String)v.get("vaccine_name"));vo.setInstitutionName((String)v.get("institution_name"));vo.setNurseName(v.get("nurse_name")==null?"未知（旧记录未核实）":v.get("nurse_name").toString());vo.setVaccinationTime(w.time(v.get("actual_time")));vo.setDosesRequired((int)w.id(v,"doses_required"));}
        if(vo.getRecordId()!=null) {
            var obs=w.jdbc().queryForList("SELECT status,outcome FROM observation_record WHERE record_id=?",vo.getRecordId());
            if(!obs.isEmpty()){vo.setObservationStatus(obs.getFirst().get("status").toString());vo.setObservationOutcome((String)obs.getFirst().get("outcome"));}
        }
        if(a.getStatus()==1) {
            boolean can=LocalDateTime.now().isBefore(LocalDateTime.of(vo.getShiftDate(),vo.getStartTime()).minusHours(cancelHours));
            vo.setCanCancel(can);vo.setActionReason(can?"":"已过自行取消截止时间，请联系机构处理");
            LocalDateTime now=LocalDateTime.now();
            vo.setCanConfirm(!now.isBefore(LocalDateTime.of(vo.getShiftDate(),vo.getStartTime()))&&now.isBefore(LocalDateTime.of(vo.getShiftDate(),vo.getEndTime())));
        }
    }
    @Transactional public void leave(long id,String outcome) {
        w.lock();var r=w.one("SELECT * FROM observation_record WHERE id=?",id);w.ownInstitution(w.id(r,"institution_id"));
        w.require("OBSERVING".equals(r.get("status")),"留观已结束");
        w.require(outcome!=null&&!outcome.isBlank()&&outcome.length()<=500,"请记录实际离开情况");
        w.jdbc().update("UPDATE observation_record SET status='LEFT',left_at=NOW(),outcome=?,actor_id=? WHERE id=?",outcome,UserContext.userId(),id);
    }
    @Transactional public long adverse(long record,LocalDateTime occurred,String description,String treatment,String referral) {
        w.lock();var r=w.one("SELECT * FROM vaccination_record WHERE id=?",record);w.ownInstitution(w.id(r,"institution_id"));
        w.require(occurred!=null&&!occurred.isAfter(LocalDateTime.now())&&!occurred.isBefore(w.time(r.get("actual_time"))),"异常发生时间无效");
        w.require(description!=null&&!description.isBlank()&&description.length()<=500,"请输入异常描述");
        return w.insert("INSERT INTO adverse_event(record_id,institution_id,occurred_at,description,treatment,referral,actor_id) VALUES(?,?,?,?,?,?,?)",record,r.get("institution_id"),occurred,description,treatment,referral,UserContext.userId());
    }
    @Transactional public void follow(long id,String treatment,String referral,boolean close) {
        w.lock();var r=w.one("SELECT * FROM adverse_event WHERE id=?",id);w.ownInstitution(w.id(r,"institution_id"));
        w.require(treatment!=null&&!treatment.isBlank(),"请输入跟进记录");
        w.jdbc().update("UPDATE adverse_event SET treatment=?,referral=?,status=? WHERE id=?",treatment,referral,close?"CLOSED":"OPEN",id);
    }
}
