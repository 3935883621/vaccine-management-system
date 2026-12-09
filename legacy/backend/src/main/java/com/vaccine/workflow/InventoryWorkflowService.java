package com.vaccine.workflow;

import com.vaccine.security.*;
import com.vaccine.mapper.AppointmentMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDate;
import java.util.*;

@Service @RequiredArgsConstructor
public class InventoryWorkflowService {
    private final WorkflowSupport w;
    private final ClinicalWorkflowService clinical;
    private final AppointmentMapper appointments;

    @Transactional public long stockRequest(long stock,String kind,int quantity,String reason) {
        return stockRequest(stock,kind,quantity,reason,null);
    }
    @Transactional public long stockRequest(long stock,String kind,int quantity,String reason,List<String> codes) {
        w.lock();var s=w.one("SELECT * FROM vaccine_stock WHERE stock_id=?",stock);w.ownInstitution(w.id(s,"institution_id"));
        w.require(Set.of("STOCKTAKE","LOSS","DESTROY").contains(kind),"库存作业类型无效");
        w.require(quantity>=0&&quantity<=10000000&&(!"LOSS".equals(kind)||quantity>0),"数量无效");
        w.require(reason!=null&&!reason.isBlank()&&reason.length()<=500,"请填写原因");
        long version=w.count("SELECT COALESCE(MAX(id),0) FROM stock_event WHERE stock_id=?",stock);
        return clinical.request(kind,w.id(s,"institution_id"),null,stock,Map.of("quantity",quantity,"version",version,"codes",codes==null?List.of():codes),reason);
    }
    public void approveStock(Map<String,Object> request,Map<String,Object> p) {
        long stock=w.id(request,"target_id");var s=w.one("SELECT * FROM vaccine_stock WHERE stock_id=? FOR UPDATE",stock);
        w.require(w.count("SELECT COALESCE(MAX(id),0) FROM stock_event WHERE stock_id=?",stock)==((Number)p.get("version")).longValue(),"盘点/申请快照已变化，请重新核对后提交");
        w.require(w.id(s,"status")!=4,"已销毁库存不可直接调整");
        long quantity=((Number)p.get("quantity")).longValue(),available=w.id(s,"quantity"),locked=w.id(s,"locked_quantity");
        String kind=request.get("kind").toString();
        long result;
        if("STOCKTAKE".equals(kind)) {w.require(quantity>=locked,"实存少于已锁定量，请先处置关联预约");result=quantity-locked;}
        else if("DESTROY".equals(kind)) {
            w.require(locked==0,"请先释放关联预约");
            w.require(w.id(s,"status")==3||w.count("SELECT COUNT(*) FROM batch WHERE batch_id=? AND recalled=1",s.get("batch_id"))>0,"仅过期或召回库存可销毁");
            w.require(quantity==available,"销毁须核对全部剩余量");result=0;
        } else {w.require(quantity<=available,"损耗超出未锁定余额");result=available-quantity;}
        if(w.id(s,"unit_tracked")==1) {
            if("DESTROY".equals(kind)) {
                for(var u:w.jdbc().queryForList("SELECT id FROM vaccine_unit WHERE stock_id=? AND status='AVAILABLE'",stock)) unitEvent(w.id(u,"id"),"DESTROY",stock,null);
                w.jdbc().update("UPDATE vaccine_unit SET status='DESTROYED' WHERE stock_id=? AND status='AVAILABLE'",stock);
            } else if(result!=available) {
                List<?> codes=p.get("codes") instanceof List<?> list?list:List.of();
                long difference=Math.abs(result-available);
                w.require(codes.size()==difference&&new HashSet<>(codes).size()==difference,"逐支库存差异必须逐码核实，编码数量与实物差异相符");
                for(Object value:codes) {
                    w.require(value instanceof String&&!value.toString().isBlank()&&value.toString().length()<=128,"包装码无效");String code=value.toString();
                    if(result<available) {
                        var unit=w.one("SELECT id FROM vaccine_unit WHERE code=? AND stock_id=? AND status='AVAILABLE'",code,stock);
                        w.jdbc().update("UPDATE vaccine_unit SET status='LOST' WHERE id=?",unit.get("id"));unitEvent(w.id(unit,"id"),kind,stock,null);
                    } else {
                        long unit=w.insert("INSERT INTO vaccine_unit(code,stock_id,batch_id) VALUES(?,?,?)",code,stock,s.get("batch_id"));unitEvent(unit,"STOCKTAKE_FOUND",null,stock);
                    }
                }
            }
        }
        w.event(kind,"审批"+request.get("id")+"："+request.get("reason"));
        w.jdbc().update("UPDATE vaccine_stock SET quantity=?,status=IF(?='DESTROY',4,status) WHERE stock_id=?",result,kind,stock);
    }
    @Transactional public long transfer(long stock,long target,int quantity,String reason,List<String> codes) {
        w.lock();var s=w.one("SELECT * FROM vaccine_stock WHERE stock_id=?",stock);long from=w.id(s,"institution_id");w.ownInstitution(from);
        w.one("SELECT institution_id FROM institution WHERE institution_id=?",target);w.require(target!=from&&quantity>0&&quantity<=w.id(s,"quantity"),"目标机构或调拨数量无效");
        w.availableBatch(w.id(s,"batch_id"));w.require(w.id(s,"status")<=2,"库存不可调拨");
        w.require(reason!=null&&!reason.isBlank()&&reason.length()<=500,"请填写调拨原因");
        long id=w.insert("INSERT INTO stock_transfer(source_stock_id,from_institution,to_institution,quantity,reason,submitted_by) VALUES(?,?,?,?,?,?)",stock,from,target,quantity,reason,UserContext.userId());
        if(w.id(s,"unit_tracked")==1) {
            w.require(codes!=null&&codes.size()==quantity&&new HashSet<>(codes).size()==quantity,"请逐一扫描调拨包装码，数量须相符");
            for(String code:codes){var u=w.one("SELECT id FROM vaccine_unit WHERE code=? AND stock_id=? AND status='AVAILABLE'",code,stock);w.jdbc().update("INSERT INTO transfer_unit VALUES(?,?)",id,u.get("id"));}
        } else w.require(codes==null||codes.isEmpty(),"批次库存不提交逐支明细");
        return id;
    }
    @Transactional public void approveTransfer(long id,boolean approve) {
        w.lock();w.role(Role.SUPER_ADMIN);var t=w.one("SELECT * FROM stock_transfer WHERE id=?",id);
        w.require("PENDING".equals(t.get("status")),"调拨已审核");
        if(approve) {
            var s=w.one("SELECT * FROM vaccine_stock WHERE stock_id=?",t.get("source_stock_id"));w.availableBatch(w.id(s,"batch_id"));
            w.require(w.id(s,"status")<=2,"源库存状态已变化");
            if(w.id(s,"unit_tracked")==1) {
                var units=w.jdbc().queryForList("SELECT u.* FROM transfer_unit t JOIN vaccine_unit u ON u.id=t.unit_id WHERE t.transfer_id=? AND u.stock_id=? AND u.status='AVAILABLE'",id,s.get("stock_id"));
                w.require(units.size()==w.id(t,"quantity"),"调拨包装已被使用或转移，请重新申请");
                for(var u:units){w.jdbc().update("UPDATE vaccine_unit SET status='IN_TRANSIT' WHERE id=?",u.get("id"));unitEvent(w.id(u,"id"),"TRANSFER_OUT",w.id(s,"stock_id"),null);}
            }
            w.event("TRANSFER_OUT","调拨"+id);
            w.require(w.jdbc().update("UPDATE vaccine_stock SET quantity=quantity-? WHERE stock_id=? AND quantity>=?",t.get("quantity"),t.get("source_stock_id"),t.get("quantity"))==1,"未锁定余额不足");
        }
        w.jdbc().update("UPDATE stock_transfer SET status=?,reviewed_by=? WHERE id=?",approve?"IN_TRANSIT":"REJECTED",UserContext.userId(),id);
    }
    @Transactional public void receiveTransfer(long id,int quantity,boolean returning) {
        w.lock();var t=w.one("SELECT * FROM stock_transfer WHERE id=?",id);
        w.ownInstitution(w.id(t,returning?"from_institution":"to_institution"));
        w.require("IN_TRANSIT".equals(t.get("status")),"该调拨无待处理在途量");
        long remaining=w.id(t,"quantity")-w.id(t,"received_quantity")-w.id(t,"returned_quantity");
        w.require(quantity>0&&quantity<=remaining,"超出调拨剩余量");
        var s=w.one("SELECT * FROM vaccine_stock WHERE stock_id=?",t.get("source_stock_id"));
        w.event(returning?"TRANSFER_RETURN":"TRANSFER_IN","调拨"+id);
        long destination=w.id(s,"stock_id");
        if(returning) {
            w.require(w.id(s,"status")!=4,"源库存已销毁，不能回补，需先核对");
            w.jdbc().update("UPDATE vaccine_stock SET quantity=quantity+? WHERE stock_id=?",quantity,s.get("stock_id"));
        } else {
            w.availableBatch(w.id(s,"batch_id"));
            destination=w.insert("INSERT INTO vaccine_stock(institution_id,supply_id,batch_id,vaccine_id,manufacturer_id,batch_no,quantity,locked_quantity,production_date,expiry_date,status,transfer_id,unit_tracked) VALUES(?,?,?,?,?,?,?,0,?,?,?,?,?)",t.get("to_institution"),s.get("supply_id"),s.get("batch_id"),s.get("vaccine_id"),s.get("manufacturer_id"),s.get("batch_no"),quantity,s.get("production_date"),s.get("expiry_date"),s.get("status"),id,s.get("unit_tracked"));
        }
        if(w.id(s,"unit_tracked")==1) {
            var units=w.jdbc().queryForList("SELECT u.id FROM vaccine_unit u JOIN transfer_unit tu ON tu.unit_id=u.id WHERE tu.transfer_id=? AND u.status='IN_TRANSIT' ORDER BY u.id LIMIT "+quantity,id);
            w.require(units.size()==quantity,"在途逐支明细不符");
            for(var u:units){w.jdbc().update("UPDATE vaccine_unit SET status='AVAILABLE',stock_id=? WHERE id=?",destination,u.get("id"));unitEvent(w.id(u,"id"),returning?"TRANSFER_RETURN":"TRANSFER_IN",w.id(s,"stock_id"),destination);}
        }
        String field=returning?"returned_quantity":"received_quantity";
        w.jdbc().update("UPDATE stock_transfer SET "+field+"="+field+"+? WHERE id=?",quantity,id);
        w.jdbc().update("UPDATE stock_transfer SET status='CLOSED' WHERE id=? AND received_quantity+returned_quantity=quantity",id);
    }
    @Transactional public void supply(long id,String action,int quantity,String reason) {
        supply(id,action,quantity,reason,null,null);
    }
    @Transactional public void supply(long id,String action,int quantity,String reason,Long stockId,List<String> codes) {
        w.lock();var s=w.one("SELECT s.*,b.manufacturer_id FROM supply s JOIN batch b ON b.batch_id=s.batch_id WHERE s.supply_id=?",id);
        w.require(reason!=null&&!reason.isBlank()&&reason.length()<=500,"请填写处理原因");
        long total=w.id(s,"quantity"),received=w.id(s,"received_quantity"),rejected=w.id(s,"rejected_quantity");
        if("CANCEL".equals(action)) {
            w.role(Role.MANUFACTURER);w.require(w.id(s,"manufacturer_id")==UserContext.userId(),"非本厂供货");
            // Existing supply records mean already dispatched, and must follow return acknowledgement.
            w.require(w.id(s,"status")==5,"只有未发运草稿可直接撤销，已发运请拒收退回");
            w.jdbc().update("UPDATE supply SET status=3 WHERE supply_id=?",id);
        } else if("DISPATCH".equals(action)) {
            w.role(Role.MANUFACTURER);w.require(w.id(s,"manufacturer_id")==UserContext.userId()&&w.id(s,"status")==5,"只能发运本厂草稿");
            w.availableBatch(w.id(s,"batch_id"));
            long assigned=w.count("SELECT COALESCE(SUM(quantity-returned_quantity),0) FROM supply WHERE batch_id=? AND status NOT IN(3,5)",s.get("batch_id"));
            w.require(assigned+total<=w.id(w.one("SELECT production_quantity FROM batch WHERE batch_id=?",s.get("batch_id")),"production_quantity"),"发运将超出批次剩余可分配数量");
            w.jdbc().update("UPDATE supply SET status=1,supply_date=CURDATE() WHERE supply_id=?",id);
        } else if("REJECT".equals(action)) {
            w.ownInstitution(w.id(s,"institution_id"));w.require(w.id(s,"status")==1&&quantity>0&&quantity<=total-received-rejected,"拒收数量超出未收余量");
            w.jdbc().update("UPDATE supply SET rejected_quantity=rejected_quantity+?,status=IF(received_quantity+rejected_quantity>=quantity,4,status) WHERE supply_id=?",quantity,id);
            w.jdbc().update("INSERT INTO supply_return(supply_id,quantity,reason) VALUES(?,?,?)",id,quantity,reason);
        } else if("RETURN_RECEIVED".equals(action)) {
            w.ownInstitution(w.id(s,"institution_id"));
            var stock=w.one("SELECT * FROM vaccine_stock WHERE stock_id=? AND supply_id=? AND institution_id=?",stockId,id,s.get("institution_id"));
            w.require(stock.get("transfer_id")==null,"调拨库存应先按调拨路径退回，不能越过原交接链");
            w.require(quantity>0&&quantity<=w.id(stock,"quantity")&&w.id(stock,"status")!=4,"退货超出未锁定实物量");
            long ret=w.insert("INSERT INTO supply_return(supply_id,stock_id,quantity,reason) VALUES(?,?,?,?)",id,stockId,quantity,reason);
            if(w.id(stock,"unit_tracked")==1) {
                w.require(codes!=null&&codes.size()==quantity&&new HashSet<>(codes).size()==quantity,"请核对退货的真实包装码");
                for(String code:codes){var u=w.one("SELECT id FROM vaccine_unit WHERE code=? AND stock_id=? AND status='AVAILABLE'",code,stockId);w.jdbc().update("INSERT INTO supply_return_unit VALUES(?,?)",ret,u.get("id"));w.jdbc().update("UPDATE vaccine_unit SET status='RETURNING' WHERE id=?",u.get("id"));unitEvent(w.id(u,"id"),"RETURN_SUPPLY",stockId,null);}
            }
            w.event("RETURN_SUPPLY",reason+"；退货"+ret);
            w.jdbc().update("UPDATE vaccine_stock SET quantity=quantity-? WHERE stock_id=?",quantity,stockId);
        } else if("ACK_RETURN".equals(action)) {
            w.role(Role.MANUFACTURER);w.require(w.id(s,"manufacturer_id")==UserContext.userId(),"非本厂供货");
            // quantity is the return record ID for acknowledgement, not a user-controlled quota increment.
            var ret=w.one("SELECT * FROM supply_return WHERE id=? AND supply_id=?",quantity,id);
            w.require("RETURNING".equals(ret.get("status")),"退回已核实");
            w.jdbc().update("UPDATE supply_return SET status='RECEIVED' WHERE id=?",quantity);
            w.jdbc().update("UPDATE supply SET returned_quantity=returned_quantity+? WHERE supply_id=?",ret.get("quantity"),id);
            for(var u:w.jdbc().queryForList("SELECT unit_id FROM supply_return_unit WHERE return_id=?",quantity)) {w.jdbc().update("UPDATE vaccine_unit SET status='RETURNED' WHERE id=?",u.get("unit_id"));unitEvent(w.id(u,"unit_id"),"SUPPLIER_RECEIVED_RETURN",null,null);}
        } else throw com.vaccine.common.BusinessException.badRequest("未知供货动作");
        w.jdbc().update("INSERT INTO supply_event(supply_id,kind,quantity,reason,actor_id) VALUES(?,?,?,?,?)",id,action,quantity,reason,UserContext.userId());
    }
    @Transactional public long recall(long batch,String reason) {
        w.lock();w.role(Role.SUPER_ADMIN);w.one("SELECT batch_id FROM batch WHERE batch_id=?",batch);
        w.require(reason!=null&&!reason.isBlank()&&reason.length()<=500,"请输入召回原因");
        w.require(w.count("SELECT COUNT(*) FROM recall_order WHERE batch_id=? AND status='ACTIVE'",batch)==0,"已有生效召回");
        long id=w.insert("INSERT INTO recall_order(batch_id,reason,actor_id) VALUES(?,?,?)",batch,reason,UserContext.userId());
        // A durable restriction is committed together with all local cancellations under the write guard.
        w.jdbc().update("UPDATE batch SET recalled=1 WHERE batch_id=?",batch);
        for(var p:w.jdbc().queryForList("SELECT a.appointment_id FROM appointment a JOIN vaccine_stock s ON s.stock_id=a.stock_id WHERE s.batch_id=? AND a.status=1 ORDER BY a.appointment_id",batch))
            clinical.release(appointments.selectByIdForUpdate(w.id(p,"appointment_id")),"批次召回："+reason.substring(0,Math.min(reason.length(),80)),3);
        for(var r:w.jdbc().queryForList("SELECT id,recipient_id FROM vaccination_record WHERE valid=1 AND stock_id IN(SELECT stock_id FROM vaccine_stock WHERE batch_id=?)",batch))
            w.notice("recall:"+id+":"+r.get("id"),w.id(r,"recipient_id"),null,"接种批次随访通知","相关批次已发起召回，请联系接种机构了解具体安排。");
        return id;
    }
    @Transactional public void recallAction(long id,String note) {
        w.lock();long inst=w.institution();var r=w.one("SELECT * FROM recall_order WHERE id=?",id);
        w.require(w.count("SELECT COUNT(*) FROM vaccine_stock WHERE institution_id=? AND batch_id=?",inst,r.get("batch_id"))>0,"非本机构涉及批次");
        w.require(note!=null&&!note.isBlank()&&note.length()<=500,"请记录实物处置与联络情况");
        w.jdbc().update("INSERT INTO recall_action(recall_id,institution_id,note,actor_id) VALUES(?,?,?,?)",id,inst,note,UserContext.userId());
    }
    @Transactional public void closeRecall(long id,String conclusion) {
        w.lock();w.role(Role.SUPER_ADMIN);var r=w.one("SELECT * FROM recall_order WHERE id=?",id);
        w.require(conclusion!=null&&!conclusion.isBlank(),"请填写召回结论");
        w.require(w.count("SELECT COUNT(*) FROM vaccine_stock WHERE batch_id=? AND quantity+locked_quantity>0",r.get("batch_id"))==0,"仍有未处置实物库存");
        w.require(w.count("SELECT COUNT(*) FROM stock_transfer t JOIN vaccine_stock s ON s.stock_id=t.source_stock_id WHERE s.batch_id=? AND t.status='IN_TRANSIT'",r.get("batch_id"))==0,"仍有在途调拨");
        w.require(w.count("SELECT COUNT(*) FROM supply WHERE batch_id=? AND status<>3 AND quantity>received_quantity+returned_quantity",r.get("batch_id"))==0,"仍有未核实供货在途量");
        w.require(w.count("SELECT COUNT(*) FROM supply_return sr JOIN supply s ON s.supply_id=sr.supply_id WHERE s.batch_id=? AND sr.status='RETURNING'",r.get("batch_id"))==0,"仍有未核实的供应商退货在途量");
        w.jdbc().update("UPDATE recall_order SET status='CLOSED',conclusion=? WHERE id=?",conclusion,id);
        // Closing disposition does not restore a recalled batch to usable status.
    }
    @Transactional public void registerUnits(long stock,List<String> codes) {
        w.lock();var s=w.one("SELECT * FROM vaccine_stock WHERE stock_id=?",stock);w.ownInstitution(w.id(s,"institution_id"));w.availableBatch(w.id(s,"batch_id"));
        w.require(w.id(s,"locked_quantity")==0&&w.id(s,"unit_tracked")==0&&w.id(s,"status")<=2,"须在未锁定的批次库存上启用逐支管理");
        w.require(codes!=null&&codes.size()==w.id(s,"quantity")&&!codes.isEmpty()&&codes.size()<=10000,"须一次核对全部实物编码，数量与余额相符");
        w.require(new HashSet<>(codes).size()==codes.size(),"提交的包装码重复");
        for(String code:codes) {w.require(code!=null&&!code.isBlank()&&code.length()<=128,"包装码长度无效");long unit=w.insert("INSERT INTO vaccine_unit(code,stock_id,batch_id) VALUES(?,?,?)",code,stock,s.get("batch_id"));unitEvent(unit,"REGISTER",null,stock);}
        w.jdbc().update("UPDATE vaccine_stock SET unit_tracked=1 WHERE stock_id=?",stock);
    }
    private void unitEvent(long unit,String kind,Long from,Long to) {w.jdbc().update("INSERT INTO unit_event(unit_id,kind,from_stock,to_stock,actor_id) VALUES(?,?,?,?,?)",unit,kind,from,to,UserContext.userId());}
}
