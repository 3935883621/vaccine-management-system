package com.vaccine.workflow;

import com.vaccine.security.*;
import com.vaccine.dto.VaccineRequest;
import com.vaccine.service.SuperAdminService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.type.TypeReference;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

@Service @RequiredArgsConstructor
public class ReviewWorkflowService {
    private final WorkflowSupport w;
    private final ClinicalWorkflowService clinical;
    private final InventoryWorkflowService inventory;
    private final SuperAdminService superAdmin;
    private final ObjectMapper json;
    @Transactional public void review(long id,boolean approve,String note) throws Exception {
        w.lock();w.role(Role.SUPER_ADMIN);var r=w.one("SELECT * FROM workflow_request WHERE id=? FOR UPDATE",id);
        w.require("PENDING".equals(r.get("status")),"该申请已审核，请刷新");
        w.require(note!=null&&!note.isBlank()&&note.length()<=500,"请填写审核说明");
        w.require(!("SUPER_ADMIN".equals(r.get("submitted_role"))&&w.id(r,"submitted_by")==UserContext.userId()),"提交人与审核人须不同");
        Map<String,Object> p=json.readValue(r.get("payload").toString(),new TypeReference<>(){});
        if(approve) switch(r.get("kind").toString()) {
            case "SUPPLEMENT","CORRECTION" -> clinical.approveRecord(r,p);
            case "LOSS","STOCKTAKE","DESTROY" -> inventory.approveStock(r,p);
            case "VACCINE" -> {
                VaccineRequest req=json.convertValue(p,VaccineRequest.class);
                req.setManufacturerIds(List.of(w.id(r,"manufacturer_id")));
                if(r.get("target_id")==null) superAdmin.createVaccine(req);else {
                    req.setManufacturerIds(null);superAdmin.updateVaccine(w.id(r,"target_id"),req);
                }
            }
            case "RECALL" -> inventory.recall(w.id(r,"target_id"),r.get("reason").toString());
            default -> throw com.vaccine.common.BusinessException.badRequest("申请类型未知");
        }
        w.jdbc().update("UPDATE workflow_request SET status=?,reviewed_by=?,review_note=?,reviewed_at=NOW() WHERE id=?",approve?"APPROVED":"REJECTED",UserContext.userId(),note,id);
        // Only resident messages belong in the resident inbox; staff see request status in their workbench.
    }
}
