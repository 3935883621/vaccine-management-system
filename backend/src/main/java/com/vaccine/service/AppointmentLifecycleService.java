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
    private final AppointmentMapper appointmentMapper;
    private final ShiftMapper shiftMapper;
    private final VaccineStockMapper stockMapper;

    @Transactional(propagation = Propagation.MANDATORY)
    public void cancelLocked(Appointment appointment, String reason) {
        if (!Integer.valueOf(1).equals(appointment.getStatus())) {
            throw BusinessException.badRequest("预约状态已改变，请刷新后重试");
        }
        int stockRows = stockMapper.update(null, new LambdaUpdateWrapper<VaccineStock>()
                .eq(VaccineStock::getStockId, appointment.getStockId())
                .gt(VaccineStock::getLockedQuantity, 0)
                .setSql("quantity = quantity + 1")
                .setSql("locked_quantity = locked_quantity - 1"));
        int shiftRows = shiftMapper.update(null, new LambdaUpdateWrapper<Shift>()
                .eq(Shift::getShiftId, appointment.getShiftId())
                .gt(Shift::getCurrentCount, 0)
                .setSql("current_count = current_count - 1"));
        if (stockRows != 1 || shiftRows != 1) {
            throw BusinessException.badRequest("预约资源计数异常，操作已回滚");
        }
        appointment.setStatus(3);
        appointment.setCancelReason(reason);
        appointmentMapper.updateById(appointment);
    }
}
