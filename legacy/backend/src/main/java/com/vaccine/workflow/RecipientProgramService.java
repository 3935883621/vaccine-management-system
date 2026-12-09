package com.vaccine.workflow;

import com.vaccine.security.*;
import com.vaccine.common.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.util.*;

@Service @RequiredArgsConstructor
public class RecipientProgramService {
    private final WorkflowSupport w;
    @Value("${vaccine.allow-legacy-demonstration:false}") boolean allowLegacy;
    public boolean allowLegacy() { return allowLegacy; }
    @Transactional public List<Map<String,Object>> recipients() {
        w.lock();w.role(Role.USER);w.self();
        return w.jdbc().queryForList("SELECT r.id,r.name,r.document_type,r.birth_date,r.gender,l.relation,l.status,l.id link_id FROM recipient_link l JOIN recipient r ON r.id=l.recipient_id WHERE l.user_id=? ORDER BY l.id",UserContext.userId());
    }
    @Transactional public long bind(String name,String documentType,String documentNo,LocalDate birth,int gender,String relation,String evidence) {
        w.lock();w.role(Role.USER);
        w.require(name!=null&&!name.isBlank()&&name.length()<=50,"姓名长度应为1至50");
        w.require(Set.of("ID_CARD","PASSPORT","BIRTH_CERTIFICATE","NONE").contains(documentType),"证件类型无效");
        w.require(birth!=null&&!birth.isAfter(LocalDate.now()),"请输入有效出生日期");
        w.require(gender==1||gender==2,"性别无效");
        w.require(Set.of("GUARDIAN","DELEGATE").contains(relation),"请选择监护或成人代办关系");
        w.require(evidence!=null&&!evidence.isBlank()&&evidence.length()<=500,"请填写关系核实依据");
        if("ID_CARD".equals(documentType)) InputRules.identity(documentNo,birth,gender);
        if("NONE".equals(documentType)) documentNo=null;
        else w.require(documentNo!=null&&!documentNo.isBlank()&&documentNo.length()<=50,"请输入有效证件号码");
        var matches=documentNo==null?List.<Map<String,Object>>of():w.jdbc().queryForList("SELECT * FROM recipient WHERE document_type=? AND document_no=?",documentType,documentNo);
        long id;
        if(matches.isEmpty()) id=w.insert("INSERT INTO recipient(name,document_type,document_no,birth_date,gender) VALUES(?,?,?,?,?)",name,documentType,documentNo,birth,gender);
        else {var r=matches.getFirst();w.require(name.equals(r.get("name"))&&birth.equals(w.date(r.get("birth_date"))),"档案信息不一致，请到机构核实");id=w.id(r,"id");}
        w.require(w.count("SELECT COUNT(*) FROM recipient_link WHERE recipient_id=? AND user_id=? AND status IN ('ACTIVE','PENDING')",id,UserContext.userId())==0,"已有有效关系或待审核申请");
        w.jdbc().update("INSERT INTO recipient_link(recipient_id,user_id,relation,status,evidence) VALUES(?,?,?,'PENDING',?) ON DUPLICATE KEY UPDATE relation=VALUES(relation),status='PENDING',evidence=VALUES(evidence),reviewed_by=NULL",id,UserContext.userId(),relation,evidence);
        return id;
    }
    @Transactional public void reviewLink(long link,boolean approve,String note) {
        w.lock();w.role(Role.SUPER_ADMIN);var r=w.one("SELECT * FROM recipient_link WHERE id=?",link);
        w.require("PENDING".equals(r.get("status")),"关系申请已处理");
        w.require(note!=null&&!note.isBlank(),"请记录身份和关系核实结论");
        w.jdbc().update("UPDATE recipient_link SET status=?,reviewed_by=?,evidence=CONCAT(LEFT(COALESCE(evidence,''),200),'；审核：',?) WHERE id=?",approve?"ACTIVE":"REJECTED",UserContext.userId(),note,link);
        w.notice("link:"+link+":"+approve,null,w.id(r,"user_id"),"受种者关系审核",approve?"关系已核实，可进行代约":"关系未通过审核，请核实资料");
    }
    @Transactional public void revoke(long link) {
        w.lock();var r=w.one("SELECT * FROM recipient_link WHERE id=?",link);
        if(UserContext.role()!=Role.SUPER_ADMIN) {w.role(Role.USER);w.require(w.id(r,"user_id")==UserContext.userId(),"只能解除本人关系");}
        w.require(!"SELF".equals(r.get("relation")),"本人关系不能解除");
        w.jdbc().update("UPDATE recipient_link SET status='REVOKED' WHERE id=?",link);
    }
    @Transactional public long program(long vaccine,String version,String source,boolean demonstration,List<Dose> doses) {
        w.lock();w.role(Role.SUPER_ADMIN);
        w.require(version!=null&&!version.isBlank()&&version.length()<=50,"请输入版本");
        w.require(source!=null&&!source.isBlank()&&source.length()<=500,"请输入已核对的规则来源");
        w.one("SELECT vaccine_id FROM vaccine WHERE vaccine_id=?",vaccine);
        w.require(doses!=null&&!doses.isEmpty()&&doses.size()<=20,"请配置1至20剂连续规则");
        for(int i=0;i<doses.size();i++) {Dose d=doses.get(i);w.require(d!=null,"剂次规则不能为空");w.require(d.doseNumber()==i+1&&d.minAgeMonths()>=0&&d.minIntervalDays()>=0&&(d.maxAgeMonths()==null||d.maxAgeMonths()>=d.minAgeMonths()),"程序剂次必须连续，年龄及间隔范围必须有效");}
        long id=w.insert("INSERT INTO immunization_program(vaccine_id,version,source,demonstration) VALUES(?,?,?,?)",vaccine,version,source,demonstration);
        for(var d:doses) w.jdbc().update("INSERT INTO program_dose(program_id,dose_number,min_age_months,max_age_months,min_interval_days) VALUES(?,?,?,?,?)",id,d.doseNumber(),d.minAgeMonths(),d.maxAgeMonths(),d.minIntervalDays());
        return id;
    }
    public record Dose(int doseNumber,int minAgeMonths,Integer maxAgeMonths,int minIntervalDays) {}
    /** Called under the workflow write lock, binds a stable program to the recipient course. */
    public int nextDose(long recipient,long vaccine,LocalDate day,int legacyDoses) {
        var history=w.jdbc().queryForList("SELECT * FROM vaccination_record WHERE recipient_id=? AND vaccine_id=? AND valid=1 ORDER BY dose_number DESC",recipient,vaccine);
        int next=history.isEmpty()?1:(int)w.id(history.getFirst(),"dose_number")+1;
        Long program=course(recipient,vaccine);
        if(program==null) {
            var candidates=w.jdbc().queryForList("SELECT id FROM immunization_program WHERE vaccine_id=? AND active=1 AND (demonstration=0 OR ?=1) ORDER BY id DESC LIMIT 1",vaccine,allowLegacy);
            if(!candidates.isEmpty()) {program=w.id(candidates.getFirst(),"id");w.jdbc().update("INSERT INTO recipient_course VALUES(?,?,?)",recipient,vaccine,program);}
        }
        if(program==null) {w.require(allowLegacy,"该疫苗尚无已核对免疫程序，请先由超管配置；本库无历史不代表从未接种");w.require(next<=legacyDoses,"已完成全部演示剂次");return next;}
        validateDose(recipient,program,next,day,history.isEmpty()?null:w.date(history.getFirst().get("actual_time")));
        return next;
    }
    public Long course(long recipient,long vaccine) {var r=w.jdbc().queryForList("SELECT program_id FROM recipient_course WHERE recipient_id=? AND vaccine_id=?",recipient,vaccine);return r.isEmpty()?null:w.id(r.getFirst(),"program_id");}
    public void validateDose(long recipient,long program,int dose,LocalDate day,LocalDate previous) {
        var p=w.one("SELECT * FROM immunization_program WHERE id=?",program);
        w.require(w.id(p,"active")==1,"程序已停用，需人工复核疗程");
        w.require(w.id(p,"demonstration")==0||allowLegacy,"演示程序不可用于当前模式");
        var rules=w.jdbc().queryForList("SELECT * FROM program_dose WHERE program_id=? AND dose_number=?",program,dose);
        w.require(!rules.isEmpty(),"已完成程序或该剂次规则未知，请人工核实");var r=rules.getFirst();
        LocalDate birth=w.date(w.one("SELECT birth_date FROM recipient WHERE id=?",recipient).get("birth_date"));
        w.require(birth!=null,"缺少出生日期，请先核实档案");
        w.require(!day.isBefore(birth.plusMonths(w.id(r,"min_age_months")))&&(r.get("max_age_months")==null||day.isBefore(birth.plusMonths(w.id(r,"max_age_months")+1))),"接种日期不符合适龄范围");
        w.require(dose==1||previous!=null,"缺少前一剂可信记录，需人工核实");
        w.require(previous==null||!day.isBefore(previous.plusDays(w.id(r,"min_interval_days"))),"与前一剂间隔不足");
    }
}
