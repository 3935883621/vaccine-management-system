package com.vaccine.single;

import com.vaccine.common.BusinessException;
import com.vaccine.security.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import java.sql.DriverManager;
import java.time.*;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Explicit opt-in. Creates and deletes only a UUID-named isolated MySQL database. */
@SpringBootTest(properties={"single.runtime-dir=../.runtime/test","spring.datasource.hikari.connection-init-sql=SET time_zone = '+08:00'"})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named="MYSQL_SINGLE_TEST",matches="true")
class ClinicIntegrationTest {
    static final String DB="vaccine_single_test_"+UUID.randomUUID().toString().replace("-","");
    static String server,user,password;
    @DynamicPropertySource static void database(DynamicPropertyRegistry registry) throws Exception {
        var yaml=new YamlPropertiesFactoryBean();yaml.setResources(new ClassPathResource("application.yml"));var props=Objects.requireNonNull(yaml.getObject());
        user=System.getenv().getOrDefault("MYSQL_TEST_USER",props.getProperty("spring.datasource.username"));
        password=System.getenv().getOrDefault("MYSQL_TEST_PASSWORD",props.getProperty("spring.datasource.password"));
        server=System.getenv().getOrDefault("MYSQL_TEST_SERVER","jdbc:mysql://localhost:3306/");
        try(var c=DriverManager.getConnection(server,user,password);var s=c.createStatement()){s.execute("CREATE DATABASE `"+DB+"` CHARACTER SET utf8mb4");}
        registry.add("spring.datasource.url",()->server+DB+"?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai");
        registry.add("spring.datasource.username",()->user);registry.add("spring.datasource.password",()->password);
    }
    @Autowired ClinicService clinic;
    @Autowired JdbcTemplate db;
    @Autowired MockMvc mvc;
    @Autowired JwtUtil jwt;
    @Autowired ObjectMapper json;
    @Autowired SingleSchema schema;
    @Autowired DemoClock clock;
    long admin,scheduler,purchaser,manager,nurseUser,vaccine,staff,batch,receipt;
    Map<String,Object> map(Object... pairs){var m=new LinkedHashMap<String,Object>();for(int i=0;i<pairs.length;i+=2)m.put(pairs[i].toString(),pairs[i+1]);return m;}
    void as(long id,Role role){UserContext.set(new UserContext.LoginPrincipal(id,role));}
    long n(Map<String,Object> row,String key){return ((Number)row.get(key)).longValue();}
    long scalar(String sql,Object... args){return db.queryForObject(sql,Long.class,args);}
    void superuser(){as(admin,Role.SUPER_ADMIN);}
    void schedule(){as(scheduler,Role.SCHEDULER);}
    void purchase(){as(purchaser,Role.PURCHASER);}
    void manage(){as(manager,Role.STAFF_MANAGER);}
    void nurseLogin(){as(nurseUser,Role.NURSE);}
    @BeforeEach void setup() {
        clock.reset();
        for(String trigger:List.of("fail_money","fail_inventory"))db.execute("DROP TRIGGER IF EXISTS "+trigger);
        db.update("DELETE FROM money_transaction WHERE original_money_id IS NOT NULL");
        for(String table:List.of("money_transaction","inventory_transaction","vaccination_record","charge_order","appointment","shift","stock_receipt","vaccine_batch","staff","vaccine","resident"))db.update("DELETE FROM "+table);
        admin=scalar("SELECT MIN(user_id) FROM user_account WHERE role='SUPER_ADMIN'");
        db.update("DELETE FROM user_account WHERE user_id<>?",admin);superuser();
        scheduler=n(clinic.account(map("username","scheduler","password","Scheduler-123!","display_name","排班测试","role","SCHEDULER")),"user_id");
        purchaser=n(clinic.account(map("username","purchaser","password","Purchaser-123!","display_name","采购测试","role","PURCHASER")),"user_id");
        vaccine=n(clinic.vaccine(map("name","虚构测试疫苗","specification","1剂/支")),"vaccine_id");
        manager=n(clinic.account(map("username","manager","password","Manager-123!","display_name","护士信息管理测试","role","STAFF_MANAGER")),"user_id");
        manage();var nurse=clinic.staff(nurseData("nurse"));staff=n(nurse,"staff_id");nurseUser=n(nurse,"user_id");
        purchase();var r=clinic.receipt(receiptData("receipt-1",100));batch=n(r,"batch_id");receipt=n(r,"receipt_id");superuser();price(new BigDecimal("100.00"),new BigDecimal("20.00"));
    }
    Map<String,Object> receiptData(String voucher,int qty){return map("vaccine_id",vaccine,"manufacturer","虚构企业","license_holder","虚构持有人","batch_no","DEMO-BATCH","service_category","NON_PROGRAM","expiry_date",Rules.today().plusYears(1).toString(),"mode","PURCHASE","quantity",qty,"unit_price","100.0000","other_amount","0.00","voucher_line",voucher,"packaging",qty+"支×1剂","source_cdc","虚构合规来源","distributor","虚构配送","acceptance_ref","虚构验收","temperature_ref","虚构温度记录","settlement_ref","虚构结算单","received_at",Rules.now().minusMinutes(5).toString());}
    void price(BigDecimal v,BigDecimal s){clinic.price(batch,map("vaccine_fee",v,"service_fee",s,"price_region","虚构演示地区","price_basis","仅用于测试，不是正式收费依据","price_valid_from",Rules.today().minusDays(1).toString(),"price_valid_to",Rules.today().plusMonths(6).toString()));}
    long shift(int capacity,int day){schedule();var start=Rules.today().plusDays(day).atTime(9,0);long id=n(clinic.draft(map("staff_id",staff,"batch_id",batch,"starts_at",start.toString(),"ends_at",start.plusHours(1).toString(),"capacity",capacity)),"shift_id");clinic.publish(id);return id;}
    long resident(String name){UserContext.clear();return n(clinic.register(map("username",name,"password","Resident-123!","name",name,"birth_date","2000-01-01","phone","13800000000","document_type","PASSPORT","document_no","TEST-"+name)),"user_id");}
    Map<String,Object> bookingData(long shift,String request){return map("shift_id",shift,"request_key",request,"accept_payment_policy",true,"payment_policy",SimulatedPaymentService.POLICY);}
    long prepaidBook(long user,long shift){as(user,Role.RESIDENT);return n(clinic.book(bookingData(shift,UUID.randomUUID().toString())),"appointment_id");}
    // Preserve coverage for appointments saved before the prepayment upgrade: no new charge or policy.
    long book(long user,long shift,String request){as(user,Role.RESIDENT);long id=n(clinic.book(bookingData(shift,request)),"appointment_id");db.update("DELETE FROM charge_order WHERE appointment_id=?",id);return id;}
    long book(long user,long shift){return book(user,shift,UUID.randomUUID().toString());}
    void start(long shift){db.update("UPDATE shift SET starts_at=?,ends_at=? WHERE shift_id=?",Rules.now().minusHours(1),Rules.now().plusHours(1),shift);}
    long charge(long appointment){schedule();clinic.precheck(appointment,map("professional_id",staff,"result","PASS","precheck_ref","虚构核查记录","consent_ref","虚构同意书"));return n(clinic.charge(appointment),"charge_id");}
    Map<String,Object> funds(String key,String value){return map("request_key",key,"amount",value,"channel","虚构线下渠道","source_system","TEST","voucher",key,"occurred_at",Rules.now().toString(),"reason","测试未接种退款");}
    Map<String,Object> nurseData(String username){return map("username",username,"password","Nurse-12345!","name","测试接种护士-"+username,"phone","13800000000","qualification_ref","虚构资格核验","training_ref","虚构培训记录");}
    Map<String,Object> clinicalData(long appointment){return map("staff_id",staff,"actual_time",clock.now().toString(),"trace_code","TEST-TRACE-"+appointment,"vaccination_site","虚构演示部位","administration_route","虚构演示途径","dose_description","虚构演示1剂","vaccination_notes","仅用于测试");}
    long complete(long appointment){nurseLogin();return n(clinic.complete(appointment,clinicalData(appointment)),"record_id");}
    void stock(long physical,long reserved){var row=db.queryForMap("SELECT * FROM vaccine_batch WHERE batch_id=?",batch);assertEquals(physical,n(row,"physical_quantity"));assertEquals(reserved,n(row,"reserved_quantity"));}
    @AfterEach void clear(){clock.reset();UserContext.clear();}
    @AfterAll static void cleanup() throws Exception {if(!DB.matches("vaccine_single_test_[a-f0-9]{32}"))throw new IllegalStateException("unsafe database");try(var c=DriverManager.getConnection(server,user,password);var s=c.createStatement()){s.execute("DROP DATABASE `"+DB+"`");}}

    @Test void demoClockIsPublicReadOnlyAndSuperAdminControlled() throws Exception {
        mvc.perform(get("/api/demo-clock")).andExpect(status().isOk()).andExpect(jsonPath("$.data.mode").value("REAL"));
        String body=json.writeValueAsString(map("action","SET","mode","FROZEN","time","2050-01-01T08:00:00"));
        mvc.perform(put("/api/demo-clock/control").contentType("application/json").content(body)).andExpect(status().isUnauthorized());
        mvc.perform(put("/api/demo-clock/control").header("Authorization","Bearer "+jwt.generateToken(scheduler,Role.SCHEDULER)).contentType("application/json").content(body)).andExpect(status().isForbidden());
        String token=jwt.generateToken(admin,Role.SUPER_ADMIN);
        mvc.perform(put("/api/demo-clock/control").header("Authorization","Bearer "+token).contentType("application/json").content(body)).andExpect(status().isOk()).andExpect(jsonPath("$.data.business_time").value("2050-01-01T08:00:00"));
        mvc.perform(get("/api/accounts").header("Authorization","Bearer "+token)).andExpect(status().isOk());
        mvc.perform(put("/api/demo-clock/control").header("Authorization","Bearer "+token).contentType("application/json").content("{\"action\":\"SHIFT\",\"seconds\":-3600}")).andExpect(status().isOk()).andExpect(jsonPath("$.data.business_time").value("2050-01-01T07:00:00"));
        mvc.perform(put("/api/demo-clock/control").header("Authorization","Bearer "+token).contentType("application/json").content("{\"action\":\"RESET\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.data.mode").value("REAL"));
        stock(100,0);assertEquals(0,scalar("SELECT COUNT(*) FROM money_transaction"));
    }
    long futureDemoShift() {
        clock.move(DemoClock.Mode.FROZEN,LocalDateTime.parse("2050-01-01T08:00:00"));
        db.update("UPDATE vaccine_batch SET expiry_date='2051-01-01',price_valid_from='2050-01-01',price_valid_to='2051-01-01' WHERE batch_id=?",batch);
        schedule();long s=n(clinic.draft(map("staff_id",staff,"batch_id",batch,"starts_at","2050-01-03T09:00:00","ends_at","2050-01-03T09:40:00","capacity",2)),"shift_id");clinic.publish(s);return s;
    }
    @Test void demoTimeDrivesFullFutureClinicalAndFinancialWorkflow(){
        long s=futureDemoShift(),u=resident("future-demo"),a=prepaidBook(u,s);deposit(u,a);
        assertEquals(1,clinic.shifts().size());
        assertEquals(LocalDateTime.parse("2050-01-01T08:00:00"),db.queryForObject("SELECT created_at FROM charge_order WHERE appointment_id=?",LocalDateTime.class,a));
        clock.move(DemoClock.Mode.FROZEN,LocalDateTime.parse("2050-01-03T09:00:00"));assertEquals(0,clinic.shifts().size());
        charge(a);schedule();clinic.simulateBalance(a,map("request_key","future-balance"));
        long record=complete(a);
        var observation=map("observation_start","2050-01-03T09:00:00","observation_end","2050-01-03T09:30:00","observation_result","虚构留观无异常");
        assertThrows(BusinessException.class,()->clinic.observation(record,observation));
        clock.move(DemoClock.Mode.FROZEN,LocalDateTime.parse("2050-01-03T09:30:00"));clinic.observation(record,observation);
        schedule();assertThrows(BusinessException.class,()->clinic.close(s,map("service_checked",true),false));
        clock.move(DemoClock.Mode.FROZEN,LocalDateTime.parse("2050-01-03T09:40:00"));clinic.close(s,map("service_checked",true),false);stock(99,0);
        assertEquals(new BigDecimal("120.00"),db.queryForObject("SELECT SUM(amount) FROM money_transaction WHERE occurred_at>='2050-01-01' AND occurred_at<'2051-01-01'",BigDecimal.class));
        clock.reset();assertEquals("COMPLETED",db.queryForObject("SELECT status FROM appointment WHERE appointment_id=?",String.class,a));stock(99,0);
    }
    @Test void demoTimeControlsRefundBoundaryAndRejectsBackdatedMoney(){
        long s=futureDemoShift(),u=resident("clock-cancel"),a=prepaidBook(u,s);deposit(u,a);
        clock.move(DemoClock.Mode.FROZEN,LocalDateTime.parse("2049-12-31T08:00:00"));
        assertThrows(BusinessException.class,()->cancelPrepaid(u,a));assertEquals("BOOKED",db.queryForObject("SELECT status FROM appointment WHERE appointment_id=?",String.class,a));
        clock.move(DemoClock.Mode.FROZEN,LocalDateTime.parse("2050-01-02T09:00:00"));assertEquals(new BigDecimal("0.00"),clinic.cancellationQuote(a).get("retained"));
        clock.move(DemoClock.Mode.FROZEN,LocalDateTime.parse("2050-01-02T09:00:01"));assertEquals(new BigDecimal("24.00"),clinic.cancellationQuote(a).get("retained"));
        assertThrows(BusinessException.class,()->clinic.cancel(a,map("reason","测试边界","expected_retained","0.00")));
        cancelPrepaid(u,a);assertEquals("RETAINED",newCharge(a).get("status"));assertEquals(1,scalar("SELECT COUNT(*) FROM money_transaction"));
    }
    @Test void nurseAdministrationIsExclusiveAtomicAndBindsLegacyStaff() throws Exception {
        superuser();assertThrows(BusinessException.class,()->clinic.staff(nurseData("illegal")));
        assertThrows(BusinessException.class,()->clinic.account(map("role","NURSE")));
        assertThrows(BusinessException.class,()->clinic.accountEnabled(nurseUser,map("enabled",false)));
        schedule();assertThrows(BusinessException.class,()->clinic.staff(nurseData("illegal2")));
        manage();long before=scalar("SELECT COUNT(*) FROM user_account");var invalid=nurseData("rollback-nurse");invalid.remove("training_ref");
        assertThrows(BusinessException.class,()->clinic.staff(invalid));assertEquals(before,scalar("SELECT COUNT(*) FROM user_account"));
        long legacy=clinic.insert("INSERT INTO staff(name,qualification_ref,training_ref) VALUES('原人员','原资格','原培训')");
        var bound=clinic.nurseAccount(legacy,map("username","bound-nurse","password","Nurse-12345!","phone","13900000000"));
        assertEquals(legacy,n(bound,"staff_id"));assertThrows(BusinessException.class,()->clinic.nurseAccount(legacy,nurseData("duplicate-bind")));
        clinic.staffUpdate(staff,map("name","已核验护士","phone","13900000001","qualification_ref","更新资格","training_ref","更新培训"));
        nurseLogin();assertEquals("已核验护士",clinic.nurseProfile().get("name"));assertEquals(1,clinic.staff().size());
        String token=jwt.generateToken(nurseUser,Role.NURSE);
        mvc.perform(get("/api/nurse-profile").header("Authorization","Bearer "+token)).andExpect(status().isOk());
        manage();clinic.resourceEnabled("staff",staff,map("enabled",false));
        assertEquals(0,scalar("SELECT enabled FROM user_account WHERE user_id=?",nurseUser));
        mvc.perform(get("/api/nurse-profile").header("Authorization","Bearer "+token)).andExpect(status().isUnauthorized());
        manage();clinic.resourceEnabled("staff",staff,map("enabled",true));
        mvc.perform(get("/api/nurse-profile").header("Authorization","Bearer "+token)).andExpect(status().isUnauthorized());
    }
    @Test void nurseCanOnlySeeAndRecordOwnAssignedPatients(){
        long s=shift(2,1),u=resident("nurse-patient"),a=book(u,s);start(s);long c=charge(a);clinic.collect(c,funds("nurse-collection","120.00"));
        manage();var other=clinic.staff(nurseData("unassigned-nurse"));as(n(other,"user_id"),Role.NURSE);
        assertTrue(clinic.shifts().isEmpty());assertTrue(clinic.appointments().isEmpty());
        assertThrows(BusinessException.class,()->clinic.complete(a,clinicalData(a)));
        assertThrows(BusinessException.class,()->clinic.precheck(a,map("professional_id",staff,"result","PASS")));
        assertThrows(BusinessException.class,()->clinic.notVaccinated(a,map("reason","越权")));
        schedule();assertThrows(BusinessException.class,()->clinic.complete(a,clinicalData(a)));
        nurseLogin();assertEquals(1,clinic.shifts().size());assertEquals(1,clinic.appointments().size());
        var wrong=clinicalData(a);wrong.put("staff_id",n(other,"staff_id"));assertThrows(BusinessException.class,()->clinic.complete(a,wrong));
        var missing=clinicalData(a);missing.remove("dose_description");assertThrows(BusinessException.class,()->clinic.complete(a,missing));stock(100,2);
        long record=complete(a);assertEquals(record,complete(a));stock(99,1);
        var saved=clinic.appointments().getFirst();assertEquals("虚构演示部位",saved.get("vaccination_site"));assertEquals("虚构演示途径",saved.get("administration_route"));
        as(n(other,"user_id"),Role.NURSE);assertThrows(BusinessException.class,()->clinic.observation(record,map()));
        manage();assertThrows(BusinessException.class,()->clinic.finance(map("from",Rules.today(),"to",Rules.today())));
    }
    @Test void nurseCanRegisterOwnPrecheckAndRejectImpersonation(){
        long s=shift(2,1),u=resident("nurse-precheck"),a=prepaidBook(u,s);deposit(u,a);start(s);
        manage();var other=clinic.staff(nurseData("precheck-other"));nurseLogin();
        var check=map("professional_id",n(other,"staff_id"),"result","PASS","precheck_ref","虚构记录","consent_ref","虚构同意");
        assertThrows(BusinessException.class,()->clinic.precheck(a,check));check.put("professional_id",staff);clinic.precheck(a,check);
        assertEquals(nurseUser,scalar("SELECT operator_id FROM appointment WHERE appointment_id=?",a));
    }
    @Test void a01_a11_receiptAndPaymentAreSeparateAndIdempotent(){
        stock(100,0);purchase();clinic.receipt(receiptData("receipt-1",100));stock(100,0);assertEquals(1,scalar("SELECT COUNT(*) FROM inventory_transaction"));
        superuser();assertEquals(0,scalar("SELECT COUNT(*) FROM money_transaction"));var request=funds("purchase-1","10000.00");clinic.payReceipt(receipt,request);clinic.payReceipt(receipt,request);
        assertEquals(new BigDecimal("10000.00"),db.queryForObject("SELECT SUM(amount) FROM money_transaction",BigDecimal.class));assertThrows(BusinessException.class,()->clinic.payReceipt(receipt,funds("purchase-2","100.00")));
    }
    @Test void a02_publishCapacityAndConflicts(){
        shift(20,1);stock(100,20);schedule();var s=Rules.today().plusDays(1).atTime(9,30);long other=n(clinic.draft(map("staff_id",staff,"batch_id",batch,"starts_at",s.toString(),"ends_at",s.plusHours(1).toString(),"capacity",10)),"shift_id");
        assertThrows(BusinessException.class,()->clinic.publish(other));stock(100,20);
        s=Rules.today().plusDays(2).atTime(9,0);long tooMany=n(clinic.draft(map("staff_id",staff,"batch_id",batch,"starts_at",s.toString(),"ends_at",s.plusHours(1).toString(),"capacity",81)),"shift_id");assertThrows(BusinessException.class,()->clinic.publish(tooMany));stock(100,20);
    }
    @Test void a03_lastSeatConcurrencyAndRequestRetry() throws Exception {
        long s=shift(1,1),u=resident("resident1"),v=resident("resident2");var ready=new CountDownLatch(2);var go=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)){
            List<Future<Boolean>> results=new ArrayList<>();for(long user:List.of(u,v))results.add(pool.submit(()->{as(user,Role.RESIDENT);ready.countDown();go.await();try{clinic.book(bookingData(s,"request-"+user));return true;}catch(BusinessException e){return false;}finally{UserContext.clear();}}));
            assertTrue(ready.await(10,TimeUnit.SECONDS));go.countDown();int success=0;for(var result:results)if(result.get(15,TimeUnit.SECONDS))success++;assertEquals(1,success);
        }
        var a=db.queryForMap("SELECT a.*,r.user_id FROM appointment a JOIN resident r ON r.resident_id=a.resident_id");as(n(a,"user_id"),Role.RESIDENT);assertEquals(n(a,"appointment_id"),n(clinic.book(bookingData(s,a.get("request_key").toString())),"appointment_id"));stock(100,1);
    }
    @Test void a04_sameDayConcurrentBookingAndPrivacy() throws Exception {
        long s=shift(3,1);schedule();var t=Rules.today().plusDays(1).atTime(11,0);long s2=n(clinic.draft(map("staff_id",staff,"batch_id",batch,"starts_at",t.toString(),"ends_at",t.plusHours(1).toString(),"capacity",3)),"shift_id");clinic.publish(s2);
        long u=resident("sameDay"),other=resident("other");
        try(var pool=Executors.newFixedThreadPool(2)){var go=new CountDownLatch(1);List<Future<Boolean>> results=new ArrayList<>();for(long slot:List.of(s,s2))results.add(pool.submit(()->{as(u,Role.RESIDENT);go.await();try{clinic.book(bookingData(slot,UUID.randomUUID().toString()));return true;}catch(BusinessException e){return false;}finally{UserContext.clear();}}));go.countDown();int wins=0;for(var result:results)if(result.get(15,TimeUnit.SECONDS))wins++;assertEquals(1,wins);}
        long appointment=scalar("SELECT appointment_id FROM appointment");as(other,Role.RESIDENT);assertTrue(clinic.appointments().isEmpty());assertThrows(BusinessException.class,()->clinic.cancel(appointment,map("reason","越权")));
        assertThrows(org.springframework.dao.DuplicateKeyException.class,()->clinic.register(map("username","duplicate","password","Resident-123!","name","重复","birth_date","2000-01-01","phone","13800000000","document_type","PASSPORT","document_no","TEST-sameDay")));
    }
    @Test void a05_cancelReleasesSeatNotBatchReservation(){long s=shift(20,1),u=resident("cancel"),a=book(u,s);clinic.cancel(a,map("reason","本人取消"));clinic.cancel(a,map("reason","重复"));stock(100,20);assertEquals(20,n(clinic.shifts().getFirst(),"remaining"));long newA=book(u,s);start(s);assertThrows(BusinessException.class,()->clinic.cancel(newA,map("reason","已开始")));}
    @Test void a06_a10_fullQuantityLoopAndIdempotentCompletion(){
        long s=shift(20,1);List<Long> appointments=new ArrayList<>();for(int i=0;i<5;i++){long u=resident("flow"+i);appointments.add(book(u,s));}clinic.cancel(appointments.removeLast(),map("reason","取消"));stock(100,20);start(s);
        for(long a:appointments){long c=charge(a);clinic.collect(c,funds("collect-"+a,"120.00"));long record=complete(a);assertEquals(record,complete(a));db.update("UPDATE vaccination_record SET actual_time=? WHERE record_id=?",Rules.now().minusMinutes(40),record);clinic.observation(record,map("observation_start",Rules.now().minusMinutes(39).toString(),"observation_end",Rules.now().toString(),"observation_result","虚构留观记录"));}
        stock(96,16);assertEquals(4,scalar("SELECT COUNT(*) FROM inventory_transaction WHERE type='CONSUMPTION'"));db.update("UPDATE shift SET ends_at=? WHERE shift_id=?",Rules.now().minusSeconds(1),s);schedule();clinic.close(s,map("service_checked",true),false);clinic.close(s,map("service_checked",true),false);stock(96,0);
    }
    @Test void a07_a08_notVaccinatedNoShowAndInstitutionCancellation(){
        long s=shift(20,1),u=resident("noshow1"),a=book(u,s),v=resident("noshow2"),a2=book(v,s);start(s);schedule();clinic.notVaccinated(a,map("reason","专业人员确认不接种"));stock(100,20);db.update("UPDATE shift SET ends_at=? WHERE shift_id=?",Rules.now().minusSeconds(1),s);clinic.close(s,map("service_checked",true),false);stock(100,0);assertEquals("NO_SHOW",db.queryForObject("SELECT status FROM appointment WHERE appointment_id=?",String.class,a2));
        long s2=shift(5,2),w=resident("institutionCancel"),a3=book(w,s2);schedule();clinic.close(s2,map("reason","机构取消"),true);clinic.close(s2,map("reason","重试"),true);stock(100,0);assertEquals("INSTITUTION_CANCELLED",db.queryForObject("SELECT status FROM appointment WHERE appointment_id=?",String.class,a3));
    }
    @Test void a09_expiryAndRoleBoundaries(){long s=shift(5,1);db.update("UPDATE vaccine_batch SET expiry_date=? WHERE batch_id=?",Rules.today(),batch);long u=resident("expired");assertThrows(BusinessException.class,()->book(u,s));purchase();assertThrows(BusinessException.class,()->clinic.complete(1,map()));as(u,Role.RESIDENT);assertThrows(BusinessException.class,()->clinic.receipt(receiptData("unauthorized",1)));assertThrows(BusinessException.class,()->clinic.receipts());}
    @Test void a12_freeServiceHasNoMoneyTransaction(){
        db.update("UPDATE vaccine_batch SET service_category='PROGRAM' WHERE batch_id=?",batch);superuser();assertThrows(BusinessException.class,()->price(new BigDecimal("1"),BigDecimal.ZERO));price(BigDecimal.ZERO,BigDecimal.ZERO);long s=shift(2,1),u=resident("free"),a=book(u,s);start(s);long c=charge(a);assertEquals("FREE",db.queryForObject("SELECT status FROM charge_order WHERE charge_id=?",String.class,c));complete(a);assertEquals(0,scalar("SELECT COUNT(*) FROM money_transaction"));stock(99,1);
    }
    @Test void a13_a14_paidNotVaccinatedRefundAndRetry(){
        long s=shift(2,1),u=resident("refund"),a=book(u,s);start(s);long c=charge(a);assertThrows(BusinessException.class,()->complete(a));schedule();var payment=funds("collection","120.00");clinic.collect(c,payment);clinic.collect(c,payment);stock(100,2);clinic.notVaccinated(a,map("reason","现场未接种"));assertEquals("REFUND_PENDING",db.queryForObject("SELECT status FROM charge_order WHERE charge_id=?",String.class,c));
        superuser();var before=clinic.finance(map("from",Rules.today().toString(),"to",Rules.today().toString()));assertEquals(new BigDecimal("120.00"),((Map<?,?>)before.get("summary")).get("net_collected"));var request=funds("refund","120.00");clinic.refund(c,request);clinic.refund(c,request);assertThrows(Exception.class,()->clinic.refund(c,funds("another-refund","120.00")));stock(100,2);assertEquals(2,scalar("SELECT COUNT(*) FROM money_transaction"));
        var after=clinic.finance(map("from",Rules.today().toString(),"to",Rules.today().toString()));assertEquals(new BigDecimal("0.00"),((Map<?,?>)after.get("summary")).get("net_collected"));schedule();assertThrows(BusinessException.class,()->complete(a));
    }
    @Test void a15_priceSnapshotsAndExpiredBasis(){
        long s=shift(2,1);superuser();price(new BigDecimal("200"),new BigDecimal("30"));assertEquals(new BigDecimal("100.00"),db.queryForObject("SELECT vaccine_fee FROM shift WHERE shift_id=?",BigDecimal.class,s));
        long u=resident("price"),a=book(u,s);start(s);long c=charge(a);assertEquals(new BigDecimal("120.00"),db.queryForObject("SELECT receivable FROM charge_order WHERE charge_id=?",BigDecimal.class,c));
        long v=resident("expiredPrice"),a2=book(v,shift(1,2));db.update("UPDATE shift SET price_valid_to=?,starts_at=? WHERE shift_id=(SELECT shift_id FROM appointment WHERE appointment_id=?)",Rules.today().minusDays(1),Rules.now().minusHours(1),a2);schedule();clinic.precheck(a2,map("professional_id",staff,"result","PASS","precheck_ref","ref","consent_ref","consent"));assertThrows(BusinessException.class,()->clinic.charge(a2));
    }
    @Test void a16_httpPermissionsOldRoutesAndDisabledToken() throws Exception {
        mvc.perform(get("/api/ping")).andExpect(status().isOk()).andExpect(jsonPath("$.data.version").value("1.3"));
        String purchaseToken=jwt.generateToken(purchaser,Role.PURCHASER);mvc.perform(get("/api/appointments").header("Authorization","Bearer "+purchaseToken)).andExpect(status().isForbidden());
        mvc.perform(get("/api/finance").param("from",Rules.today().toString()).param("to",Rules.today().toString()).header("Authorization","Bearer "+purchaseToken)).andExpect(status().isForbidden());
        mvc.perform(get("/api/batches").header("Authorization","Bearer "+purchaseToken)).andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("unit_price"))));
        mvc.perform(get("/api/manufacturer/vaccines").header("Authorization","Bearer "+purchaseToken)).andExpect(status().isNotFound());
        mvc.perform(get("/api/workflow/notices").header("Authorization","Bearer "+purchaseToken)).andExpect(status().isNotFound());
        superuser();clinic.accountEnabled(purchaser,map("enabled",false));clinic.accountEnabled(purchaser,map("enabled",true));mvc.perform(get("/api/auth/me").header("Authorization","Bearer "+purchaseToken)).andExpect(status().isUnauthorized());
        String legacy=io.jsonwebtoken.Jwts.builder().subject("1").claim("role","SUPER_ADMIN").signWith(io.jsonwebtoken.security.Keys.hmacShaKeyFor("VaccineManagementSystemJwtSecretKey2026_ChangeMeInProduction".getBytes())).compact();
        mvc.perform(get("/api/auth/me").header("Authorization","Bearer "+legacy)).andExpect(status().isUnauthorized());
        long tables=scalar("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE()");assertEquals(12,tables);assertEquals(0,scalar("SELECT COUNT(*) FROM information_schema.triggers WHERE trigger_schema=DATABASE()"));
    }
    @Test void a17_collectionAndCompletionFailuresRollbackAtomically(){
        long s=shift(2,1),u=resident("rollback"),a=book(u,s);start(s);long c=charge(a);schedule();
        db.execute("CREATE TRIGGER fail_money BEFORE INSERT ON money_transaction FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='test failure'");
        assertThrows(Exception.class,()->clinic.collect(c,funds("failed-money","120.00")));assertEquals("PENDING",db.queryForObject("SELECT status FROM charge_order WHERE charge_id=?",String.class,c));assertEquals(0,scalar("SELECT COUNT(*) FROM money_transaction"));db.execute("DROP TRIGGER fail_money");clinic.collect(c,funds("success-money","120.00"));
        db.execute("CREATE TRIGGER fail_inventory BEFORE INSERT ON inventory_transaction FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='test failure'");assertThrows(Exception.class,()->complete(a));assertEquals(0,scalar("SELECT COUNT(*) FROM vaccination_record"));assertEquals("BOOKED",db.queryForObject("SELECT status FROM appointment WHERE appointment_id=?",String.class,a));stock(100,2);db.execute("DROP TRIGGER fail_inventory");complete(a);stock(99,1);
    }
    @Test void concurrentPublishProtectsWholeSiteAndPublishedDraftIsImmutable() throws Exception {
        manage();long otherStaff=n(clinic.staff(nurseData("other-nurse")),"staff_id");schedule();
        var start=Rules.today().plusDays(1).atTime(9,0);List<Long> ids=new ArrayList<>();
        for(long person:List.of(staff,otherStaff))ids.add(n(clinic.draft(map("staff_id",person,"batch_id",batch,"starts_at",start.toString(),"ends_at",start.plusHours(1).toString(),"capacity",20)),"shift_id"));
        try(var pool=Executors.newFixedThreadPool(2)){var go=new CountDownLatch(1);List<Future<Boolean>> results=new ArrayList<>();for(long id:ids)results.add(pool.submit(()->{schedule();go.await();try{clinic.publish(id);return true;}catch(BusinessException e){return false;}finally{UserContext.clear();}}));go.countDown();int wins=0;for(var result:results)if(result.get(15,TimeUnit.SECONDS))wins++;assertEquals(1,wins);}
        stock(100,20);schedule();long published=scalar("SELECT shift_id FROM shift WHERE status='PUBLISHED'");assertThrows(BusinessException.class,()->clinic.updateDraft(published,map("capacity",1)));
    }
    @Test void crossPeriodRefundUsesActualCashDateAndRetainsOriginalReference(){
        long s=shift(2,1),u=resident("crossPeriod"),a=book(u,s);start(s);long c=charge(a);schedule();clinic.collect(c,funds("historical-collection","120.00"));clinic.notVaccinated(a,map("reason","未接种"));
        db.update("UPDATE money_transaction SET occurred_at=? WHERE charge_id=?",Rules.now().minusDays(1),c);db.update("UPDATE charge_order SET created_at=? WHERE charge_id=?",Rules.now().minusDays(1),c);
        superuser();clinic.refund(c,funds("current-refund","120.00"));
        var yesterday=clinic.finance(map("from",Rules.today().minusDays(1).toString(),"to",Rules.today().minusDays(1).toString()));
        var today=clinic.finance(map("from",Rules.today().toString(),"to",Rules.today().toString()));
        assertEquals(new BigDecimal("120.00"),((Map<?,?>)yesterday.get("summary")).get("net_collected"));assertEquals(new BigDecimal("-120.00"),((Map<?,?>)today.get("summary")).get("net_collected"));
        assertEquals(1,scalar("SELECT COUNT(*) FROM money_transaction m JOIN money_transaction original ON original.money_id=m.original_money_id WHERE m.type='REFUND' AND original.type='COLLECTION'"));
    }
    @Test void onlyBootstrapAdministratorExistsAndCannotBeCreatedOrToggled() throws Exception {
        superuser();long version=scalar("SELECT token_version FROM user_account WHERE user_id=?",admin);
        var create=map("username","anotherAdmin","password","Another-Admin-123!","display_name","不允许新增超管","role","SUPER_ADMIN");
        assertThrows(BusinessException.class,()->clinic.account(create));
        for(boolean enabled:List.of(true,false))assertThrows(BusinessException.class,()->clinic.accountEnabled(admin,map("enabled",enabled)));
        assertEquals(1,scalar("SELECT COUNT(*) FROM user_account WHERE role='SUPER_ADMIN'"));
        assertEquals(1,scalar("SELECT enabled FROM user_account WHERE user_id=?",admin));
        assertEquals(version,scalar("SELECT token_version FROM user_account WHERE user_id=?",admin));
        assertThrows(org.springframework.dao.DuplicateKeyException.class,()->db.update("INSERT INTO user_account(username,password_hash,display_name,role,enabled) SELECT 'sql-extra-admin',password_hash,'SQL新增超管','SUPER_ADMIN',0 FROM user_account WHERE user_id=?",admin));
        assertThrows(org.springframework.dao.DuplicateKeyException.class,()->db.update("UPDATE user_account SET role='SUPER_ADMIN' WHERE user_id=?",purchaser));
        String token=jwt.generateToken(admin,Role.SUPER_ADMIN,version);
        mvc.perform(post("/api/accounts").header("Authorization","Bearer "+token).contentType("application/json").content(json.writeValueAsString(create))).andExpect(status().isBadRequest());
        for(boolean enabled:List.of(true,false))mvc.perform(put("/api/accounts/"+admin+"/enabled").header("Authorization","Bearer "+token).contentType("application/json").content(json.writeValueAsString(map("enabled",enabled)))).andExpect(status().isBadRequest());
        superuser();clinic.account(map("username","still-allowed","password","Purchaser-Test-123!","display_name","采购账号","role","PURCHASER"));
        var resident=map("username","resident-role-forgery","password","Resident-123!","name","居民","birth_date","2000-01-01","phone","13800000000","document_type","PASSPORT","document_no","TEST-FORGERY","role","SUPER_ADMIN");
        long id=n(clinic.register(resident),"user_id");assertEquals("RESIDENT",db.queryForObject("SELECT role FROM user_account WHERE user_id=?",String.class,id));
    }
    @Test void existingDuplicateAdministratorsAreRetiredWithoutLosingAuditReferences() throws Exception {
        db.execute("ALTER TABLE user_account DROP INDEX uk_single_super_admin");
        db.update("INSERT INTO user_account(username,password_hash,display_name,role,enabled) SELECT 'legacy-demo-admin',password_hash,'旧演示超管','SUPER_ADMIN',1 FROM user_account WHERE user_id=?",admin);
        db.update("INSERT INTO user_account(username,password_hash,display_name,role,enabled) SELECT 'legacy-disabled-admin',password_hash,'旧停用超管','SUPER_ADMIN',0 FROM user_account WHERE user_id=?",admin);
        long extra=scalar("SELECT user_id FROM user_account WHERE username='legacy-demo-admin'");
        db.update("UPDATE stock_receipt SET actor_id=? WHERE receipt_id=?",extra,receipt);
        String stale=jwt.generateToken(extra,Role.SUPER_ADMIN);
        schema.enforceSingleAdministrator();
        assertEquals(1,scalar("SELECT COUNT(*) FROM user_account WHERE role='SUPER_ADMIN'"));
        assertEquals(admin,scalar("SELECT user_id FROM user_account WHERE role='SUPER_ADMIN'"));
        assertEquals(2,scalar("SELECT COUNT(*) FROM user_account WHERE username IN ('legacy-demo-admin','legacy-disabled-admin') AND role='PURCHASER' AND enabled=0 AND token_version=1"));
        assertEquals(extra,scalar("SELECT actor_id FROM stock_receipt WHERE receipt_id=?",receipt));
        assertThrows(org.springframework.dao.DuplicateKeyException.class,()->db.update("INSERT INTO user_account(username,password_hash,display_name,role) SELECT 'forbidden-after-upgrade',password_hash,'不允许','SUPER_ADMIN' FROM user_account WHERE user_id=?",admin));
        mvc.perform(get("/api/auth/me").header("Authorization","Bearer "+stale)).andExpect(status().isUnauthorized());
        schema.enforceSingleAdministrator();assertEquals(1,scalar("SELECT token_version FROM user_account WHERE user_id=?",extra));
    }
    @Test void loginErrorsDistinguishUnknownUserDisabledAccountAndWrongPassword() throws Exception {
        mvc.perform(post("/api/auth/login").contentType("application/json").content(json.writeValueAsString(map("username","not-existing-user","password","Test-Wrong-123!"))))
            .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.message").value("用户不存在")).andExpect(jsonPath("$.data").isEmpty());
        mvc.perform(post("/api/auth/login").contentType("application/json").content(json.writeValueAsString(map("username","scheduler","password","Test-Wrong-123!"))))
            .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.message").value("密码错误")).andExpect(jsonPath("$.data").isEmpty());
        superuser();clinic.accountEnabled(purchaser,map("enabled",false));
        for(String candidate:List.of("Purchaser-123!","Test-Wrong-123!"))
            mvc.perform(post("/api/auth/login").contentType("application/json").content(json.writeValueAsString(map("username","purchaser","password",candidate))))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.message").value("账号已停用，请联系管理员")).andExpect(jsonPath("$.data").isEmpty());
        superuser();clinic.accountEnabled(purchaser,map("enabled",true));
        mvc.perform(post("/api/auth/login").contentType("application/json").content(json.writeValueAsString(map("username","purchaser","password","Purchaser-123!"))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.token").isNotEmpty()).andExpect(jsonPath("$.data.role").value("PURCHASER"));
    }
    Map<String,Object> newCharge(long appointment){return db.queryForMap("SELECT * FROM charge_order WHERE appointment_id=?",appointment);}
    void deposit(long user,long appointment){as(user,Role.RESIDENT);clinic.prepay(appointment,map("request_key","prepay-"+appointment));}
    void cancelPrepaid(long user,long appointment){as(user,Role.RESIDENT);var quote=clinic.cancellationQuote(appointment);clinic.cancel(appointment,map("reason","模拟取消","expected_retained",quote.get("retained")));}
    Map<?,?> currentSummary(){superuser();return (Map<?,?>)clinic.finance(map("from",Rules.today().toString(),"to",Rules.today().toString())).get("summary");}
    @Test void prepaidBookingConsentDepositBalanceAndActualVaccinationAreSeparate(){
        long s=shift(2,2),u=resident("prepaid-flow"),other=resident("prepaid-other");as(u,Role.RESIDENT);
        assertThrows(BusinessException.class,()->clinic.book(map("shift_id",s,"request_key","missing-consent")));
        long a=prepaidBook(u,s);assertEquals(new BigDecimal("24.00"),newCharge(a).get("prepayment_amount"));assertEquals("PREPAY_PENDING",newCharge(a).get("status"));assertEquals(0,scalar("SELECT COUNT(*) FROM money_transaction"));stock(100,2);
        as(other,Role.RESIDENT);assertThrows(BusinessException.class,()->clinic.prepay(a,map("request_key","other-pays")));as(u,Role.RESIDENT);
        clinic.prepay(a,map("request_key","same-payment"));clinic.prepay(a,map("request_key","same-payment"));clinic.prepay(a,map("request_key","repeated-click"));
        assertEquals(1,scalar("SELECT COUNT(*) FROM money_transaction WHERE type='PREPAYMENT' AND simulated=1"));assertEquals(new BigDecimal("24.00"),currentSummary().get("collected"));stock(100,2);
        start(s);charge(a);schedule();assertThrows(BusinessException.class,()->complete(a));
        as(u,Role.RESIDENT);clinic.simulateBalance(a,map("request_key","balance-"+a));clinic.simulateBalance(a,map("request_key","balance-"+a));
        assertEquals(new BigDecimal("96.00"),db.queryForObject("SELECT amount FROM money_transaction WHERE type='COLLECTION'",BigDecimal.class));
        assertEquals(new BigDecimal("120.00"),currentSummary().get("collected"));stock(100,2);complete(a);stock(99,1);
    }
    @Test void earlyCancellationRefundsDepositAndLateCancellationRetainsOnlyDeposit(){
        long s=shift(4,2),u=resident("early-cancel"),v=resident("late-cancel");long a=prepaidBook(u,s);deposit(u,a);cancelPrepaid(u,a);cancelPrepaid(u,a);
        assertEquals("REFUNDED",newCharge(a).get("status"));assertEquals(new BigDecimal("0.00"),newCharge(a).get("final_receivable"));assertEquals(1,scalar("SELECT COUNT(*) FROM money_transaction WHERE type='PREPAY_REFUND'"));
        long b=prepaidBook(v,s);deposit(v,b);db.update("UPDATE shift SET starts_at=?,ends_at=? WHERE shift_id=?",Rules.now().plusHours(23),Rules.now().plusHours(24),s);
        as(v,Role.RESIDENT);var quote=clinic.cancellationQuote(b);assertEquals(new BigDecimal("24.00"),quote.get("retained"));
        assertThrows(BusinessException.class,()->clinic.cancel(b,map("reason","旧报价","expected_retained","0.00")));assertEquals("BOOKED",db.queryForObject("SELECT status FROM appointment WHERE appointment_id=?",String.class,b));
        cancelPrepaid(v,b);assertEquals("RETAINED",newCharge(b).get("status"));assertEquals(new BigDecimal("24.00"),newCharge(b).get("retained_amount"));
        var summary=currentSummary();assertEquals(new BigDecimal("48.00"),summary.get("collected"));assertEquals(new BigDecimal("24.00"),summary.get("refunded"));assertEquals(new BigDecimal("24.00"),summary.get("net_collected"));assertEquals(new BigDecimal("24.00"),summary.get("cancellation_fee"));assertEquals(new BigDecimal("24.00"),summary.get("receivable"));stock(100,4);
    }
    @Test void noShowRetainsPaidDepositButDoesNotInventUnpaidFees(){
        long s=shift(3,2),u=resident("paid-no-show"),v=resident("unpaid-no-show"),a=prepaidBook(u,s),b=prepaidBook(v,s);deposit(u,a);
        db.update("UPDATE shift SET starts_at=?,ends_at=? WHERE shift_id=?",Rules.now().minusHours(2),Rules.now().minusHours(1),s);schedule();clinic.close(s,map("service_checked",true),false);clinic.close(s,map("service_checked",true),false);
        assertEquals("RETAINED",newCharge(a).get("status"));assertEquals("VOID",newCharge(b).get("status"));assertEquals("NO_SHOW",newCharge(a).get("retained_reason"));stock(100,0);
        assertEquals(new BigDecimal("24.00"),currentSummary().get("no_show_fee"));assertEquals(1,scalar("SELECT COUNT(*) FROM money_transaction"));
    }
    @Test void institutionCancellationAndFailedPrecheckRefundAutomatically(){
        long s=shift(2,2),u=resident("institution-refund"),a=prepaidBook(u,s);deposit(u,a);schedule();clinic.close(s,map("reason","机构取消"),true);stock(100,0);
        assertEquals("REFUNDED",newCharge(a).get("status"));
        long s2=shift(2,3),v=resident("precheck-refund"),b=prepaidBook(v,s2);deposit(v,b);start(s2);schedule();clinic.precheck(b,map("professional_id",staff,"result","FAIL","reason","专业核查未通过","precheck_ref","虚构核查"));
        assertEquals("REFUNDED",newCharge(b).get("status"));assertEquals(new BigDecimal("0.00"),currentSummary().get("net_collected"));assertEquals(2,scalar("SELECT COUNT(*) FROM money_transaction WHERE type='PREPAY_REFUND'"));stock(100,2);
    }
    @Test void paidBalanceAndDepositBothRefundWhenNoVaccinationOccurs(){
        long s=shift(2,2),u=resident("fully-refund"),a=prepaidBook(u,s);deposit(u,a);start(s);charge(a);schedule();clinic.simulateBalance(a,map("request_key","full-balance"));clinic.notVaccinated(a,map("reason","现场最终未接种"));
        assertEquals("REFUNDED",newCharge(a).get("status"));assertEquals(2,scalar("SELECT COUNT(*) FROM money_transaction WHERE original_money_id IS NOT NULL AND simulated=1"));
        assertEquals(new BigDecimal("120.00"),currentSummary().get("refunded"));assertEquals(new BigDecimal("0.00"),currentSummary().get("net_collected"));stock(100,2);
    }
    @Test void simulatedRefundFailureRollsBackCancellationAndFreeReservationNeedsNoPayment(){
        long s=shift(2,2),u=resident("refund-rollback"),a=prepaidBook(u,s);deposit(u,a);
        db.execute("CREATE TRIGGER fail_money BEFORE INSERT ON money_transaction FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='test refund failure'");
        assertThrows(Exception.class,()->cancelPrepaid(u,a));assertEquals("PREPAID",newCharge(a).get("status"));assertEquals("BOOKED",db.queryForObject("SELECT status FROM appointment WHERE appointment_id=?",String.class,a));assertEquals(1,scalar("SELECT COUNT(*) FROM money_transaction"));stock(100,2);db.execute("DROP TRIGGER fail_money");cancelPrepaid(u,a);
        superuser();db.update("UPDATE vaccine_batch SET service_category='PROGRAM' WHERE batch_id=?",batch);price(BigDecimal.ZERO,BigDecimal.ZERO);long s2=shift(1,3),v=resident("prepaid-free"),b=prepaidBook(v,s2);assertEquals("FREE",newCharge(b).get("status"));assertEquals(new BigDecimal("0.00"),newCharge(b).get("prepayment_amount"));
        start(s2);charge(b);complete(b);assertEquals(2,scalar("SELECT COUNT(*) FROM money_transaction"));stock(99,2);
    }
    @Test void simulatedPaymentHttpUsesServerAmountAndRejectsOtherResident() throws Exception {
        long s=shift(2,2),u=resident("http-prepay"),other=resident("http-prepay-other"),a=prepaidBook(u,s);
        mvc.perform(post("/api/appointments/"+a+"/prepay").header("Authorization","Bearer "+jwt.generateToken(other,Role.RESIDENT)).contentType("application/json").content(json.writeValueAsString(map("request_key","foreign-payment"))))
            .andExpect(status().isBadRequest());
        mvc.perform(post("/api/appointments/"+a+"/prepay").header("Authorization","Bearer "+jwt.generateToken(u,Role.RESIDENT)).contentType("application/json").content(json.writeValueAsString(map("request_key","http-payment","amount","0.01","simulated",0))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.amount").value(24.0)).andExpect(jsonPath("$.data.simulated").value(1)).andExpect(jsonPath("$.data.source_system").value("SIMULATOR"));
        mvc.perform(get("/api/appointments/"+a+"/cancellation-quote").header("Authorization","Bearer "+jwt.generateToken(u,Role.RESIDENT)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.refund").value(24.0)).andExpect(jsonPath("$.data.retained").value(0.0));
        assertEquals(1,scalar("SELECT COUNT(*) FROM money_transaction"));stock(100,2);
    }
    @Test void prepaymentRefundAcrossPeriodsDoesNotRewriteOriginalCashDate(){
        long s=shift(1,2),u=resident("simulated-cross-period"),a=prepaidBook(u,s);deposit(u,a);
        db.update("UPDATE money_transaction SET occurred_at=? WHERE type='PREPAYMENT'",Rules.now().minusDays(1));cancelPrepaid(u,a);
        superuser();var yesterday=(Map<?,?>)clinic.finance(map("from",Rules.today().minusDays(1).toString(),"to",Rules.today().minusDays(1).toString())).get("summary");
        assertEquals(new BigDecimal("24.00"),yesterday.get("net_collected"));assertEquals(new BigDecimal("-24.00"),currentSummary().get("net_collected"));
    }
}
