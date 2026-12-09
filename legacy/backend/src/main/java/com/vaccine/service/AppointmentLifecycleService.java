package com.vaccine.service;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.vaccine.common.BusinessException;
import com.vaccine.entity.Appointment;
import com.vaccine.entity.Shift;
import com.vaccine.entity.VaccineStock;
import com.vaccine.mapper.AppointmentMapper;
import com.vaccine.mapper.ShiftMapper;
import com.vaccine.mapper.VaccineStockMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 调用方须先锁定班次，再以当前读锁定预约；所有取消路径共享资源释放规则。 */
@Service
@RequiredArgsConstructor
public class AppointmentLifecycleService {
    private final com.vaccine.workflow.WorkflowSupport workflow;
    private final com.vaccine.workflow.ClinicalWorkflowService clinical;
    private final AppointmentMapper appointmentMapper;
    private final ShiftMapper shiftMapper;
    private final VaccineStockMapper stockMapper;

    @Transactional(propagation = Propagation.MANDATORY)
    public void cancelLocked(Appointment appointment, String reason) {
        workflow.lock();
        clinical.release(appointment, reason, 3);
    }
}
