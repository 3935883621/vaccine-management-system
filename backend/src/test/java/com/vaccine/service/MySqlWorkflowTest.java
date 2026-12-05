package com.vaccine.service;

import com.vaccine.common.BusinessException;
import com.vaccine.dto.*;
import com.vaccine.security.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.sql.DriverManager;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.*;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 显式启用 MYSQL_WORKFLOW_TEST=true；仅创建、重建、删除随机命名的隔离测试库。 */
@SpringBootTest(properties = "mybatis-plus.configuration.log-impl=org.apache.ibatis.logging.nologging.NoLoggingImpl")
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "MYSQL_WORKFLOW_TEST", matches = "true")
class MySqlWorkflowTest {
    private static final String DB = "vaccine_test_" + UUID.randomUUID().toString().replace("-", "");
    private static String serverUrl;
    private static String username;
    private static String password;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) throws Exception {
        var yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new ClassPathResource("application.yml"));
        var props = Objects.requireNonNull(yaml.getObject());
        username = System.getenv().getOrDefault("MYSQL_TEST_USER", props.getProperty("spring.datasource.username"));
        password = System.getenv().getOrDefault("MYSQL_TEST_PASSWORD", props.getProperty("spring.datasource.password"));
        serverUrl = System.getenv().getOrDefault("MYSQL_TEST_SERVER", "jdbc:mysql://localhost:3306/");
        try (var connection = DriverManager.getConnection(serverUrl, username, password);
             var statement = connection.createStatement()) {
            statement.execute("CREATE DATABASE `" + DB + "` CHARACTER SET utf8mb4");
        }
        registry.add("spring.datasource.url", () -> serverUrl + DB + "?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai");
        registry.add("spring.datasource.username", () -> username);
        registry.add("spring.datasource.password", () -> password);
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired javax.sql.DataSource dataSource;
    @Autowired UserService users;
    @Autowired InstitutionAdminService admin;
    @Autowired StockAlertService alerts;
    @Autowired MockMvc mvc;
    @Autowired JwtUtil jwt;
    @Autowired SuperAdminService superAdmin;
    @Autowired ManufacturerService manufacturer;
    @Autowired AuthService auth;

    @BeforeEach
    void fixture() throws Exception {
        try (var connection = dataSource.getConnection()) {
            ScriptUtils.executeSqlScript(connection, new FileSystemResource("../sql/01_schema.sql"));
        }
        jdbc.update("INSERT INTO institution(institution_id,name) VALUES(1,'test'),(2,'other')");
        jdbc.update("INSERT INTO institution_admin(admin_id,username,password,real_name,institution_id) VALUES(1,'admin','test','Admin',1),(2,'other','test','Other',2)");
        jdbc.update("INSERT INTO manufacturer(manufacturer_id,name,license_no,username,password) VALUES(1,'factory','license','factory','test')");
        jdbc.update("INSERT INTO vaccine(vaccine_id,name,type,doses_required) VALUES(1,'A','test',2),(2,'B','test',1)");
        jdbc.update("INSERT INTO vaccine_manufacturer VALUES(1,1),(2,1)");
        jdbc.update("INSERT INTO batch(batch_id,manufacturer_id,vaccine_id,batch_no,production_date,expiry_date,production_quantity) VALUES(1,1,1,'B1',CURDATE(),DATE_ADD(CURDATE(),INTERVAL 30 DAY),20),(2,1,2,'B2',CURDATE(),DATE_ADD(CURDATE(),INTERVAL 30 DAY),20)");
        jdbc.update("INSERT INTO supply(supply_id,batch_id,institution_id,quantity,supply_date) VALUES(1,1,1,20,CURDATE()),(2,2,1,20,CURDATE())");
        jdbc.update("INSERT INTO nurse(nurse_id,name,employee_no,institution_id) VALUES(1,'Nurse','N1',1)");
        for (long id = 1; id <= 12; id++) {
            jdbc.update("INSERT INTO `user`(user_id,username,password,real_name,id_card,gender) VALUES(?,?, 'test','Resident',?,1)", id, "u" + id, String.format("%018d", id));
        }
        jdbc.update("INSERT INTO shift(shift_id,nurse_id,institution_id,shift_date,start_time,end_time,max_appointments) VALUES(1,1,1,DATE_ADD(CURDATE(),INTERVAL 3 DAY),'09:00','10:00',20),(2,1,1,DATE_ADD(CURDATE(),INTERVAL 3 DAY),'09:30','10:30',20),(3,1,1,DATE_ADD(CURDATE(),INTERVAL 3 DAY),'10:00','11:00',20)");
        addStock(1, 1, 10, 30);
        asUser(1);
    }

    @AfterEach void clear() { UserContext.clear(); }

    @AfterAll static void dropTestDatabase() throws Exception {
        assertTrue(DB.matches("vaccine_test_[a-f0-9]{32}"));
        try (var connection = DriverManager.getConnection(serverUrl, username, password);
             var statement = connection.createStatement()) {
            statement.execute("DROP DATABASE `" + DB + "`");
        }
    }

    @Test void fefoCoversAppointmentDayAndRebookingRetainsHistory() {
        addStock(2, 1, 5, 1); // 当前未过期，但不能用于三天后的班次。
        var first = users.createAppointment(request(1, 1));
        assertEquals(1L, first.getStockId());
        users.cancelAppointment(first.getAppointmentId());
        var second = users.createAppointment(request(1, 1));
        assertNotEquals(first.getAppointmentId(), second.getAppointmentId());
        assertEquals(2, users.listMyAppointments().size());
        assertEquals(9, number("SELECT quantity FROM vaccine_stock WHERE stock_id=1"));
        assertEquals(1, number("SELECT locked_quantity FROM vaccine_stock WHERE stock_id=1"));
        assertEquals(1, number("SELECT current_count FROM shift WHERE shift_id=1"));
    }

    @Test void startedShiftsAndUncoveredDatesAreHiddenAndRejected() {
        jdbc.update("UPDATE shift SET shift_date=DATE_SUB(CURDATE(),INTERVAL 1 DAY) WHERE shift_id=1");
        jdbc.update("UPDATE vaccine_stock SET expiry_date=DATE_ADD(CURDATE(),INTERVAL 1 DAY)");
        assertTrue(users.listShifts(1L,1L).isEmpty());
        assertThrows(BusinessException.class, () -> users.createAppointment(request(1,1)));
        assertThrows(BusinessException.class, () -> users.createAppointment(request(1,2)));
        assertEquals(0, number("SELECT COUNT(*) FROM appointment"));
    }

    @Test void concurrentCrossShiftSameVaccineHasOnlyOnePending() throws Exception {
        var successes = concurrently(() -> { asUser(1); return users.createAppointment(request(1,1)); },
                () -> { asUser(1); return users.createAppointment(request(1,3)); });
        assertEquals(1, successes);
        assertEquals(1, number("SELECT COUNT(*) FROM appointment WHERE status=1"));
    }

    @Test void concurrentOverlappingDifferentVaccinesHasOnlyOnePending() throws Exception {
        addStock(2,2,10,30);
        assertEquals(1, concurrently(() -> { asUser(1); return users.createAppointment(request(1,1)); },
                () -> { asUser(1); return users.createAppointment(request(2,2)); }));
    }

    @Test void adjacentShiftsAreAllowed() {
        addStock(2,2,10,30);
        users.createAppointment(request(1,1));
        users.createAppointment(request(2,3));
        assertEquals(2, number("SELECT COUNT(*) FROM appointment WHERE status=1"));
    }

    @Test void concurrentBookingsNeverOversell() throws Exception {
        jdbc.update("UPDATE vaccine_stock SET quantity=2");
        List<Callable<Object>> tasks = new ArrayList<>();
        for (long user = 1; user <= 12; user++) {
            long id = user;
            tasks.add(() -> { asUser(id); return users.createAppointment(request(1, id % 2 == 0 ? 1 : 3)); });
        }
        assertEquals(2, concurrently(tasks));
        assertEquals(0, number("SELECT quantity FROM vaccine_stock WHERE stock_id=1"));
        assertEquals(2, number("SELECT locked_quantity FROM vaccine_stock WHERE stock_id=1"));
        assertEquals(2, number("SELECT SUM(current_count) FROM shift"));
    }

    @Test void repeatedConcurrentCancellationReleasesOnlyOnce() throws Exception {
        long id = users.createAppointment(request(1,1)).getAppointmentId();
        assertEquals(1, concurrently(() -> { asUser(1); users.cancelAppointment(id); return null; },
                () -> { asUser(1); users.cancelAppointment(id); return null; }));
        assertEquals(10, number("SELECT quantity FROM vaccine_stock WHERE stock_id=1"));
        assertEquals(0, number("SELECT locked_quantity FROM vaccine_stock WHERE stock_id=1"));
        assertEquals(0, number("SELECT current_count FROM shift WHERE shift_id=1"));
    }

    @Test void confirmationChecksTimeExpiryAndIsIdempotent() throws Exception {
        long id = users.createAppointment(request(1,1)).getAppointmentId();
        asAdmin();
        assertThrows(BusinessException.class, () -> admin.confirmVaccination(id));
        makeShiftCurrent();
        jdbc.update("UPDATE vaccine_stock SET expiry_date=DATE_SUB(CURDATE(),INTERVAL 1 DAY)");
        assertThrows(BusinessException.class, () -> admin.confirmVaccination(id));
        jdbc.update("UPDATE vaccine_stock SET expiry_date=CURDATE()");
        assertEquals(1, concurrently(() -> { asAdmin(); return admin.confirmVaccination(id); },
                () -> { asAdmin(); return admin.confirmVaccination(id); }));
        asUser(1);
        assertEquals(1, users.listVaccinationRecords().size());
        assertNotNull(users.listVaccinationRecords().get(0).getVaccinationTime());
        assertEquals(9, number("SELECT quantity FROM vaccine_stock WHERE stock_id=1"));
        assertEquals(0, number("SELECT locked_quantity FROM vaccine_stock WHERE stock_id=1"));
        assertEquals(0, number("SELECT current_count FROM shift WHERE shift_id=1"));
    }

    @Test void stopAndExpiryScanCancelOnlyOnceAndKeepStockBlocked() throws Exception {
        users.createAppointment(request(1,1));
        jdbc.update("UPDATE vaccine_stock SET expiry_date=DATE_SUB(CURDATE(),INTERVAL 1 DAY)");
        var stop = shiftRequest(3);
        assertEquals(2, concurrently(() -> { asAdmin(); return admin.updateShift(1L,stop); }, alerts::scan));
        assertEquals(3, number("SELECT status FROM appointment"));
        assertEquals(3, number("SELECT status FROM vaccine_stock WHERE stock_id=1"));
        assertEquals(10, number("SELECT quantity FROM vaccine_stock WHERE stock_id=1"));
        assertEquals(0, number("SELECT locked_quantity FROM vaccine_stock WHERE stock_id=1"));
        assertEquals(0, number("SELECT current_count FROM shift WHERE shift_id=1"));
        assertEquals(0, alerts.scan().getCancelledAppointments());
        asAdmin();
        admin.destroyStock(1L);
        assertEquals(4, number("SELECT status FROM vaccine_stock WHERE stock_id=1"));
        assertEquals(0, number("SELECT quantity FROM vaccine_stock WHERE stock_id=1"));
    }

    @Test void confirmAndStopRaceHasOneTerminalOutcome() throws Exception {
        long id = users.createAppointment(request(1,1)).getAppointmentId();
        makeShiftCurrent();
        ShiftRequest stop = shiftRequest(3);
        stop.setShiftDate(LocalDate.now()); stop.setStartTime(LocalTime.MIN); stop.setEndTime(LocalTime.MAX.withNano(0));
        concurrently(() -> { asAdmin(); return admin.confirmVaccination(id); },
                () -> { asAdmin(); return admin.updateShift(1L, stop); });
        int state = number("SELECT status FROM appointment");
        assertTrue(state == 2 || state == 3);
        assertEquals(state == 2 ? 9 : 10, number("SELECT quantity FROM vaccine_stock WHERE stock_id=1"));
        assertEquals(0, number("SELECT locked_quantity FROM vaccine_stock WHERE stock_id=1"));
        assertEquals(0, number("SELECT current_count FROM shift WHERE shift_id=1"));
    }

    @Test void historicalShiftCannotBeMovedAndBadResourceCountsRollback() {
        long id = users.createAppointment(request(1,1)).getAppointmentId();
        asAdmin();
        ShiftRequest changed = shiftRequest(1); changed.setShiftDate(LocalDate.now().plusDays(4));
        assertThrows(BusinessException.class, () -> admin.updateShift(1L,changed));
        jdbc.update("UPDATE shift SET current_count=0 WHERE shift_id=1");
        asUser(1);
        assertThrows(BusinessException.class, () -> users.cancelAppointment(id));
        assertEquals(9, number("SELECT quantity FROM vaccine_stock WHERE stock_id=1"));
        assertEquals(1, number("SELECT locked_quantity FROM vaccine_stock WHERE stock_id=1"));
        assertEquals(1, number("SELECT status FROM appointment"));
    }

    @Test void authenticationRolesAndOwnershipAreEnforced() throws Exception {
        mvc.perform(get("/api/user/vaccines")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/super-admin/vaccines").header("Authorization", "Bearer " + jwt.generateToken(1L,Role.USER)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/super-admin/vaccines").header("Authorization", "Bearer " + jwt.generateToken(1L,Role.SUPER_ADMIN)))
                .andExpect(status().isOk());
        asUser(1); long id = users.createAppointment(request(1,1)).getAppointmentId();
        asUser(2); assertThrows(BusinessException.class, () -> users.cancelAppointment(id));
        UserContext.set(new UserContext.LoginPrincipal(2L, Role.INSTITUTION_ADMIN));
        assertThrows(BusinessException.class, () -> admin.confirmVaccination(id));
    }

    @Test void fullSupplyChainRegistrationPartialStockInAndTrace() {
        var institutionRequest = new RegisterInstitutionRequest();
        institutionRequest.setName("New Clinic"); institutionRequest.setAdminUsername("newAdmin");
        institutionRequest.setAdminPassword("123456"); institutionRequest.setAdminRealName("Admin");
        var registration = superAdmin.registerInstitution(institutionRequest);
        long institutionId = ((com.vaccine.entity.Institution) registration.get("institution")).getInstitutionId();
        long adminId = ((Number) registration.get("adminId")).longValue();
        var factoryRequest = new RegisterManufacturerRequest();
        factoryRequest.setName("New Factory"); factoryRequest.setLicenseNo("newLicense");
        factoryRequest.setUsername("newFactory"); factoryRequest.setPassword("123456");
        long factoryId = superAdmin.registerManufacturer(factoryRequest).getManufacturerId();
        LoginRequest login = new LoginRequest(); login.setUsername("newFactory");
        login.setPassword("123456"); login.setRole("MANUFACTURER");
        assertNotNull(auth.login(login).getToken());
        login.setRole("INSTITUTION_ADMIN"); login.setUsername("newAdmin");
        assertEquals(institutionId, auth.login(login).getInstitutionId());
        UserContext.set(new UserContext.LoginPrincipal(factoryId,Role.MANUFACTURER));
        VaccineRequest vaccine = new VaccineRequest(); vaccine.setName("New Vaccine");
        vaccine.setType("test"); vaccine.setDosesRequired(2);
        long vaccineId = manufacturer.createVaccine(vaccine).getVaccineId();
        BatchRequest batch = new BatchRequest(); batch.setVaccineId(vaccineId); batch.setBatchNo("NEW");
        batch.setProductionDate(LocalDate.now()); batch.setExpiryDate(LocalDate.now().plusDays(90)); batch.setProductionQuantity(10);
        long batchId = manufacturer.createBatch(batch).getBatchId();
        SupplyRequest supply = new SupplyRequest(); supply.setBatchId(batchId); supply.setInstitutionId(institutionId); supply.setQuantity(10);
        long supplyId = manufacturer.createSupply(supply).getSupplyId();
        assertThrows(BusinessException.class, () -> manufacturer.createSupply(supply));
        assertThrows(BusinessException.class, () -> manufacturer.updateBatch(batchId,batch));
        // 超管保留原厂商关联编辑已有批次的疫苗，不能删除并重建被外键引用的关联。
        vaccine.setManufacturerIds(List.of(factoryId)); vaccine.setName("Updated Vaccine");
        superAdmin.updateVaccine(vaccineId,vaccine);
        UserContext.set(new UserContext.LoginPrincipal(adminId,Role.INSTITUTION_ADMIN));
        StockInRequest stockIn = new StockInRequest(); stockIn.setQuantity(4);
        assertEquals(4, admin.stockIn(supplyId,stockIn).getReceivedQuantity());
        stockIn.setQuantity(7); assertThrows(BusinessException.class, () -> admin.stockIn(supplyId,stockIn));
        stockIn.setQuantity(6); assertEquals(2,admin.stockIn(supplyId,stockIn).getStatus());
        long stockId = jdbc.queryForObject("SELECT MIN(stock_id) FROM vaccine_stock WHERE supply_id=?",Long.class,supplyId);
        var trace = admin.traceStock(stockId);
        assertEquals(batchId,trace.getBatchId()); assertEquals("New Factory",trace.getManufacturerName());
        assertEquals(10,trace.getReceivedQuantity());
        var nurse = new NurseRequest(); nurse.setName("New Nurse"); nurse.setEmployeeNo("NEW-N");
        long nurseId = admin.createNurse(nurse).getNurseId();
        var shift = shiftRequest(1); shift.setNurseId(nurseId);
        long shiftId = admin.createShift(shift).getShiftId();
        asUser(1);
        var booked = users.createAppointment(request(vaccineId,shiftId));
        assertEquals(1,booked.getDoseNumber()); assertEquals(stockId,booked.getStockId());
        assertEquals(9,number("SELECT SUM(quantity) FROM vaccine_stock WHERE institution_id="+institutionId));
    }

    @Test void manualScanIsScopedAndConcurrentGlobalScansAreIdempotent() throws Exception {
        long id = users.createAppointment(request(1,1)).getAppointmentId();
        jdbc.update("UPDATE vaccine_stock SET expiry_date=DATE_SUB(CURDATE(),INTERVAL 1 DAY)");
        assertEquals(0,alerts.scanInstitution(2L).getExpiredBlocked());
        assertEquals(1,number("SELECT status FROM appointment WHERE appointment_id="+id));
        assertEquals(2,concurrently(alerts::scan,alerts::scan));
        assertEquals(3,number("SELECT status FROM appointment WHERE appointment_id="+id));
        assertEquals(10,number("SELECT quantity FROM vaccine_stock WHERE stock_id=1"));
        assertEquals(0,number("SELECT locked_quantity FROM vaccine_stock WHERE stock_id=1"));
    }

    @Test void existingSchemaUpgradePreservesRowsAndIsRepeatable() throws Exception {
        // 模拟旧版结构，再运行实际增量 SQL（含存储过程的自定义分隔符）。
        jdbc.execute("ALTER TABLE appointment ADD UNIQUE KEY uk_appointment_user_shift(user_id,shift_id), DROP INDEX uk_appointment_user_active_shift, DROP COLUMN active_shift_id");
        long first = users.createAppointment(request(1,1)).getAppointmentId();
        users.cancelAppointment(first);
        var script = java.nio.file.Files.readString(java.nio.file.Path.of("../sql/03_appointment_rebooking.sql"));
        for (int attempt = 0; attempt < 2; attempt++) {
            String delimiter = ";";
            StringBuilder sql = new StringBuilder();
            for (String line : script.split("\\R")) {
                if (line.startsWith("--")) continue;
                if (line.startsWith("DELIMITER ")) { delimiter = line.substring(10).trim(); continue; }
                sql.append(line).append('\n');
                if (sql.toString().trim().endsWith(delimiter)) {
                    String statement = sql.toString().trim();
                    jdbc.execute(statement.substring(0,statement.length()-delimiter.length())); sql.setLength(0);
                }
            }
        }
        assertNotEquals(first,users.createAppointment(request(1,1)).getAppointmentId());
        assertEquals(2,users.listMyAppointments().size());
    }

    private void addStock(long id, long vaccine, int quantity, int days) {
        jdbc.update("INSERT INTO vaccine_stock(stock_id,institution_id,supply_id,batch_id,vaccine_id,manufacturer_id,batch_no,quantity,production_date,expiry_date) VALUES(?,1,?,?,?,1,?,?,CURDATE(),DATE_ADD(CURDATE(),INTERVAL ? DAY))", id,vaccine,vaccine,vaccine,"B"+id,quantity,days);
    }
    private void makeShiftCurrent() {
        jdbc.update("UPDATE shift SET shift_date=CURDATE(),start_time='00:00',end_time='23:59:59' WHERE shift_id=1");
    }
    private ShiftRequest shiftRequest(int status) {
        var request = new ShiftRequest(); request.setNurseId(1L); request.setShiftDate(LocalDate.now().plusDays(3));
        request.setStartTime(LocalTime.of(9,0)); request.setEndTime(LocalTime.of(10,0));
        request.setMaxAppointments(20); request.setStatus(status); return request;
    }
    private AppointmentRequest request(long vaccine, long shift) {
        var request = new AppointmentRequest(); request.setVaccineId(vaccine); request.setShiftId(shift); return request;
    }
    private int number(String sql) { return Objects.requireNonNull(jdbc.queryForObject(sql,Integer.class)); }
    private static void asUser(long id) { UserContext.set(new UserContext.LoginPrincipal(id,Role.USER)); }
    private static void asAdmin() { UserContext.set(new UserContext.LoginPrincipal(1L,Role.INSTITUTION_ADMIN)); }
    @SafeVarargs private final int concurrently(Callable<Object>... tasks) throws Exception { return concurrently(List.of(tasks)); }
    private int concurrently(List<Callable<Object>> tasks) throws Exception {
        var gate = new CountDownLatch(1);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<Boolean>> futures = new ArrayList<>();
            for (var task : tasks) futures.add(pool.submit(() -> {
                gate.await();
                try { task.call(); return true; }
                catch (BusinessException expected) { return false; }
                finally { UserContext.clear(); }
            }));
            gate.countDown();
            int success = 0;
            for (var future : futures) if (future.get(20,TimeUnit.SECONDS)) success++;
            return success;
        }
    }
}
