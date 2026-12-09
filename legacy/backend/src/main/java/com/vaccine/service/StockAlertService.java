package com.vaccine.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.vaccine.entity.Appointment;
import com.vaccine.entity.Shift;
import com.vaccine.entity.VaccineStock;
import com.vaccine.mapper.AppointmentMapper;
import com.vaccine.mapper.ShiftMapper;
import com.vaccine.mapper.VaccineStockMapper;
import com.vaccine.vo.ScanResultVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

/**
 * 库存预警定时扫描（需求 S-01 / 5.2）：
 * 每日 02:00 扫描全部机构库存——临期批次置预警（status 1→2）、过期批次封锁（status 1/2→3），
 * 过期批次若存在锁定预约：释放锁定（locked 回加 quantity）、关联待接种预约自动取消
 * （cancel_reason="疫苗批次过期"）、班次名额同步释放。
 * 手动触发接口复用同一扫描逻辑（机构端"立即扫描"）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StockAlertService {
    private final com.vaccine.workflow.WorkflowSupport workflow;

    private final VaccineStockMapper vaccineStockMapper;
    private final AppointmentMapper appointmentMapper;
    private final ShiftMapper shiftMapper;
    private final AppointmentLifecycleService appointmentLifecycleService;

    /** 临期预警天数（配置：vaccine.near-expiry-days） */
    @Value("${vaccine.near-expiry-days}")
    private int nearExpiryDays;

    /**
     * 扫描并处理库存预警（事务）。
     * 处理顺序：先过期封锁（含关联预约取消），后临期标记（两条件按有效期互斥）。
     * 锁顺序与预约/取消事务一致（shift → stock），避免死锁。
     */
    @Scheduled(cron = "${vaccine.alert-scan-cron:0 0 2 * * *}")
    @Transactional
    public ScanResultVO scan() {
        workflow.lock();
        return scanScope(null);
    }

    /** 手动扫描仅处理当前管理员所属机构；定时入口仍处理全局。 */
    @Transactional
    public ScanResultVO scanInstitution(Long institutionId) {
        workflow.lock();
        if (institutionId == null) {
            throw com.vaccine.common.BusinessException.badRequest("机构不能为空");
        }
        return scanScope(institutionId);
    }

    private ScanResultVO scanScope(Long institutionId) {
        LocalDate today = LocalDate.now();
        LocalDate nearDeadline = today.plusDays(nearExpiryDays);
        ScanResultVO result = new ScanResultVO();
        result.setScanDate(today);

        // 扫描是低频批处理，按主键预锁全部班次，统一 shift → appointment → stock 顺序。
        // 防止跨午夜提交、取消、确认或停诊使扫描使用过时的待接种列表。
        for (Shift shift : shiftMapper.selectList(new LambdaQueryWrapper<Shift>()
                .eq(institutionId != null, Shift::getInstitutionId, institutionId).orderByAsc(Shift::getShiftId))) {
            shiftMapper.selectByIdForUpdate(shift.getShiftId());
        }
        List<VaccineStock> expiredStocks = vaccineStockMapper.selectList(new LambdaQueryWrapper<VaccineStock>()
                .eq(institutionId != null, VaccineStock::getInstitutionId, institutionId)
                .in(VaccineStock::getStatus, 1, 2)
                .lt(VaccineStock::getExpiryDate, today)
                .orderByAsc(VaccineStock::getStockId));
        for (VaccineStock candidate : expiredStocks) {
            List<Appointment> pendings = appointmentMapper.selectPendingByStockForUpdate(candidate.getStockId());
            // 当前读：重复扫描在等待行锁后必须重新检查状态。
            VaccineStock stock = vaccineStockMapper.selectByIdForUpdate(candidate.getStockId());
            if (stock == null || !(Integer.valueOf(1).equals(stock.getStatus()) || Integer.valueOf(2).equals(stock.getStatus()))
                    || !stock.getExpiryDate().isBefore(today)) {
                continue;
            }
            for (Appointment appt : pendings) {
                appointmentLifecycleService.cancelLocked(appt, "疫苗批次过期");
                result.setCancelledAppointments(result.getCancelledAppointments() + 1);
            }
            vaccineStockMapper.update(null, new LambdaUpdateWrapper<VaccineStock>()
                    .eq(VaccineStock::getStockId, stock.getStockId())
                    .set(VaccineStock::getStatus, 3));
            result.setExpiredBlocked(result.getExpiredBlocked() + 1);
        }
        // 2. 临期标记：status=1 且 today <= expiry_date <= today+阈值 → status=2（仍可出库）
        int nearRows = vaccineStockMapper.update(null, new LambdaUpdateWrapper<VaccineStock>()
                .eq(institutionId != null, VaccineStock::getInstitutionId, institutionId)
                .eq(VaccineStock::getStatus, 1)
                .ge(VaccineStock::getExpiryDate, today)
                .le(VaccineStock::getExpiryDate, nearDeadline)
                .set(VaccineStock::getStatus, 2));
        result.setNearExpiryMarked(nearRows);

        if (result.getExpiredBlocked() > 0 || result.getNearExpiryMarked() > 0
                || result.getCancelledAppointments() > 0) {
            log.info("[库存扫描] {} 临期标记 {} 批，过期封锁 {} 批，自动取消预约 {} 条",
                    today, result.getNearExpiryMarked(), result.getExpiredBlocked(),
                    result.getCancelledAppointments());
        }
        return result;
    }
}
