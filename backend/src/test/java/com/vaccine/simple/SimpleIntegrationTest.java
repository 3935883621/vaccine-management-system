package com.vaccine.simple;

import com.vaccine.common.BusinessException;
import com.vaccine.security.*;
import com.vaccine.security.Role;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.context.annotation.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import java.sql.DriverManager;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Opt-in, real MySQL. Never deletes a production database. */
@SpringBootTest(properties={"simple.runtime-dir=../.runtime/simple-tests","simple.identity-dir=../.runtime/simple-tests/identity","simple.appointment-timeout-enabled=false"})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named="MYSQL_SIMPLE_TEST",matches="true")
class SimpleIntegrationTest {
    static final String DB="vaccine_simple_test_"+UUID.randomUUID().toString().replace("-","");
    static String server,user,password;
    @DynamicPropertySource static void database(DynamicPropertyRegistry registry) throws Exception {
        var yaml=new YamlPropertiesFactoryBean();yaml.setResources(new ClassPathResource("application.yml"));var props=Objects.requireNonNull(yaml.getObject());
        user=System.getenv().getOrDefault("MYSQL_TEST_USER",props.getProperty("spring.datasource.username"));password=System.getenv().getOrDefault("MYSQL_TEST_PASSWORD",props.getProperty("spring.datasource.password"));
        server=System.getenv().getOrDefault("MYSQL_TEST_SERVER","jdbc:mysql://localhost:3306/");
        try(var c=DriverManager.getConnection(server,user,password);var s=c.createStatement()){s.execute("CREATE DATABASE `"+DB+"` CHARACTER SET utf8mb4");}
        registry.add("spring.datasource.url",()->server+DB+"?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai");registry.add("spring.datasource.username",()->user);registry.add("spring.datasource.password",()->password);
    }
    static class MutableClock extends Clock {
        final AtomicReference<Instant> instant=new AtomicReference<>();
        void set(LocalDateTime time) { instant.set(time.atZone(getZone()).toInstant()); }
        public ZoneId getZone(){return ZoneId.of("Asia/Shanghai");}public Clock withZone(ZoneId zone){return Clock.fixed(instant(),zone);}public Instant instant(){return instant.get();}
    }
    @TestConfiguration static class TimeConfig { @Bean @Primary MutableClock testClock(){var c=new MutableClock();c.set(LocalDateTime.of(2030,1,1,8,0));return c;} }
    @Autowired AccountService accounts;
    @Autowired InventoryService inventory;
    @Autowired ScheduleService schedule;
    @Autowired RoomService rooms;
    @Autowired SimpleSettings settings;
    @Autowired SimpleSchema schema;
    @Autowired JdbcTemplate db;
    @Autowired MockMvc mvc;
    @Autowired JwtUtil jwt;
    @Autowired ObjectMapper json;
    @Autowired MutableClock clock;
    @Autowired AppointmentTimeoutService timeout;
    long admin,scheduler,scheduler2,warehouse,nurseUser,nurse2User,nurse,nurse2,vaccine,room;
    static final LocalDateTime BASE=LocalDateTime.of(2030,1,1,8,0),START=BASE.plusDays(1).withHour(9);
    Map<String,Object> m(Object... pairs){var out=new LinkedHashMap<String,Object>();for(int i=0;i<pairs.length;i+=2)out.put(pairs[i].toString(),pairs[i+1]);return out;}
    long n(Map<String,Object> row,String key){return Input.n(row,key);}
    long scalar(String sql,Object... args){return db.queryForObject(sql,Long.class,args);}
    void as(long id,Role role){UserContext.set(new UserContext.LoginPrincipal(id,role));}
    Map<String,Object> accountData(String name,Role role){return m("username",name,"password","Test-Password-123!","display_name",name,"phone","13800000000","role",role.name(),"qualification_ref","虚构资格核验","training_ref","虚构培训核验");}
    long account(String name,Role role){as(admin,Role.SUPER_ADMIN);return n(accounts.create(accountData(name,role)),"user_id");}
    long resident(String name){return n(accounts.register(m("username",name,"password","Test-Password-123!","name",name,"phone","13800000000","birth_date","2000-01-01","document_type","PASSPORT","document_no","FAKE-"+name.replace('_','-'))),"user_id");}
    Map<String,Object> vaccineData(String batch){return m("name","虚构验证疫苗","specification","1剂/支","manufacturer","虚构企业","license_holder","虚构持有人","batch_no",batch,"expiry_date","2031-12-31","service_category","NON_PROGRAM");}
    Map<String,Object> receiptData(String key,int q){return m("vaccine_id",vaccine,"request_key",key,"voucher_line",key,"quantity",q,"packaging",q+"剂","source_cdc","虚构来源","distributor","虚构配送","acceptance_ref","虚构验收","temperature_ref","虚构温度","received_at",BASE.minusHours(1).toString());}
    Map<String,Object> draftData(LocalDateTime start,int capacity,long nurseId){return m("room_id",room,"nurse_id",nurseId,"vaccine_id",vaccine,"starts_at",start.toString(),"ends_at",start.plusHours(1).toString(),"capacity",capacity);}
    long draft(LocalDateTime start,int cap,long nurseId){as(scheduler,Role.SCHEDULER);return n(schedule.draft(null,draftData(start,cap,nurseId)),"shift_id");}
    long published(int cap){long id=draft(START,cap,nurse);schedule.publish(id);return id;}
    long book(long resident,long shift){as(resident,Role.RESIDENT);return n(schedule.book(m("shift_id",shift,"request_key",UUID.randomUUID().toString())),"appointment_id");}
    void stock(int physical,int reserved){var v=db.queryForMap("SELECT * FROM vaccine WHERE vaccine_id=?",vaccine);assertEquals(physical,n(v,"physical_quantity"));assertEquals(reserved,n(v,"reserved_quantity"));}
    Map<String,Object> completion(LocalDateTime actual){return m("actual_time",actual.toString(),"vaccination_site","虚构部位","administration_route","虚构途径","dose_description","虚构1剂","trace_code","FAKE-TRACE","late_reason","虚构补录原因","vaccination_notes","仅软件验证");}
    void pass(long ap){as(nurseUser,Role.NURSE);schedule.precheck(ap,m("result","PASS","precheck_ref","虚构核查","consent_ref","虚构告知"));}
    void reconcile(){as(warehouse,Role.WAREHOUSE_ADMIN);for(var r:inventory.checkInventory()){assertEquals(0,n(r,"physical_difference"));assertEquals(0,n(r,"reserved_difference"));}}
    @BeforeEach void setup(){
        clock.set(BASE);for(String name:List.of("fail_receipt","fail_publish","fail_complete","fail_close","fail_nurse","fail_timeout"))db.execute("DROP TRIGGER IF EXISTS "+name);
        for(String table:List.of("appointment","shift","stock_receipt","vaccine","nurse","resident","vaccination_room"))db.update("DELETE FROM "+table);
        admin=scalar("SELECT user_id FROM user_account WHERE role='SUPER_ADMIN'");db.update("DELETE FROM user_account WHERE user_id<>?",admin);
        as(admin,Role.SUPER_ADMIN);room=n(rooms.save(null,m("code","ROOM-A","name","验证A室","location","一楼A","max_shift_capacity",10)),"room_id");
        scheduler=account("scheduler",Role.SCHEDULER);scheduler2=account("scheduler2",Role.SCHEDULER);warehouse=account("warehouse",Role.WAREHOUSE_ADMIN);nurseUser=account("nurse",Role.NURSE);nurse2User=account("nurse2",Role.NURSE);
        nurse=scalar("SELECT nurse_id FROM nurse WHERE user_id=?",nurseUser);nurse2=scalar("SELECT nurse_id FROM nurse WHERE user_id=?",nurse2User);
        as(warehouse,Role.WAREHOUSE_ADMIN);vaccine=n(inventory.save(null,vaccineData("BATCH-A")),"vaccine_id");inventory.receipt(receiptData("INITIAL",20));
    }
    @AfterEach void clear(){UserContext.clear();}
    @AfterAll static void cleanup() throws Exception {if(!DB.matches("vaccine_simple_test_[a-f0-9]{32}"))throw new IllegalStateException("unsafe database");try(var c=DriverManager.getConnection(server,user,password);var s=c.createStatement()){s.execute("DROP DATABASE `"+DB+"`");}}
    @Test void schemaHasExactlyEightTablesThirteenForeignKeysAndFiveRoles() throws Exception {
        assertEquals(SimpleSchema.TABLES,new HashSet<>(db.queryForList("SELECT table_name FROM information_schema.tables WHERE table_schema=DATABASE()",String.class)));
        assertEquals(13,scalar("SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema=DATABASE() AND referenced_table_name IS NOT NULL"));assertEquals(5,Role.values().length);
        assertFalse(SimpleSchema.allowedDatabase("vaccine_single_v13"));assertFalse(SimpleSchema.allowedDatabase("vaccine_db"));assertTrue(SimpleSchema.allowedDatabase(DB));schema.run(null);
        assertEquals(0,scalar("SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND column_name IN ('payment_deadline','observation_end','charge_id')"));
    }
    @Test void internalAccountsAreAtomicAndWhitelistBound() {
        as(admin,Role.SUPER_ADMIN);assertThrows(BusinessException.class,()->accounts.create(accountData("badadmin",Role.SUPER_ADMIN)));assertThrows(BusinessException.class,()->accounts.create(accountData("badresident",Role.RESIDENT)));
        var bad=accountData("broken_nurse",Role.NURSE);bad.remove("training_ref");assertThrows(BusinessException.class,()->accounts.create(bad));assertEquals(0,scalar("SELECT COUNT(*) FROM user_account WHERE username='broken_nurse'"));
        long id=account("warehouse2",Role.WAREHOUSE_ADMIN);assertEquals(admin,scalar("SELECT created_by_user_id FROM user_account WHERE user_id=?",id));
        for(Role role:List.of(Role.SCHEDULER,Role.WAREHOUSE_ADMIN,Role.NURSE,Role.RESIDENT)){as(role==Role.NURSE?nurseUser:warehouse,role);assertThrows(BusinessException.class,()->accounts.create(accountData("forged",Role.NURSE)));}
    }
    @Test void initializerRejectsOldDatabaseBeforeAnyDdl() {
        var source=org.mockito.Mockito.mock(javax.sql.DataSource.class);var jdbc=org.mockito.Mockito.mock(JdbcTemplate.class);
        org.mockito.Mockito.when(jdbc.queryForObject("SELECT DATABASE()",String.class)).thenReturn("vaccine_single_v13");
        var guarded=new SimpleSchema(jdbc,source,settings,new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder(),clock);
        assertThrows(IllegalStateException.class,()->guarded.run(null));org.mockito.Mockito.verifyNoInteractions(source);
    }
    @Test void publicRegistrationDoesNotAcceptRoleElevationOrExposeIdentity() {
        var data=m("username","role_attack","password","Test-Password-123!","name","虚构居民","phone","13800000000","birth_date","2000-01-01","document_type","PASSPORT","document_no","FAKE-ROLE-ATTACK","role","SUPER_ADMIN");
        long user=n(accounts.register(data),"user_id");assertEquals("RESIDENT",db.queryForObject("SELECT role FROM user_account WHERE user_id=?",String.class,user));assertEquals(1,scalar("SELECT COUNT(*) FROM user_account WHERE role='SUPER_ADMIN'"));
    }
    @Test void staleVersionIsRecheckedInsideBusinessLock() {
        db.update("UPDATE user_account SET token_version=token_version+1 WHERE user_id=?",warehouse);
        UserContext.set(new UserContext.LoginPrincipal(warehouse,Role.WAREHOUSE_ADMIN,0L));assertThrows(BusinessException.class,()->inventory.receipt(receiptData("STALE",1)));stock(20,0);
    }
    @Test void loginMessagesTokenRevocationAndOldIssuer() throws Exception {
        mvc.perform(post("/api/auth/login").contentType("application/json").content(json.writeValueAsString(m("username","missing","password","Wrong-password")))).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.message").value("用户不存在"));
        mvc.perform(post("/api/auth/login").contentType("application/json").content(json.writeValueAsString(m("username","scheduler","password","Wrong-password")))).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.message").value("密码错误"));
        String token=jwt.generateToken(scheduler,Role.SCHEDULER,0);as(admin,Role.SUPER_ADMIN);accounts.enable(scheduler,m("enabled",false));
        mvc.perform(get("/api/shifts").header("Authorization","Bearer "+token)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/login").contentType("application/json").content(json.writeValueAsString(m("username","scheduler","password","Test-Password-123!")))).andExpect(status().isForbidden()).andExpect(jsonPath("$.message").value("账号已停用"));
        as(admin,Role.SUPER_ADMIN);accounts.enable(scheduler,m("enabled",true));as(scheduler,Role.SCHEDULER);accounts.password(m("old_password","Test-Password-123!","new_password","Changed-Password-123!"));mvc.perform(get("/api/shifts").header("Authorization","Bearer "+jwt.generateToken(scheduler,Role.SCHEDULER,2))).andExpect(status().isUnauthorized());
        var yaml=new YamlPropertiesFactoryBean();yaml.setResources(new ClassPathResource("application.yml"));String secret=yaml.getObject().getProperty("jwt.secret");String old=io.jsonwebtoken.Jwts.builder().issuer("single-institution-v13").subject(""+admin).claim("role","SUPER_ADMIN").claim("version",0).signWith(io.jsonwebtoken.security.Keys.hmacShaKeyFor(secret.getBytes(java.nio.charset.StandardCharsets.UTF_8))).compact();
        mvc.perform(get("/api/accounts").header("Authorization","Bearer "+old)).andExpect(status().isUnauthorized());
    }
    @Test void residentIdentityIsEncryptedAndBoundToProfileId() {
        long user=resident("resident_a");as(user,Role.RESIDENT);var profile=(Map<String,Object>)accounts.me().get("profile");assertNotNull(profile.get("resident_id"));assertFalse(profile.containsKey("document_cipher"));assertFalse(profile.containsKey("document_digest"));
        var stored=db.queryForMap("SELECT * FROM resident WHERE user_id=?",user);assertFalse(stored.get("document_cipher").toString().contains("FAKE-resident_a"));
        long s=published(2),ap=book(user,s);assertEquals(stored.get("resident_id"),db.queryForMap("SELECT resident_id FROM appointment WHERE appointment_id=?",ap).get("resident_id"));
        assertThrows(BusinessException.class,()->accounts.profile(m("name","changed","phone","13800000000","birth_date","2000-01-01")));
    }
    @Test void superAdminHasManagementAccessAndWarehouseCannotReadIdentities() throws Exception {
        String token=jwt.generateToken(admin,Role.SUPER_ADMIN,0);
        for(String path:List.of("/api/vaccines","/api/receipts","/api/shifts"))mvc.perform(post(path).header("Authorization","Bearer "+token).contentType("application/json").content("{}")).andExpect(status().isBadRequest());
        mvc.perform(post("/api/appointments").header("Authorization","Bearer "+token).contentType("application/json").content("{}")).andExpect(status().isForbidden());
        for(String path:List.of("/api/appointments","/api/nurses","/api/accounts","/api/resident/vaccines"))mvc.perform(get(path).header("Authorization","Bearer "+jwt.generateToken(warehouse,Role.WAREHOUSE_ADMIN,0))).andExpect(status().isForbidden());
        as(admin,Role.SUPER_ADMIN);assertFalse(json.writeValueAsString(schedule.summary()).contains("resident_name"));
    }
    @Test void superAdminCanRunAllManagementStagesWithActualAuditIdentity() {
        as(admin,Role.SUPER_ADMIN);long v=n(inventory.save(null,vaccineData("ADMIN-BATCH")),"vaccine_id");
        var receipt=receiptData("ADMIN-RECEIPT",20);receipt.put("vaccine_id",v);inventory.receipt(receipt);
        long s=draft(START,5,nurse);as(admin,Role.SUPER_ADMIN);schedule.draft(s,draftData(START,5,nurse));schedule.publish(s);
        long ap=book(resident("admin_clinical"),s);clock.set(START);as(admin,Role.SUPER_ADMIN);
        schedule.precheck(ap,m("result","PASS","precheck_ref","核查","consent_ref","告知"));schedule.complete(ap,completion(START));
        assertEquals("超管代办 #"+admin,db.queryForObject("SELECT nurse_name_snapshot FROM appointment WHERE appointment_id=?",String.class,ap));
        clock.set(START.plusHours(1));schedule.close(s,false,m("service_checked",true));
        assertEquals(admin,scalar("SELECT closed_by_user_id FROM shift WHERE shift_id=?",s));
        assertEquals(admin,scalar("SELECT warehouse_user_id FROM vaccine WHERE vaccine_id=?",v));
        assertEquals(admin,scalar("SELECT warehouse_user_id FROM stock_receipt WHERE voucher_line='ADMIN-RECEIPT'"));
        assertFalse(schedule.appointments(Map.of()).isEmpty());inventory.checkInventory();stock(19,0);
    }
    @Test void receiptsAreIdempotentImmutableAndBatchIsolated() {
        as(warehouse,Role.WAREHOUSE_ADMIN);var data=receiptData("SECOND",3);long id=n(inventory.receipt(data),"receipt_id");assertEquals(id,n(inventory.receipt(data),"receipt_id"));stock(23,0);data.put("quantity",4);assertThrows(BusinessException.class,()->inventory.receipt(data));stock(23,0);
        var changed=vaccineData("BATCH-CHANGED");assertThrows(BusinessException.class,()->inventory.save(vaccine,changed));long other=n(inventory.save(null,vaccineData("BATCH-B")),"vaccine_id");assertEquals(0,scalar("SELECT physical_quantity FROM vaccine WHERE vaccine_id=?",other));reconcile();
    }
    @Test void draftOwnershipAndSuccessorClosingAudit() {
        long s=draft(START,5,nurse);as(scheduler2,Role.SCHEDULER);assertThrows(BusinessException.class,()->schedule.draft(s,draftData(START,5,nurse)));assertThrows(BusinessException.class,()->schedule.delete(s));assertThrows(BusinessException.class,()->schedule.publish(s));
        as(scheduler,Role.SCHEDULER);schedule.publish(s);schedule.publish(s);stock(20,5);as(scheduler2,Role.SCHEDULER);schedule.close(s,true,m("reason","虚构取消"));stock(20,0);assertEquals(scheduler2,scalar("SELECT closed_by_user_id FROM shift WHERE shift_id=?",s));reconcile();
    }
    @Test void sameRoomConflictsEvenWithDifferentNursesAndFifteenMinuteGapIsAllowed() {
        long first=published(5),overlap=draft(START,5,nurse2);assertThrows(BusinessException.class,()->schedule.publish(overlap));long adjacent=draft(START.plusMinutes(75),5,nurse2);schedule.publish(adjacent);stock(20,10);
        clock.set(START.plusHours(1));schedule.close(first,false,m("service_checked",true));clock.set(BASE);assertThrows(BusinessException.class,()->schedule.publish(overlap));reconcile();
    }
    @Test void arbitraryPeriodsAndLegacyDraftCannotBePublished(){
        as(scheduler,Role.SCHEDULER);assertThrows(BusinessException.class,()->schedule.draft(null,draftData(START.plusMinutes(1),5,nurse)));
        var invalid=draftData(START,5,nurse);invalid.put("ends_at",START.plusMinutes(59).toString());assertThrows(BusinessException.class,()->schedule.draft(null,invalid));
        long draft=draft(START,5,nurse);db.update("UPDATE shift SET ends_at=? WHERE shift_id=?",START.plusMinutes(59),draft);assertThrows(BusinessException.class,()->schedule.publish(draft));stock(20,0);
    }
    @Test void fifteenMinuteGapAlsoProtectsAgainstLegacyShiftBoundaries(){
        long first=published(5),next=draft(START.plusMinutes(75),5,nurse2);
        // Existing appointments keep their original legacy period, even when it was not a fixed slot.
        db.update("UPDATE shift SET ends_at=? WHERE shift_id=?",START.plusMinutes(61),first);
        assertThrows(BusinessException.class,()->schedule.publish(next));stock(20,5);
        db.update("UPDATE shift SET ends_at=? WHERE shift_id=?",START.plusMinutes(60),first);schedule.publish(next);stock(20,10);reconcile();
    }
    @Test void legacyNonTimetableShiftKeepsExistingAppointmentsButRejectsNewBookings(){
        long shift=published(5),existing=book(resident("legacy_existing"),shift);
        db.update("UPDATE shift SET starts_at=?,ends_at=? WHERE shift_id=?",START.plusMinutes(5),START.plusMinutes(65),shift);
        long fresh=resident("legacy_new");as(fresh,Role.RESIDENT);assertTrue(schedule.shifts(Map.of()).isEmpty());assertThrows(BusinessException.class,()->book(fresh,shift));
        clock.set(START.plusMinutes(5));as(nurseUser,Role.NURSE);schedule.notVaccinated(existing,m("reason","旧版预约按原时间办理"));assertEquals("NOT_VACCINATED",db.queryForObject("SELECT status FROM appointment WHERE appointment_id=?",String.class,existing));stock(20,5);reconcile();
    }
    @Test void capacityExpiryAndSharedStockChecks() {
        as(scheduler,Role.SCHEDULER);assertThrows(BusinessException.class,()->schedule.draft(null,draftData(START,11,nurse)));
        long first=published(10),second=draft(START.plusDays(1),10,nurse);schedule.publish(second);stock(20,20);assertThrows(BusinessException.class,()->draft(START.plusDays(2),1,nurse));
        as(admin,Role.SUPER_ADMIN);assertThrows(BusinessException.class,()->accounts.enable(nurseUser,m("enabled",false)));as(scheduler,Role.SCHEDULER);schedule.close(first,true,m("reason","取消"));schedule.close(second,true,m("reason","取消"));as(admin,Role.SUPER_ADMIN);accounts.enable(nurseUser,m("enabled",false));assertThrows(BusinessException.class,()->draft(START,1,nurse));
    }
    @Test void appointmentIsImmediateAndNeverExpiresAfterFifteenMinutes() {
        long s=published(2),user=resident("unpaid_free");long ap=book(user,s);clock.set(BASE.plusMinutes(16));assertEquals("BOOKED",schedule.appointments(Map.of()).getFirst().get("status"));stock(20,2);
        var row=db.queryForMap("SELECT * FROM appointment WHERE appointment_id=?",ap);assertFalse(row.containsKey("payment_deadline"));assertFalse(row.containsKey("charge_id"));
        as(user,Role.RESIDENT);schedule.cancel(ap,m("reason","取消"));long next=book(user,s);assertNotEquals(ap,next);stock(20,2);reconcile();
    }
    @Test void dailyServiceOccupancyAndRequestReplayDoNotReviveTerminalResults() {
        long s=published(2),second=draft(START.plusMinutes(75),2,nurse2);schedule.publish(second);long user=resident("daily_user");as(user,Role.RESIDENT);var request=m("shift_id",s,"request_key","DAILY-KEY");long ap=n(schedule.book(request),"appointment_id");assertEquals(ap,n(schedule.book(request),"appointment_id"));assertThrows(BusinessException.class,()->book(user,second));
        schedule.cancel(ap,m("reason","取消"));assertEquals("RESIDENT_CANCELLED",schedule.book(request).get("status"));long next=book(user,second);clock.set(START.plusMinutes(75));as(nurse2User,Role.NURSE);schedule.notVaccinated(next,m("reason","虚构未种"));as(user,Role.RESIDENT);assertThrows(BusinessException.class,()->book(user,s));
    }
    long otherVaccineShift(boolean sameVaccine) { return otherVaccineShift(sameVaccine,false); }
    long otherVaccineShift(boolean sameVaccine,boolean parallel) {
        long original=vaccine;as(warehouse,Role.WAREHOUSE_ADMIN);var data=vaccineData("OTHER-BATCH");if(!sameVaccine)data.put("name","另一种虚构疫苗");
        vaccine=n(inventory.save(null,data),"vaccine_id");inventory.receipt(receiptData("OTHER-RECEIPT",20));
        var candidate=draftData(parallel?START:START.plusMinutes(75),3,nurse2);if(parallel)candidate.put("room_id",secondRoom(6));as(scheduler,Role.SCHEDULER);long shift=n(schedule.draft(null,candidate),"shift_id");schedule.publish(shift);vaccine=original;return shift;
    }
    @Test void sameDayDifferentVaccinesAllowedAfterCompletedVaccination() {
        long first=published(3),second=otherVaccineShift(false),user=resident("two_vaccines");long ap=book(user,first);
        clock.set(START);pass(ap);schedule.complete(ap,completion(START));
        long next=book(user,second);assertNotEquals(ap,next);as(user,Role.RESIDENT);assertEquals(2,schedule.appointments(Map.of()).size());
        assertThrows(BusinessException.class,()->book(user,second));reconcile();
    }
    @Test void sameVaccineAcrossBatchesCannotBypassDailyRestriction() {
        long first=published(3),second=otherVaccineShift(true),user=resident("same_product");book(user,first);
        assertThrows(BusinessException.class,()->book(user,second));assertEquals(1,scalar("SELECT COUNT(*) FROM appointment"));
    }
    @Test void differentVaccinesStillCannotOverlapResidentTime() {
        long first=published(3),second=otherVaccineShift(false,true),user=resident("overlap_user");book(user,first);
        assertThrows(BusinessException.class,()->book(user,second));assertEquals(1,scalar("SELECT COUNT(*) FROM appointment"));
    }
    long secondRoom(int capacity){as(admin,Role.SUPER_ADMIN);return n(rooms.save(null,m("code","ROOM-B","name","验证B室","location","二楼B","max_shift_capacity",capacity)),"room_id");}
    @Test void differentRoomsParallelButNurseCannotBeDoubleBookedAndStockIsShared(){
        long other=secondRoom(6),first=published(10);var data=draftData(START,6,nurse);data.put("room_id",other);
        as(scheduler,Role.SCHEDULER);long conflict=n(schedule.draft(null,data),"shift_id");assertThrows(BusinessException.class,()->schedule.publish(conflict));
        data.put("nurse_id",nurse2);schedule.draft(conflict,data);schedule.publish(conflict);stock(20,16);
        assertEquals(2,schedule.shifts(m("status","PUBLISHED")).size());assertEquals(1,schedule.shifts(m("room_id",other)).size());
        assertThrows(BusinessException.class,()->draft(START.plusDays(1),5,nurse));
        schedule.close(first,true,m("reason","释放A"));stock(20,6);schedule.close(conflict,true,m("reason","释放B"));stock(20,0);reconcile();
    }
    @Test void parallelRoomsCompleteAndCloseIndependentlyAgainstSharedStock(){
        long other=secondRoom(6),first=published(6);var data=draftData(START,4,nurse2);data.put("room_id",other);long second=n(schedule.draft(null,data),"shift_id");schedule.publish(second);
        long apA=book(resident("room_a_resident"),first),apB=book(resident("room_b_resident"),second);stock(20,10);
        clock.set(START);pass(apA);schedule.complete(apA,completion(START));stock(19,9);
        as(nurseUser,Role.NURSE);assertThrows(BusinessException.class,()->schedule.precheck(apB,m("result","PASS","precheck_ref","错误跨室","consent_ref","错误")));
        as(nurse2User,Role.NURSE);schedule.precheck(apB,m("result","PASS","precheck_ref","B室核查","consent_ref","B室告知"));schedule.complete(apB,completion(START));stock(18,8);
        clock.set(START.plusHours(1));as(scheduler,Role.SCHEDULER);schedule.close(first,false,m("service_checked",true));stock(18,3);schedule.close(second,false,m("service_checked",true));stock(18,0);reconcile();
    }
    @Test void roomsAreAdminManagedAndPublishedResourcesAreProtected(){
        long other=secondRoom(3);as(scheduler,Role.SCHEDULER);var data=draftData(START,4,nurse);data.put("room_id",other);assertThrows(BusinessException.class,()->schedule.draft(null,data));
        assertThrows(BusinessException.class,()->rooms.save(null,m("code","ILLEGAL","name","错误","location","错误","max_shift_capacity",3)));
        data.put("capacity",3);long shift=n(schedule.draft(null,data),"shift_id");schedule.publish(shift);
        as(admin,Role.SUPER_ADMIN);assertThrows(BusinessException.class,()->rooms.enable(other,m("enabled",false)));
        assertThrows(BusinessException.class,()->rooms.save(other,m("code","ROOM-B","name","验证B室","location","二楼B","max_shift_capacity",2)));
        assertThrows(BusinessException.class,()->rooms.save(other,m("code","ROOM-B","name","改名","location","二楼B","max_shift_capacity",3)));
        schedule.close(shift,true,m("reason","取消"));rooms.save(other,m("code","ROOM-B","name","更新B室","location","三楼B","max_shift_capacity",3));rooms.enable(other,m("enabled",false));
        assertEquals("验证B室",db.queryForObject("SELECT room_name_snapshot FROM shift WHERE shift_id=?",String.class,shift));
        assertThrows(BusinessException.class,()->schedule.draft(null,data));
    }
    @Test void parallelPublicationSerializesSharedInventory() throws Exception {
        long other=secondRoom(20);as(admin,Role.SUPER_ADMIN);rooms.save(room,m("code","ROOM-A","name","验证A室","location","一楼A","max_shift_capacity",20));
        long first=draft(START,15,nurse);var data=draftData(START,15,nurse2);data.put("room_id",other);long second=n(schedule.draft(null,data),"shift_id");
        var pool=Executors.newFixedThreadPool(2);var go=new CountDownLatch(1);try{var results=new ArrayList<Future<Boolean>>();for(long id:List.of(first,second))results.add(pool.submit(()->{as(scheduler,Role.SCHEDULER);go.await();try{schedule.publish(id);return true;}catch(BusinessException e){return false;}finally{UserContext.clear();}}));go.countDown();int success=0;for(var f:results)if(f.get(30,TimeUnit.SECONDS))success++;assertEquals(1,success);stock(20,15);reconcile();}finally{pool.shutdownNow();}
    }
    @Test void oldSevenTableDatabaseMigratesWithoutChangingShiftOrAppointmentIds() throws Exception {
        long s=published(2),ap=book(resident("migration"),s);String fk=db.queryForObject("SELECT constraint_name FROM information_schema.key_column_usage WHERE table_schema=DATABASE() AND table_name='shift' AND column_name='room_id' AND referenced_table_name='vaccination_room'",String.class);
        db.execute("ALTER TABLE shift DROP FOREIGN KEY "+fk);db.execute("ALTER TABLE shift DROP KEY idx_room_time");db.execute("ALTER TABLE shift DROP COLUMN room_id,DROP COLUMN room_name_snapshot,DROP COLUMN room_location_snapshot");db.execute("DROP TABLE vaccination_room");
        schema.run(null);schema.run(null);assertEquals(1,scalar("SELECT COUNT(*) FROM appointment WHERE appointment_id=? AND shift_id=?",ap,s));assertEquals(1,scalar("SELECT COUNT(*) FROM shift s JOIN vaccination_room r ON r.room_id=s.room_id WHERE s.shift_id=? AND r.code='ROOM-A'",s));stock(20,2);reconcile();
    }
    @Test void twelveConcurrentBookingsCompeteForOneSlot() throws Exception {
        long s=published(1);var users=new ArrayList<Long>();for(int i=0;i<12;i++)users.add(resident("concurrent_"+i));var pool=Executors.newFixedThreadPool(12);var ready=new CountDownLatch(12);var go=new CountDownLatch(1);var futures=new ArrayList<Future<Boolean>>();
        try {for(long user:users)futures.add(pool.submit(()->{as(user,Role.RESIDENT);ready.countDown();go.await();try{schedule.book(m("shift_id",s,"request_key",UUID.randomUUID().toString()));return true;}catch(BusinessException e){return false;}finally{UserContext.clear();}}));assertTrue(ready.await(10,TimeUnit.SECONDS));go.countDown();int successes=0;for(var f:futures)if(f.get(30,TimeUnit.SECONDS))successes++;assertEquals(1,successes);assertEquals(1,scalar("SELECT COUNT(*) FROM appointment WHERE shift_id=?",s));stock(20,1);reconcile();}finally{go.countDown();pool.shutdownNow();}
    }
    void priceEquals(String expected,Object actual){assertEquals(0,new java.math.BigDecimal(expected).compareTo(new java.math.BigDecimal(actual.toString())));}
    @Test void bookingFeeIsSnapshottedAndReplayKeepsOriginalAmountAfterRepricing(){
        long shift=draft(START,3,nurse);schedule.price(shift,m("service_price","12.30"));schedule.publish(shift);long user=resident("fee_first");as(user,Role.RESIDENT);var request=m("shift_id",shift,"request_key","FEE-SNAPSHOT-KEY");var first=schedule.book(request);priceEquals("12.30",first.get("service_price_snapshot"));assertTrue(first.get("settlement_reference").toString().startsWith("SIM-"));assertEquals("BOOKED",first.get("status"));
        as(scheduler,Role.SCHEDULER);schedule.price(shift,m("service_price","45.60"));long other=resident("fee_second");long second=book(other,shift);priceEquals("45.60",db.queryForMap("SELECT * FROM appointment WHERE appointment_id=?",second).get("service_price_snapshot"));
        as(user,Role.RESIDENT);var replay=schedule.book(request);assertEquals(first,replay);priceEquals("45.60",schedule.shifts(Map.of()).getFirst().get("service_price"));priceEquals("12.30",schedule.appointments(Map.of()).getFirst().get("service_price_snapshot"));
        schedule.cancel(n(first,"appointment_id"),m("reason","外部办理取消"));priceEquals("12.30",schedule.book(request).get("service_price_snapshot"));assertEquals(first.get("settlement_reference"),schedule.book(request).get("settlement_reference"));stock(20,3);reconcile();
    }
    @Test void feeValidationRolesAndClientSnapshotForgeryAreRejected(){
        long shift=draft(START,3,nurse);for(Object value:List.of("-1","1.001","100000000","NaN","1e2","Infinity"))assertThrows(BusinessException.class,()->schedule.price(shift,m("service_price",value)));
        schedule.price(shift,m("service_price",99999999.99d));priceEquals("99999999.99",db.queryForMap("SELECT * FROM shift WHERE shift_id=?",shift).get("service_price"));
        as(scheduler2,Role.SCHEDULER);assertThrows(BusinessException.class,()->schedule.price(shift,m("service_price",1)));as(warehouse,Role.WAREHOUSE_ADMIN);assertThrows(BusinessException.class,()->schedule.price(shift,m("service_price",1)));
        as(scheduler,Role.SCHEDULER);schedule.price(shift,m("service_price","0.00"));schedule.publish(shift);long user=resident("fee_forge");as(user,Role.RESIDENT);assertThrows(BusinessException.class,()->schedule.book(m("shift_id",shift,"request_key","FORGED","service_price_snapshot",0)));assertThrows(BusinessException.class,()->schedule.book(m("shift_id",shift,"request_key","FORGED-REF","settlement_reference","PAID")));
        long ap=book(user,shift);priceEquals("0",db.queryForMap("SELECT * FROM appointment WHERE appointment_id=?",ap).get("service_price_snapshot"));clock.set(START);as(scheduler,Role.SCHEDULER);assertThrows(BusinessException.class,()->schedule.price(shift,m("service_price",20)));stock(20,3);
    }
    @Test void settlementReferenceIsAssociationOnlyAndHasManagementAudit(){
        long shift=published(3),user=resident("settlement_user"),ap=book(user,shift);as(user,Role.RESIDENT);assertThrows(BusinessException.class,()->schedule.settlement(ap,m("settlement_reference","SIM-FAKE")));as(nurseUser,Role.NURSE);assertThrows(BusinessException.class,()->schedule.settlement(ap,m("settlement_reference","SIM-FAKE")));
        as(scheduler,Role.SCHEDULER);schedule.settlement(ap,m("settlement_reference","SIM-EXTERNAL-001"));var row=db.queryForMap("SELECT * FROM appointment WHERE appointment_id=?",ap);assertEquals("BOOKED",row.get("status"));priceEquals("0",row.get("service_price_snapshot"));assertEquals("SIM-EXTERNAL-001",row.get("settlement_reference"));assertTrue(row.get("registration_history").toString().contains("SETTLEMENT_REFERENCE_UPDATED"));
        var list=schedule.appointments(Map.of()).getFirst();assertEquals("SIM-EXTERNAL-001",list.get("settlement_reference"));assertTrue(list.containsKey("service_price_snapshot"));assertThrows(BusinessException.class,()->schedule.settlement(ap,Map.of()));assertThrows(BusinessException.class,()->schedule.settlement(ap,m("settlement_reference","bad reference")));assertThrows(BusinessException.class,()->schedule.settlement(ap,m("settlement_reference","X".repeat(81))));
        as(admin,Role.SUPER_ADMIN);schedule.settlement(ap,m("settlement_reference",""));assertNull(db.queryForMap("SELECT * FROM appointment WHERE appointment_id=?",ap).get("settlement_reference"));assertEquals("BOOKED",db.queryForObject("SELECT status FROM appointment WHERE appointment_id=?",String.class,ap));stock(20,3);reconcile();
    }
    @Test void concurrentRepricingAndBookingProduceOneConsistentFeeSnapshot() throws Exception {
        long shift=published(3),user=resident("concurrent_price");var pool=Executors.newFixedThreadPool(2);var go=new CountDownLatch(1);
        try{var booking=pool.submit(()->{as(user,Role.RESIDENT);go.await();try{return schedule.book(m("shift_id",shift,"request_key","CONCURRENT-FEE"));}finally{UserContext.clear();}});var repricing=pool.submit(()->{as(scheduler,Role.SCHEDULER);go.await();try{schedule.price(shift,m("service_price","50.25"));}finally{UserContext.clear();}return true;});go.countDown();var booked=booking.get(30,TimeUnit.SECONDS);repricing.get(30,TimeUnit.SECONDS);var snapshot=new java.math.BigDecimal(booked.get("service_price_snapshot").toString());assertTrue(snapshot.compareTo(java.math.BigDecimal.ZERO)==0||snapshot.compareTo(new java.math.BigDecimal("50.25"))==0);as(scheduler,Role.SCHEDULER);schedule.price(shift,m("service_price","99.99"));priceEquals(snapshot.toString(),db.queryForMap("SELECT * FROM appointment WHERE appointment_id=?",booked.get("appointment_id")).get("service_price_snapshot"));stock(20,3);reconcile();}finally{go.countDown();pool.shutdownNow();}
    }
    @Test void feeAttributeMigrationPreservesExistingRecordsAndNeverResnapshots() throws Exception {
        long shift=published(3),ap=book(resident("fee_migration"),shift);db.execute("ALTER TABLE appointment DROP COLUMN service_price_snapshot,DROP COLUMN settlement_reference");db.execute("ALTER TABLE shift DROP COLUMN service_price");schema.run(null);var row=db.queryForMap("SELECT * FROM appointment WHERE appointment_id=?",ap);assertEquals("BOOKED",row.get("status"));priceEquals("0",row.get("service_price_snapshot"));assertNull(row.get("settlement_reference"));
        as(scheduler,Role.SCHEDULER);schedule.price(shift,m("service_price","20.15"));schema.run(null);priceEquals("0",db.queryForMap("SELECT * FROM appointment WHERE appointment_id=?",ap).get("service_price_snapshot"));assertEquals(13,scalar("SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema=DATABASE() AND referenced_table_name IS NOT NULL"));stock(20,3);reconcile();
    }
    @Test void minimalQuantityFlowTwentyTenNineteenZeroWithoutObservation() {
        long s=published(10),r1=resident("flow_a"),r2=resident("flow_b"),first=book(r1,s),second=book(r2,s);stock(20,10);as(r1,Role.RESIDENT);schedule.cancel(first,m("reason","取消"));stock(20,10);as(warehouse,Role.WAREHOUSE_ADMIN);assertEquals(0,n(inventory.checkInventory().getFirst(),"used_quantity"));
        clock.set(START);pass(second);schedule.complete(second,completion(START));stock(19,9);schedule.complete(second,completion(START));stock(19,9);
        clock.set(START.plusHours(1));as(scheduler,Role.SCHEDULER);schedule.close(s,false,m("service_checked",true));schedule.close(s,false,m("service_checked",true));stock(19,0);reconcile();assertEquals(1,n(inventory.checkInventory().getFirst(),"used_quantity"));
    }
    @Test void clinicalOwnershipPassAndTimeBounds() {
        long s=published(3),ap=book(resident("clinical"),s);clock.set(START);as(nurse2User,Role.NURSE);assertThrows(BusinessException.class,()->schedule.complete(ap,completion(START)));as(nurseUser,Role.NURSE);assertThrows(BusinessException.class,()->schedule.complete(ap,completion(START)));pass(ap);
        assertThrows(BusinessException.class,()->schedule.complete(ap,completion(START.minusSeconds(1))));assertThrows(BusinessException.class,()->schedule.complete(ap,completion(START.plusSeconds(1))));clock.set(START.plusHours(2));assertThrows(BusinessException.class,()->schedule.complete(ap,completion(START.plusHours(1))));
        schedule.complete(ap,completion(START.plusMinutes(30)));stock(19,2);assertThrows(BusinessException.class,()->schedule.notVaccinated(ap,m("reason","覆盖")));reconcile();
    }
    @Test void failedPrecheckNotVaccinatedAndNoShowDoNotConsumeStock() {
        long s=published(3),a1=book(resident("fail_check"),s),a2=book(resident("not_given"),s),a3=book(resident("no_show"),s);clock.set(START);as(nurseUser,Role.NURSE);schedule.precheck(a1,m("result","FAIL","precheck_ref","虚构核查","reason","虚构未通过"));schedule.notVaccinated(a2,m("reason","虚构未种"));stock(20,3);
        as(scheduler,Role.SCHEDULER);assertThrows(BusinessException.class,()->schedule.close(s,false,m("service_checked",true)));clock.set(START.plusHours(1));assertThrows(BusinessException.class,()->schedule.close(s,false,m("service_checked",false)));schedule.close(s,false,m("service_checked",true));stock(20,0);assertEquals("UNHANDLED",db.queryForObject("SELECT status FROM appointment WHERE appointment_id=?",String.class,a3));reconcile();assertEquals(0,n(inventory.checkInventory().getFirst(),"used_quantity"));
    }
    @Test void safeCatalogueAndScopedAppointmentLists() {
        long s=published(2),r1=resident("private_a"),r2=resident("private_b");book(r1,s);book(r2,s);as(r1,Role.RESIDENT);assertEquals(1,schedule.appointments(Map.of()).size());String data=Objects.toString(schedule.catalogue(Map.of()));assertFalse(data.contains("warehouse_user_id"));assertFalse(data.contains("physical_quantity"));assertTrue(data.contains("batch_no"));assertTrue(schedule.catalogue(m("q","不存在")).isEmpty());as(nurse2User,Role.NURSE);assertTrue(schedule.appointments(Map.of()).isEmpty());
    }
    @Test void onlySuperAdminCanUseRestoredDemoClock() throws Exception {
        mvc.perform(get("/api/demo-clock").header("Authorization","Bearer "+jwt.generateToken(scheduler,Role.SCHEDULER,0))).andExpect(status().isForbidden());
        mvc.perform(put("/api/demo-clock/control").header("Authorization","Bearer "+jwt.generateToken(nurseUser,Role.NURSE,0)).contentType("application/json").content("{\"action\":\"RESET\"}")).andExpect(status().isForbidden());
        String token=jwt.generateToken(admin,Role.SUPER_ADMIN,0);
        mvc.perform(put("/api/demo-clock/control").header("Authorization","Bearer "+token).contentType("application/json").content("{\"action\":\"SET\",\"mode\":\"FROZEN\",\"time\":\"2050-01-01T09:00:00\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.data.mode").value("FROZEN"));
        mvc.perform(put("/api/demo-clock/control").header("Authorization","Bearer "+token).contentType("application/json").content("{\"action\":\"RESET\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.data.mode").value("REAL"));
    }
    @Test void automaticTimeoutUsesEndBoundaryWithoutClosingShiftOrChangingStock() {
        long s=published(5),ap=book(resident("timeout_boundary"),s);
        clock.set(START.plusHours(1).minusSeconds(1));assertEquals(0,timeout.sweep());
        clock.set(START.plusHours(1));new AppointmentTimeoutJob(timeout,schema).scan();
        assertEquals("UNHANDLED",db.queryForObject("SELECT status FROM appointment WHERE appointment_id=?",String.class,ap));
        assertTrue(db.queryForObject("SELECT termination_reason FROM appointment WHERE appointment_id=?",String.class,ap).contains("非爽约"));
        assertEquals("PUBLISHED",db.queryForObject("SELECT status FROM shift WHERE shift_id=?",String.class,s));stock(20,5);
        assertEquals(0,timeout.sweep());clock.set(BASE);assertEquals(0,timeout.sweep());
        clock.set(START.plusHours(1));as(scheduler,Role.SCHEDULER);schedule.close(s,false,m("service_checked",true));schedule.close(s,false,m("service_checked",true));stock(20,0);reconcile();
    }
    @Test void appointmentQueryRepairsTimeoutAndPreservesOtherTerminalStates() {
        long s=published(5),firstUser=resident("timeout_done"),a1=book(firstUser,s),a2=book(resident("timeout_cancel"),s);
        schedule.cancel(a2,m("reason","主动取消"));long a3=book(resident("timeout_notgiven"),s),a4=book(resident("timeout_unhandled"),s);
        clock.set(START);pass(a1);schedule.complete(a1,completion(START));as(nurseUser,Role.NURSE);schedule.notVaccinated(a3,m("reason","未种"));
        clock.set(START.plusHours(1));as(firstUser,Role.RESIDENT);schedule.appointments(Map.of());
        for(var pair:Map.of(a1,"COMPLETED",a2,"RESIDENT_CANCELLED",a3,"NOT_VACCINATED",a4,"UNHANDLED").entrySet())assertEquals(pair.getValue(),db.queryForObject("SELECT status FROM appointment WHERE appointment_id=?",String.class,pair.getKey()));
        stock(19,4);reconcile();
    }
    @Test void timeoutFailureRollsBackAndCanBeRetried() {
        long s=published(5),ap=book(resident("timeout_retry"),s);clock.set(START.plusHours(1));
        db.execute("CREATE TRIGGER fail_timeout BEFORE UPDATE ON appointment FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='timeout rollback'");
        assertThrows(Exception.class,()->timeout.sweep());assertEquals("BOOKED",db.queryForObject("SELECT status FROM appointment WHERE appointment_id=?",String.class,ap));
        db.execute("DROP TRIGGER fail_timeout");assertEquals(1,timeout.sweep());stock(20,5);
    }
    @Test void nurseConfirmsNoShowOnlyAfterEndAndNeverInfersItFromTimeout() {
        long s=published(3),ap=book(resident("nurse_noshow"),s);clock.set(START);as(nurseUser,Role.NURSE);
        var data=m("reason","现场核实未到","evidence_ref","签到及现场核实记录");assertThrows(BusinessException.class,()->schedule.noShow(ap,data));
        clock.set(START.plusHours(1));timeout.sweep();as(admin,Role.SUPER_ADMIN);assertThrows(BusinessException.class,()->schedule.noShow(ap,data));
        as(nurse2User,Role.NURSE);assertThrows(BusinessException.class,()->schedule.noShow(ap,data));as(nurseUser,Role.NURSE);schedule.noShow(ap,data);
        assertEquals("NO_SHOW",db.queryForObject("SELECT status FROM appointment WHERE appointment_id=?",String.class,ap));
        assertTrue(db.queryForObject("SELECT registration_history FROM appointment WHERE appointment_id=?",String.class,ap).contains("NURSE_CONFIRMED_NO_SHOW"));
        assertThrows(BusinessException.class,()->schedule.complete(ap,completion(START)));assertEquals(0,timeout.sweep());stock(20,3);
    }
    @Test void lateRegistrationAfterShiftClosePreservesStockAndAudit() {
        long s=published(5),ap=book(resident("late_closed"),s);clock.set(START.plusHours(2));timeout.sweep();
        as(scheduler,Role.SCHEDULER);schedule.close(s,false,m("service_checked",true));stock(20,0);as(nurseUser,Role.NURSE);
        assertThrows(BusinessException.class,()->schedule.precheck(ap,m("result","PASS","precheck_ref","现场核查","consent_ref","现场告知","precheck_actual_time",START.toString())));
        schedule.precheck(ap,m("result","PASS","precheck_ref","现场核查","consent_ref","现场告知","precheck_actual_time",START.toString(),"late_reason","事后补登现场记录"));
        assertThrows(BusinessException.class,()->schedule.noShow(ap,m("reason","未到","evidence_ref","核实")));
        schedule.complete(ap,completion(START.plusMinutes(10)));schedule.complete(ap,completion(START.plusMinutes(10)));stock(19,0);reconcile();
        var row=db.queryForMap("SELECT * FROM appointment WHERE appointment_id=?",ap);assertNotNull(row.get("timeout_at"));assertNotNull(row.get("recorded_at"));assertTrue(row.get("registration_history").toString().contains("UNHANDLED"));
    }
    @Test void closedShiftLateCompletionCannotStealFutureReservations() {
        long s=published(10),ap=book(resident("late_reserved"),s);clock.set(START);pass(ap);clock.set(START.plusHours(1));timeout.sweep();as(scheduler,Role.SCHEDULER);schedule.close(s,false,m("service_checked",true));
        long b=draft(START.plusDays(1),10,nurse);schedule.publish(b);long c=draft(START.plusDays(2),10,nurse);schedule.publish(c);stock(20,20);
        as(nurseUser,Role.NURSE);assertThrows(BusinessException.class,()->schedule.complete(ap,completion(START.plusMinutes(10))));stock(20,20);
        as(scheduler,Role.SCHEDULER);schedule.close(c,true,m("reason","核实未来库存安排"));as(nurseUser,Role.NURSE);schedule.complete(ap,completion(START.plusMinutes(10)));stock(19,10);reconcile();
    }
    @Test void legacyInferredNoShowIsReclassifiedIdempotentlyWithoutLosingHistory() throws Exception {
        long s=published(3),ap=book(resident("legacy_noshow"),s);db.update("UPDATE appointment SET status='NO_SHOW',termination_reason='旧系统自动推断',result_at=? WHERE appointment_id=?",START,ap);
        schema.run(null);schema.run(null);var row=db.queryForMap("SELECT * FROM appointment WHERE appointment_id=?",ap);assertEquals("UNHANDLED",row.get("status"));assertNull(row.get("result_at"));assertTrue(row.get("registration_history").toString().contains("旧系统自动推断"));
        clock.set(START.plusHours(1));as(nurseUser,Role.NURSE);schedule.noShow(ap,m("reason","现场核实未到","evidence_ref","现场核实记录"));schema.run(null);assertEquals("NO_SHOW",db.queryForObject("SELECT status FROM appointment WHERE appointment_id=?",String.class,ap));
    }
    @Test void obsoleteRoutesAreNotRegistered() throws Exception {
        for(String path:List.of("/api/finance","/api/ledger"))mvc.perform(get(path).header("Authorization","Bearer "+jwt.generateToken(admin,Role.SUPER_ADMIN,0))).andExpect(status().isNotFound());
        for(String path:List.of("/api/appointments/1/prepay","/api/appointments/1/simulate-balance","/api/records/1/observation"))mvc.perform(post(path).header("Authorization","Bearer "+jwt.generateToken(admin,Role.SUPER_ADMIN,0)).contentType("application/json").content("{}")).andExpect(status().isNotFound());
    }
    @Test void receiptFailureRollsBackFactAndQuantity() {
        db.execute("CREATE TRIGGER fail_receipt BEFORE UPDATE ON vaccine FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='fixture rollback'");as(warehouse,Role.WAREHOUSE_ADMIN);assertThrows(Exception.class,()->inventory.receipt(receiptData("FAIL",2)));assertEquals(0,scalar("SELECT COUNT(*) FROM stock_receipt WHERE request_key='FAIL'"));stock(20,0);
    }
    @Test void publishFailureRollsBackReservation() {
        long s=draft(START,5,nurse);db.execute("CREATE TRIGGER fail_publish BEFORE UPDATE ON shift FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='fixture rollback'");assertThrows(Exception.class,()->schedule.publish(s));stock(20,0);assertEquals("DRAFT",db.queryForObject("SELECT status FROM shift WHERE shift_id=?",String.class,s));
    }
    @Test void completionFailureRollsBackStockAndResult() {
        long s=published(5),ap=book(resident("rollback_complete"),s);clock.set(START);pass(ap);db.execute("CREATE TRIGGER fail_complete BEFORE UPDATE ON appointment FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='fixture rollback'");assertThrows(Exception.class,()->schedule.complete(ap,completion(START)));stock(20,5);assertEquals("BOOKED",db.queryForObject("SELECT status FROM appointment WHERE appointment_id=?",String.class,ap));
    }
    @Test void closeFailureRollsBackReservationAndNoShow() {
        long s=published(5),ap=book(resident("rollback_close"),s);clock.set(START.plusHours(1));as(scheduler,Role.SCHEDULER);db.execute("CREATE TRIGGER fail_close BEFORE UPDATE ON shift FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='fixture rollback'");assertThrows(Exception.class,()->schedule.close(s,false,m("service_checked",true)));stock(20,5);assertEquals("BOOKED",db.queryForObject("SELECT status FROM appointment WHERE appointment_id=?",String.class,ap));
    }
}
