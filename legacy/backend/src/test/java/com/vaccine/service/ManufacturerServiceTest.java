package com.vaccine.service;

import com.vaccine.common.BusinessException;
import com.vaccine.dto.BatchRequest;
import com.vaccine.dto.SupplyRequest;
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

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ManufacturerServiceTest {
    @Mock VaccineMapper vaccineMapper;
    @Mock VaccineManufacturerMapper vaccineManufacturerMapper;
    @Mock BatchMapper batchMapper;
    @Mock ManufacturerMapper manufacturerMapper;
    @Mock SupplyMapper supplyMapper;
    @Mock InstitutionMapper institutionMapper;
    @Mock com.vaccine.workflow.WorkflowSupport workflow;
    @Mock com.vaccine.workflow.ClinicalWorkflowService clinical;
    @InjectMocks ManufacturerService service;

    private Batch batch;

    @BeforeEach
    void setUp() {
        UserContext.set(new UserContext.LoginPrincipal(1L, Role.MANUFACTURER));
        batch = new Batch();
        batch.setBatchId(10L);
        batch.setManufacturerId(1L);
        batch.setVaccineId(2L);
        batch.setProductionQuantity(100);
        batch.setProductionDate(LocalDate.now());
        batch.setExpiryDate(LocalDate.now().plusDays(30));
    }

    @AfterEach
    void clearContext() {
        UserContext.clear();
    }

    @Test
    void pendingAndReceivedSuppliesBothConsumeProductionQuota() {
        Supply pending = supply(60, 1);
        Supply received = supply(30, 2);
        received.setReceivedQuantity(30);
        when(batchMapper.selectByIdForUpdate(10L)).thenReturn(batch);
        when(supplyMapper.selectByBatchIdForUpdate(10L)).thenReturn(List.of(pending, received));

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.createSupply(request(11)));

        assertEquals(400, error.getCode());
        verify(supplyMapper, never()).insert(any(Supply.class));
    }

    @Test
    void exactRemainingQuotaCanBeSuppliedAfterLockingBatch() {
        when(batchMapper.selectByIdForUpdate(10L)).thenReturn(batch);
        when(supplyMapper.selectByBatchIdForUpdate(10L)).thenReturn(List.of(supply(90, 1)));
        when(institutionMapper.selectById(3L)).thenReturn(new Institution());

        assertEquals(10, service.createSupply(request(10)).getQuantity());

        var order = inOrder(batchMapper, supplyMapper);
        order.verify(batchMapper).selectByIdForUpdate(10L);
        order.verify(supplyMapper).selectByBatchIdForUpdate(10L);
        order.verify(supplyMapper).insert(any(Supply.class));
    }

    @Test
    void cumulativeQuotaUsesLongArithmetic() {
        batch.setProductionQuantity(Integer.MAX_VALUE);
        when(batchMapper.selectByIdForUpdate(10L)).thenReturn(batch);
        when(supplyMapper.selectByBatchIdForUpdate(10L))
                .thenReturn(List.of(supply(Integer.MAX_VALUE, 1), supply(1, 1)));

        assertThrows(BusinessException.class, () -> service.createSupply(request(1)));
        verify(supplyMapper, never()).insert(any(Supply.class));
    }

    @Test
    void suppliedBatchCannotChangeItsProductionSnapshot() {
        when(batchMapper.selectByIdForUpdate(10L)).thenReturn(batch);
        when(supplyMapper.selectByBatchIdForUpdate(10L)).thenReturn(List.of(supply(1, 1)));

        assertThrows(BusinessException.class, () -> service.updateBatch(10L, new BatchRequest()));
        verify(batchMapper, never()).updateById(any(Batch.class));
    }

    @Test
    void unsuppliedBatchCanStillBeEdited() {
        when(batchMapper.selectByIdForUpdate(10L)).thenReturn(batch);
        when(supplyMapper.selectByBatchIdForUpdate(10L)).thenReturn(List.of());
        when(vaccineMapper.selectById(2L)).thenReturn(new Vaccine());
        when(vaccineManufacturerMapper.selectCount(any())).thenReturn(1L);
        when(batchMapper.selectCount(any())).thenReturn(0L);
        BatchRequest edit = new BatchRequest();
        edit.setVaccineId(2L);
        edit.setBatchNo("NEW-BATCH");
        edit.setProductionDate(LocalDate.now());
        edit.setExpiryDate(LocalDate.now().plusDays(100));
        edit.setProductionQuantity(200);

        assertEquals(200, service.updateBatch(10L, edit).getProductionQuantity());
        verify(batchMapper).updateById(batch);
    }

    @Test
    void otherManufacturerCannotInspectQuotaOrSupplyBatch() {
        batch.setManufacturerId(9L);
        when(batchMapper.selectByIdForUpdate(10L)).thenReturn(batch);

        assertEquals(403, assertThrows(BusinessException.class,
                () -> service.createSupply(request(1))).getCode());
        assertEquals(403, assertThrows(BusinessException.class,
                () -> service.updateBatch(10L, new BatchRequest())).getCode());
        verifyNoInteractions(supplyMapper);
    }

    private SupplyRequest request(int quantity) {
        SupplyRequest req = new SupplyRequest();
        req.setBatchId(10L);
        req.setInstitutionId(3L);
        req.setQuantity(quantity);
        return req;
    }

    private Supply supply(int quantity, int status) {
        Supply supply = new Supply();
        supply.setQuantity(quantity);
        supply.setReceivedQuantity(0);
        supply.setStatus(status);
        return supply;
    }
}
