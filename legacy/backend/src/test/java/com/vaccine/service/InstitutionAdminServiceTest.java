package com.vaccine.service;

import com.vaccine.common.BusinessException;
import com.vaccine.dto.StockInRequest;
import com.vaccine.entity.*;
import com.vaccine.mapper.*;
import com.vaccine.security.Role;
import com.vaccine.security.UserContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class InstitutionAdminServiceTest {
    @Mock InstitutionAdminMapper institutionAdminMapper;
    @Mock InstitutionMapper institutionMapper;
    @Mock NurseMapper nurseMapper;
    @Mock ShiftMapper shiftMapper;
    @Mock VaccineStockMapper vaccineStockMapper;
    @Mock AppointmentMapper appointmentMapper;
    @Mock VaccineMapper vaccineMapper;
    @Mock ManufacturerMapper manufacturerMapper;
    @Mock SupplyMapper supplyMapper;
    @Mock BatchMapper batchMapper;
    @Mock UserMapper userMapper;
    @Mock com.vaccine.workflow.WorkflowSupport workflow;
    @Mock com.vaccine.workflow.ClinicalWorkflowService clinical;
    @InjectMocks InstitutionAdminService service;

    @BeforeEach
    void setUp() {
        UserContext.set(new UserContext.LoginPrincipal(1L, Role.INSTITUTION_ADMIN));
        InstitutionAdmin admin = new InstitutionAdmin();
        admin.setInstitutionId(3L);
        when(institutionAdminMapper.selectById(1L)).thenReturn(admin);
        ReflectionTestUtils.setField(service, "nearExpiryDays", 30);
        ReflectionTestUtils.setField(service, "lowStockThreshold", 10);
    }

    @AfterEach
    void clearContext() {
        UserContext.clear();
    }

    @Test
    void overviewAndAlertsCountOnlyUnexpiredUsableStock() {
        prepareStocks(List.of(stock(1, 3, 90), stock(2, 4, 0),
                stock(1, 100, -1), stock(2, 100, -1), stock(3, 100, 20), stock(4, 100, -1)));

        var overview = service.scheduleOverview();
        var alerts = service.listAlerts();

        assertEquals(7, overview.getVaccineSummaries().get(0).getTotalQuantity());
        assertTrue(overview.getVaccineSummaries().get(0).getLowStock());
        assertEquals(7, alerts.getLowStockVaccines().get(0).getTotalQuantity());
        assertEquals(1, overview.getNearExpiryStocks().size());
        assertEquals(1, alerts.getNearExpiryStocks().size());
        assertEquals(3, alerts.getExpiredStocks().size());
    }

    @Test
    void destroyedOnlyVaccineStillHasZeroStockAlertWithoutExpiryWarning() {
        prepareStocks(List.of(stock(4, 0, -1)));

        var overview = service.scheduleOverview();
        var alerts = service.listAlerts();

        assertEquals(0, overview.getLowStockVaccines().get(0).getTotalQuantity());
        assertEquals(0, alerts.getLowStockVaccines().get(0).getTotalQuantity());
        assertFalse(overview.getVaccineSummaries().get(0).getExpiredBlocked());
        assertTrue(overview.getNearExpiryStocks().isEmpty());
        assertTrue(alerts.getNearExpiryStocks().isEmpty());
        assertTrue(alerts.getExpiredStocks().isEmpty());
    }

    @Test
    void stockInLocksParentBeforeRereadingSupplyAndUsesLatestReceivedQuantity() {
        Supply stale = supply(0, 1);
        Supply current = supply(60, 1);
        Batch batch = batch();
        when(supplyMapper.selectById(4L)).thenReturn(stale);
        when(batchMapper.selectByIdForUpdate(10L)).thenReturn(batch);
        when(supplyMapper.selectByIdForUpdate(4L)).thenReturn(current);
        when(supplyMapper.update(isNull(), any())).thenReturn(1);
        StockInRequest req = new StockInRequest();
        req.setQuantity(40);

        var result = service.stockIn(4L, req);

        assertEquals(100, result.getReceivedQuantity());
        assertEquals(2, result.getStatus());
        var order = inOrder(batchMapper, supplyMapper, vaccineStockMapper);
        order.verify(supplyMapper).selectById(4L);
        order.verify(batchMapper).selectByIdForUpdate(10L);
        order.verify(supplyMapper).selectByIdForUpdate(4L);
        order.verify(supplyMapper).update(isNull(), any());
        order.verify(vaccineStockMapper).insert(argThat((VaccineStock stock) ->
                stock.getBatchId().equals(10L) && stock.getSupplyId().equals(4L)
                        && stock.getQuantity() == 40 && stock.getExpiryDate().equals(batch.getExpiryDate())));
    }

    @Test
    void concurrentCompletedSupplyIsRejectedAfterReread() {
        when(supplyMapper.selectById(4L)).thenReturn(supply(0, 1));
        when(batchMapper.selectByIdForUpdate(10L)).thenReturn(batch());
        when(supplyMapper.selectByIdForUpdate(4L)).thenReturn(supply(100, 2));
        StockInRequest req = new StockInRequest();
        req.setQuantity(1);

        assertThrows(BusinessException.class, () -> service.stockIn(4L, req));
        verifyNoInteractions(vaccineStockMapper);
    }

    private void prepareStocks(List<VaccineStock> stocks) {
        when(batchMapper.selectById(10L)).thenReturn(batch());
        when(vaccineStockMapper.selectList(any())).thenReturn(stocks);
        when(vaccineMapper.selectList(any())).thenReturn(List.of());
        when(manufacturerMapper.selectList(any())).thenReturn(List.of());
        when(shiftMapper.selectList(any())).thenReturn(List.of());
    }

    private VaccineStock stock(int status, int quantity, int expiryDays) {
        VaccineStock stock = new VaccineStock();
        stock.setStockId((long) status);
        stock.setBatchId(10L);
        stock.setVaccineId(2L);
        stock.setManufacturerId(1L);
        stock.setQuantity(quantity);
        stock.setLockedQuantity(0);
        stock.setStatus(status);
        stock.setExpiryDate(LocalDate.now().plusDays(expiryDays));
        return stock;
    }

    private Supply supply(int received, int status) {
        Supply supply = new Supply();
        supply.setSupplyId(4L);
        supply.setBatchId(10L);
        supply.setInstitutionId(3L);
        supply.setQuantity(100);
        supply.setReceivedQuantity(received);
        supply.setStatus(status);
        supply.setSupplyDate(LocalDate.now());
        return supply;
    }

    private Batch batch() {
        Batch batch = new Batch();
        batch.setBatchId(10L);
        batch.setVaccineId(2L);
        batch.setManufacturerId(1L);
        batch.setProductionDate(LocalDate.now());
        batch.setExpiryDate(LocalDate.now().plusDays(100));
        return batch;
    }
}
