package com.vaccine.workflow;

import com.vaccine.common.Result;
import com.vaccine.security.*;
import com.vaccine.service.InstitutionAdminService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.util.*;

@RestController @RequestMapping("/api/workflow") @RequiredArgsConstructor
@RequireRole({Role.USER,Role.INSTITUTION_ADMIN,Role.MANUFACTURER,Role.SUPER_ADMIN})
public class WorkflowController {
    private final WorkflowSupport w;
    private final RecipientProgramService recipients;
    private final ClinicalWorkflowService clinical;
    private final InventoryWorkflowService inventory;
    private final ReviewWorkflowService reviews;
    private final InstitutionAdminService admin;

    public record Reason(@NotBlank @Size(max=500) String reason) {}
    public record Decision(boolean approve,@NotBlank @Size(max=500) String note) {}
    public record Binding(@NotBlank @Size(max=50) String name,@NotBlank String documentType,@Size(max=50) String documentNo,@NotNull LocalDate birthDate,int gender,@NotBlank String relation,@NotBlank @Size(max=500) String evidence) {}
    public record RecordInput(@NotNull Long nurseId,@NotNull LocalDateTime actualTime,@NotBlank @Size(max=500) String reason,@NotBlank @Size(max=500) String evidence,Long recordId,boolean voidFact) {}
    public record Confirm(@NotNull Long nurseId,@Size(max=128) String code) {}
    public record Move(@Positive long targetShiftId,@NotBlank @Size(max=80) String reason) {}
    public record StockAction(@NotBlank String kind,@Min(0) @Max(10000000) int quantity,@NotBlank @Size(max=500) String reason,List<String> codes) {}
    public record Transfer(@Positive long targetInstitutionId,@Positive int quantity,@NotBlank @Size(max=500) String reason,List<String> codes) {}
    public record Amount(@Positive int quantity) {}
    public record SupplyAction(@NotBlank String action,@Min(0) int quantity,@NotBlank @Size(max=500) String reason,Long stockId,List<String> codes) {}
    public record Program(@Positive long vaccineId,@NotBlank @Size(max=50) String version,@NotBlank @Size(max=500) String source,boolean demonstration,@NotEmpty List<RecipientProgramService.Dose> doses) {}
    public record Codes(@NotEmpty List<@NotBlank @Size(max=128) String> codes) {}
    public record Adverse(@Positive long recordId,@NotNull LocalDateTime occurredAt,@NotBlank @Size(max=500) String description,@Size(max=500) String treatment,@Size(max=500) String referral) {}
    public record Follow(@NotBlank @Size(max=500) String treatment,@Size(max=500) String referral,boolean close) {}

    @GetMapping("/catalog") public Result<?> catalog() {
        if(UserContext.role()==Role.USER)return Result.ok(Map.of("institutions",w.jdbc().queryForList("SELECT institution_id id,name FROM institution")));
        var institutions=w.jdbc().queryForList("SELECT institution_id id,name FROM institution");
        List<Map<String,Object>> nurses=UserContext.role()==Role.INSTITUTION_ADMIN?w.jdbc().queryForList("SELECT nurse_id id,name FROM nurse WHERE institution_id=?",w.institution()):List.of();
        List<Map<String,Object>> shifts=UserContext.role()==Role.INSTITUTION_ADMIN?w.jdbc().queryForList("SELECT shift_id id,CONCAT(shift_date,' ',start_time,'—',end_time) name FROM shift WHERE institution_id=? AND status=1 AND TIMESTAMP(shift_date,start_time)>NOW()",w.institution()):List.of();
        List<Map<String,Object>> batches=UserContext.role()==Role.MANUFACTURER?w.jdbc().queryForList("SELECT batch_id id,batch_no name FROM batch WHERE manufacturer_id=?",UserContext.userId()):UserContext.role()==Role.SUPER_ADMIN?w.jdbc().queryForList("SELECT batch_id id,batch_no name FROM batch"):List.of();
        return Result.ok(Map.of("institutions",institutions,"nurses",nurses,"shifts",shifts,"batches",batches,"vaccines",w.jdbc().queryForList("SELECT vaccine_id id,name FROM vaccine")));
    }

    @GetMapping("/config") public Result<?> config() {return Result.ok(Map.of("serverTime",LocalDateTime.now(),"cancelDeadlineHours",clinical.cancelHours(),"noShowGraceMinutes",clinical.grace(),"observationMinutes",clinical.observationMinutes(),"legacyDemonstration",recipients.allowLegacy()));}
    @GetMapping("/recipients") public Result<?> recipients() {return Result.ok(recipients.recipients());}
    @PostMapping("/recipients/bind") public Result<?> bind(@Valid @RequestBody Binding r) {return Result.ok(recipients.bind(r.name(),r.documentType(),r.documentNo(),r.birthDate(),r.gender(),r.relation(),r.evidence()));}
    @PostMapping("/links/{id}/review") public Result<?> linkReview(@PathVariable long id,@Valid @RequestBody Decision r) {recipients.reviewLink(id,r.approve(),r.note());return Result.ok();}
    @DeleteMapping("/links/{id}") public Result<?> revoke(@PathVariable long id) {recipients.revoke(id);return Result.ok();}
    @GetMapping("/links") public Result<?> links() {w.role(Role.SUPER_ADMIN);return Result.ok(w.jdbc().queryForList("SELECT l.*,r.name,r.document_type,r.document_no,r.birth_date,r.self_user_id FROM recipient_link l JOIN recipient r ON r.id=l.recipient_id WHERE l.relation<>'SELF' ORDER BY l.id DESC LIMIT 500"));}
    @PostMapping("/programs") public Result<?> program(@Valid @RequestBody Program r) {return Result.ok(recipients.program(r.vaccineId(),r.version(),r.source(),r.demonstration(),r.doses()));}
    @GetMapping("/programs") public Result<?> programs() {w.role(Role.SUPER_ADMIN);return Result.ok(w.jdbc().queryForList("SELECT p.*,v.name vaccine_name FROM immunization_program p JOIN vaccine v ON v.vaccine_id=p.vaccine_id ORDER BY p.id DESC"));}
    @GetMapping("/programs/{id}/doses") public Result<?> doses(@PathVariable long id) {w.role(Role.SUPER_ADMIN);return Result.ok(w.jdbc().queryForList("SELECT * FROM program_dose WHERE program_id=? ORDER BY dose_number",id));}
    @PostMapping("/appointments/{id}/cancel") public Result<?> cancel(@PathVariable long id,@Valid @RequestBody Reason r) {clinical.cancel(id,r.reason());return Result.ok();}
    @PostMapping("/appointments/{id}/reschedule") public Result<?> move(@PathVariable long id,@Valid @RequestBody Move r) {return Result.ok(clinical.reschedule(id,r.targetShiftId(),r.reason()));}
    @PostMapping("/appointments/{id}/confirm") public Result<?> confirm(@PathVariable long id,@Valid @RequestBody Confirm r) {w.role(Role.INSTITUTION_ADMIN);return Result.ok(admin.confirmVaccination(id,r.nurseId(),r.code()));}
    @PostMapping("/appointments/{id}/supplement") public Result<?> supplement(@PathVariable long id,@Valid @RequestBody RecordInput r) {return Result.ok(clinical.requestRecord(id,null,false,r.nurseId(),r.actualTime(),r.reason(),r.evidence()));}
    @PostMapping("/appointments/{id}/correction") public Result<?> correction(@PathVariable long id,@Valid @RequestBody RecordInput r) {return Result.ok(clinical.requestRecord(id,r.recordId(),true,r.nurseId(),r.actualTime(),r.reason(),r.evidence(),r.voidFact()));}
    @GetMapping("/appointments") public Result<?> appointments() {
        long inst=w.institution();return Result.ok(w.jdbc().queryForList("SELECT a.*,r.name recipient_name,v.name vaccine_name,s.shift_date,s.start_time,s.end_time,vr.id record_id FROM appointment a LEFT JOIN recipient r ON r.id=a.recipient_id JOIN vaccine v ON v.vaccine_id=a.vaccine_id JOIN shift s ON s.shift_id=a.shift_id LEFT JOIN vaccination_record vr ON vr.appointment_id=a.appointment_id WHERE a.institution_id=? ORDER BY a.appointment_id DESC LIMIT 500",inst));
    }
    @GetMapping("/records") public Result<?> records() {
        if(UserContext.role()==Role.SUPER_ADMIN)return Result.ok(w.jdbc().queryForList("SELECT * FROM vaccination_record ORDER BY id DESC LIMIT 500"));
        return Result.ok(w.jdbc().queryForList("SELECT vr.*,r.name recipient_name FROM vaccination_record vr JOIN recipient r ON r.id=vr.recipient_id WHERE vr.institution_id=? ORDER BY vr.id DESC LIMIT 500",w.institution()));
    }
    @GetMapping("/requests") public Result<?> requests() {
        if(UserContext.role()==Role.SUPER_ADMIN) return Result.ok(w.jdbc().queryForList("SELECT * FROM workflow_request ORDER BY id DESC LIMIT 500"));
        if(UserContext.role()==Role.INSTITUTION_ADMIN)return Result.ok(w.jdbc().queryForList("SELECT * FROM workflow_request WHERE institution_id=? ORDER BY id DESC LIMIT 500",w.institution()));
        w.role(Role.MANUFACTURER);return Result.ok(w.jdbc().queryForList("SELECT * FROM workflow_request WHERE manufacturer_id=? ORDER BY id DESC LIMIT 500",UserContext.userId()));
    }
    @PostMapping("/requests/{id}/review") public Result<?> review(@PathVariable long id,@Valid @RequestBody Decision r) throws Exception {reviews.review(id,r.approve(),r.note());return Result.ok();}
    @GetMapping("/stocks") public Result<?> stocks() {
        long inst=w.institution();return Result.ok(w.jdbc().queryForList("SELECT s.*,v.name vaccine_name,b.recalled FROM vaccine_stock s JOIN vaccine v ON v.vaccine_id=s.vaccine_id JOIN batch b ON b.batch_id=s.batch_id WHERE s.institution_id=? ORDER BY s.stock_id DESC",inst));
    }
    @GetMapping("/stocks/{id}/events") public Result<?> events(@PathVariable long id) {var s=w.one("SELECT institution_id FROM vaccine_stock WHERE stock_id=?",id);w.ownInstitution(w.id(s,"institution_id"));return Result.ok(w.jdbc().queryForList("SELECT * FROM stock_event WHERE stock_id=? ORDER BY id",id));}
    @GetMapping("/stocks/{id}/lineage") public Result<?> lineage(@PathVariable long id) {
        w.ownInstitution(w.id(w.one("SELECT institution_id FROM vaccine_stock WHERE stock_id=?",id),"institution_id"));
        List<Map<String,Object>> chain=new ArrayList<>();Set<Long> visited=new HashSet<>();long current=id;
        while(current!=0) {
            w.require(visited.add(current)&&visited.size()<=100,"追溯链异常，请核实来源");
            var node=w.one("SELECT s.stock_id,s.batch_no,s.batch_id,s.supply_id,s.transfer_id,s.production_date,s.expiry_date,i.name institution_name,m.name manufacturer_name FROM vaccine_stock s JOIN institution i ON i.institution_id=s.institution_id JOIN manufacturer m ON m.manufacturer_id=s.manufacturer_id WHERE s.stock_id=?",current);
            chain.add(node);if(node.get("transfer_id")==null)break;
            current=w.id(w.one("SELECT source_stock_id FROM stock_transfer WHERE id=?",node.get("transfer_id")),"source_stock_id");
        }
        return Result.ok(chain);
    }
    @PostMapping("/stocks/{id}/request") public Result<?> stockRequest(@PathVariable long id,@Valid @RequestBody StockAction r) {return Result.ok(inventory.stockRequest(id,r.kind(),r.quantity(),r.reason(),r.codes()));}
    @PostMapping("/stocks/{id}/units") public Result<?> units(@PathVariable long id,@Valid @RequestBody Codes r) {inventory.registerUnits(id,r.codes());return Result.ok();}
    @GetMapping("/stocks/{id}/units") public Result<?> units(@PathVariable long id) {var s=w.one("SELECT institution_id FROM vaccine_stock WHERE stock_id=?",id);w.ownInstitution(w.id(s,"institution_id"));return Result.ok(w.jdbc().queryForList("SELECT * FROM vaccine_unit WHERE stock_id=?",id));}
    @PostMapping("/stocks/{id}/transfer") public Result<?> transfer(@PathVariable long id,@Valid @RequestBody Transfer r) {return Result.ok(inventory.transfer(id,r.targetInstitutionId(),r.quantity(),r.reason(),r.codes()));}
    @GetMapping("/transfers") public Result<?> transfers() {
        if(UserContext.role()==Role.SUPER_ADMIN)return Result.ok(w.jdbc().queryForList("SELECT * FROM stock_transfer ORDER BY id DESC LIMIT 500"));
        long inst=w.institution();return Result.ok(w.jdbc().queryForList("SELECT * FROM stock_transfer WHERE from_institution=? OR to_institution=? ORDER BY id DESC LIMIT 500",inst,inst));
    }
    @PostMapping("/transfers/{id}/review") public Result<?> reviewTransfer(@PathVariable long id,@Valid @RequestBody Decision r) {inventory.approveTransfer(id,r.approve());return Result.ok();}
    @PostMapping("/transfers/{id}/receive") public Result<?> receive(@PathVariable long id,@Valid @RequestBody Amount r) {inventory.receiveTransfer(id,r.quantity(),false);return Result.ok();}
    @PostMapping("/transfers/{id}/return") public Result<?> returnTransfer(@PathVariable long id,@Valid @RequestBody Amount r) {inventory.receiveTransfer(id,r.quantity(),true);return Result.ok();}
    @PostMapping("/supplies/{id}/action") public Result<?> supply(@PathVariable long id,@Valid @RequestBody SupplyAction r) {inventory.supply(id,r.action(),r.quantity(),r.reason(),r.stockId(),r.codes());return Result.ok();}
    @GetMapping("/supply-returns") public Result<?> returns() {
        if(UserContext.role()==Role.MANUFACTURER)return Result.ok(w.jdbc().queryForList("SELECT r.* FROM supply_return r JOIN supply s ON s.supply_id=r.supply_id JOIN batch b ON b.batch_id=s.batch_id WHERE b.manufacturer_id=? ORDER BY r.id DESC",UserContext.userId()));
        return Result.ok(w.jdbc().queryForList("SELECT r.* FROM supply_return r JOIN supply s ON s.supply_id=r.supply_id WHERE s.institution_id=? ORDER BY r.id DESC",w.institution()));
    }
    @PostMapping("/recalls/{batch}") @Transactional public Result<?> recall(@PathVariable long batch,@Valid @RequestBody Reason r) {
        if(UserContext.role()==Role.SUPER_ADMIN)return Result.ok(inventory.recall(batch,r.reason()));
        w.lock();w.role(Role.MANUFACTURER);w.one("SELECT batch_id FROM batch WHERE batch_id=? AND manufacturer_id=?",batch,UserContext.userId());
        return Result.ok(clinical.request("RECALL",null,UserContext.userId(),batch,Map.of(),r.reason()));
    }
    @GetMapping("/recalls") public Result<?> recalls() {
        if(UserContext.role()==Role.SUPER_ADMIN)return Result.ok(w.jdbc().queryForList("SELECT r.*,b.batch_no FROM recall_order r JOIN batch b ON b.batch_id=r.batch_id ORDER BY r.id DESC"));
        if(UserContext.role()==Role.MANUFACTURER)return Result.ok(w.jdbc().queryForList("SELECT r.*,b.batch_no FROM recall_order r JOIN batch b ON b.batch_id=r.batch_id WHERE b.manufacturer_id=? ORDER BY r.id DESC",UserContext.userId()));
        return Result.ok(w.jdbc().queryForList("SELECT DISTINCT r.*,b.batch_no FROM recall_order r JOIN batch b ON b.batch_id=r.batch_id JOIN vaccine_stock s ON s.batch_id=r.batch_id WHERE s.institution_id=? ORDER BY r.id DESC",w.institution()));
    }
    @GetMapping("/recalls/{id}/impact") public Result<?> impact(@PathVariable long id) {
        var r=w.one("SELECT batch_id FROM recall_order WHERE id=?",id);Object batch=r.get("batch_id");
        boolean global=UserContext.role()==Role.SUPER_ADMIN;
        long inst=global?0:w.institution();
        String scope=global?"":" AND s.institution_id="+inst;
        return Result.ok(Map.of("stocks",w.jdbc().queryForList("SELECT s.* FROM vaccine_stock s WHERE s.batch_id=?"+scope,batch),
            "records",w.jdbc().queryForList("SELECT vr.*,rp.name recipient_name FROM vaccination_record vr JOIN vaccine_stock s ON s.stock_id=vr.stock_id JOIN recipient rp ON rp.id=vr.recipient_id WHERE s.batch_id=?"+scope,batch),
            "actions",w.jdbc().queryForList("SELECT * FROM recall_action WHERE recall_id=?"+(global?"":" AND institution_id="+inst),id)));
    }
    @PostMapping("/recalls/{id}/action") public Result<?> recallAction(@PathVariable long id,@Valid @RequestBody Reason r) {inventory.recallAction(id,r.reason());return Result.ok();}
    @PostMapping("/recalls/{id}/close") public Result<?> closeRecall(@PathVariable long id,@Valid @RequestBody Reason r) {inventory.closeRecall(id,r.reason());return Result.ok();}
    @GetMapping("/observations") public Result<?> observations() {return Result.ok(w.jdbc().queryForList("SELECT o.*,r.name recipient_name FROM observation_record o JOIN vaccination_record v ON v.id=o.record_id JOIN recipient r ON r.id=v.recipient_id WHERE o.institution_id=? ORDER BY o.id DESC LIMIT 500",w.institution()));}
    @PostMapping("/observations/{id}/leave") public Result<?> leave(@PathVariable long id,@Valid @RequestBody Reason r) {clinical.leave(id,r.reason());return Result.ok();}
    @GetMapping("/adverse") public Result<?> adverse() {return Result.ok(w.jdbc().queryForList("SELECT * FROM adverse_event WHERE institution_id=? ORDER BY id DESC LIMIT 500",w.institution()));}
    @PostMapping("/adverse") public Result<?> adverse(@Valid @RequestBody Adverse r) {return Result.ok(clinical.adverse(r.recordId(),r.occurredAt(),r.description(),r.treatment(),r.referral()));}
    @PostMapping("/adverse/{id}/follow") public Result<?> follow(@PathVariable long id,@Valid @RequestBody Follow r) {clinical.follow(id,r.treatment(),r.referral(),r.close());return Result.ok();}
    @GetMapping("/notices") public Result<?> notices() {
        w.role(Role.USER);return Result.ok(w.jdbc().queryForList("SELECT n.*,rd.read_at FROM workflow_notice n LEFT JOIN notice_read rd ON rd.notice_id=n.id AND rd.user_id=? WHERE (n.user_id=? OR n.recipient_id IN(SELECT recipient_id FROM recipient_link WHERE user_id=? AND status='ACTIVE')) ORDER BY n.id DESC LIMIT 200",UserContext.userId(),UserContext.userId(),UserContext.userId()));
    }
    @PostMapping("/notices/{id}/read") @Transactional public Result<?> read(@PathVariable long id) {
        w.lock();w.role(Role.USER);var n=w.one("SELECT * FROM workflow_notice WHERE id=?",id);
        if(n.get("recipient_id")!=null)w.recipient(w.id(n,"recipient_id"));else w.require(w.id(n,"user_id")==UserContext.userId(),"非本人消息");
        w.jdbc().update("INSERT IGNORE INTO notice_read(notice_id,user_id) VALUES(?,?)",id,UserContext.userId());return Result.ok();
    }
}
