package com.vaccine.simple;

import com.vaccine.security.*;
import com.vaccine.security.Role;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.*;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Explicit deployment tool, excluded from the normal *Test test pattern. No runtime time-control endpoint. */
@SpringBootTest(properties={"simple.appointment-timeout-enabled=false","spring.main.web-application-type=none","spring.datasource.url=jdbc:mysql://localhost:3306/vaccine_simple_v1?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai&createDatabaseIfNotExist=true"})
@EnabledIfEnvironmentVariable(named="VACCINE_SIMPLE_SEED",matches="true")
class SimpleDemoSeedTool {
    static class SeedClock extends Clock {
        private Instant instant=Instant.now();
        void set(LocalDateTime time){instant=time.atZone(getZone()).toInstant();}
        public Instant instant(){return instant;}public ZoneId getZone(){return ZoneId.of("Asia/Shanghai");}public Clock withZone(ZoneId z){return Clock.fixed(instant,z);}
    }
    @TestConfiguration static class ClockConfig { @Bean @Primary SeedClock seedClock(){return new SeedClock();} }
    @Autowired AccountService accounts;
    @Autowired InventoryService inventory;
    @Autowired ScheduleService schedule;
    @Autowired RoomService rooms;
    @Autowired SeedClock clock;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;
    final List<Map<String,Object>> credentials=new ArrayList<>();
    long admin;
    Map<String,Object> m(Object... pairs){var result=new LinkedHashMap<String,Object>();for(int i=0;i<pairs.length;i+=2)result.put(pairs[i].toString(),pairs[i+1]);return result;}
    long n(Map<String,Object> row,String key){return Input.n(row,key);}
    void as(long id,Role role){UserContext.set(new UserContext.LoginPrincipal(id,role));}
    long account(String username,Role role){
        as(admin,Role.SUPER_ADMIN);String password="Simple-"+UUID.randomUUID()+"!";
        var row=accounts.create(m("username",username,"password",password,"display_name","虚构演示"+role.getLabel(),"role",role.name(),"phone","13800000000","qualification_ref","虚构资格核验","training_ref","虚构培训核验"));
        credentials.add(m("username",username,"password",password,"role",role.name()));return n(row,"user_id");
    }
    long resident(String key){
        String username="simple_resident_"+key,password="Simple-"+UUID.randomUUID()+"!";
        var row=accounts.register(m("username",username,"password",password,"name","虚构演示居民-"+key,"birth_date","2000-01-01","phone","13800000000","document_type","PASSPORT","document_no","SIMPLE-"+key.toUpperCase(Locale.ROOT)));
        credentials.add(m("username",username,"password",password,"role","RESIDENT"));return n(row,"user_id");
    }
    long book(long user,long shift){as(user,Role.RESIDENT);return n(schedule.book(m("shift_id",shift,"request_key",UUID.randomUUID().toString())),"appointment_id");}
    @Test void buildCurrentDemo() throws Exception {
        assertEquals("vaccine_simple_v1",db.queryForObject("SELECT DATABASE()",String.class));assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM user_account",Integer.class));
        for(String table:List.of("resident","nurse","vaccine","stock_receipt","shift","appointment"))assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM "+table,Integer.class),"Refuse to seed nonempty "+table);
        Path runtime=Path.of("../.runtime/simple").toAbsolutePath().normalize();admin=db.queryForObject("SELECT user_id FROM user_account WHERE role='SUPER_ADMIN'",Long.class);
        String adminPassword=System.getenv("VACCINE_SIMPLE_ADMIN_PASSWORD");
        if(adminPassword!=null&&adminPassword.isBlank())adminPassword=null;
        if(adminPassword==null||adminPassword.isBlank()){
            Path saved=runtime.resolve("demo-accounts.json");
            if(Files.exists(saved)){
                List<Map<String,Object>> old=json.readValue(Files.readString(saved),new com.fasterxml.jackson.core.type.TypeReference<>(){});
                adminPassword=old.stream().filter(r->"SUPER_ADMIN".equals(r.get("role"))).findFirst().map(r->r.get("password").toString()).orElse(null);
            }
            if(adminPassword==null)adminPassword=Files.readAllLines(runtime.resolve("bootstrap-admin.txt")).stream().filter(line->line.startsWith("初始密码：")).findFirst().orElseThrow().substring("初始密码：".length()).trim();
        }
        String adminUsername=db.queryForObject("SELECT username FROM user_account WHERE user_id=?",String.class,admin);
        assertEquals("SUPER_ADMIN",accounts.login(m("username",adminUsername,"password",adminPassword)).get("role"));
        credentials.add(m("username",adminUsername,"password",adminPassword,"role","SUPER_ADMIN"));
        Files.writeString(runtime.resolve("manifest.json"),json.writeValueAsString(m("version","SIMPLE_V2_ROOMS","state","BUILDING")));
        LocalDate today=LocalDate.now(ZoneId.of("Asia/Shanghai"));LocalDateTime now=LocalDateTime.now(ZoneId.of("Asia/Shanghai")).withNano(0),history=today.minusDays(1).atTime(9,0),initial=history.minusDays(1);
        clock.set(initial);
        long scheduler=account("simple_scheduler",Role.SCHEDULER),warehouse=account("simple_warehouse",Role.WAREHOUSE_ADMIN),nurseUser=account("simple_nurse",Role.NURSE);
        long nurseBUser=account("simple_nurse_b",Role.NURSE);long nurseB=db.queryForObject("SELECT nurse_id FROM nurse WHERE user_id=?",Long.class,nurseBUser);
        as(admin,Role.SUPER_ADMIN);long roomA=db.queryForObject("SELECT room_id FROM vaccination_room WHERE code='ROOM-A'",Long.class);rooms.save(roomA,m("code","ROOM-A","name","演示第一接种室","location","一楼A室","max_shift_capacity",10));long roomB=n(rooms.save(null,m("code","ROOM-B","name","演示第二接种室","location","二楼B室","max_shift_capacity",6)),"room_id");
        long nurse=db.queryForObject("SELECT nurse_id FROM nurse WHERE user_id=?",Long.class,nurseUser);
        as(warehouse,Role.WAREHOUSE_ADMIN);long vaccine=n(inventory.save(null,m("name","虚构演示疫苗","specification","1剂/支，仅软件演示","manufacturer","虚构演示企业","license_holder","虚构持有人","batch_no","SIMPLE-DEMO-001","expiry_date",today.plusYears(2).toString(),"service_category","NON_PROGRAM")),"vaccine_id");
        inventory.receipt(m("vaccine_id",vaccine,"request_key","SIMPLE-RECEIPT-001","voucher_line","SIMPLE-RECEIPT-001","quantity",20,"packaging","虚构20支，每支1剂","source_cdc","虚构来源","distributor","虚构配送","acceptance_ref","虚构验收","temperature_ref","虚构温度","received_at",initial.minusMinutes(1).toString()));
        as(scheduler,Role.SCHEDULER);long historical=n(schedule.draft(null,m("room_id",roomA,"nurse_id",nurse,"vaccine_id",vaccine,"starts_at",history.toString(),"ends_at",history.plusHours(1).toString(),"capacity",10)),"shift_id");schedule.publish(historical);
        long finished=book(resident("completed"),historical),cancelledUser=resident("cancelled"),cancelled=book(cancelledUser,historical);as(cancelledUser,Role.RESIDENT);schedule.cancel(cancelled,m("reason","虚构居民取消"));
        long notGiven=book(resident("notgiven"),historical),noShow=book(resident("noshow"),historical);
        clock.set(history);as(nurseUser,Role.NURSE);schedule.precheck(finished,m("result","PASS","precheck_ref","虚构核查","consent_ref","虚构告知"));
        schedule.complete(finished,m("actual_time",history.toString(),"vaccination_site","虚构部位","administration_route","虚构途径","dose_description","虚构1剂","trace_code","SIMPLE-FAKE-TRACE-001","vaccination_notes","仅软件演示，无真实接种"));schedule.notVaccinated(notGiven,m("reason","虚构现场未接种"));
        clock.set(history.plusHours(1));as(nurseUser,Role.NURSE);schedule.noShow(noShow,m("reason","虚构现场核实未到场","evidence_ref","虚构签到核实记录"));as(scheduler,Role.SCHEDULER);schedule.close(historical,false,m("service_checked",true));
        clock.set(now);LocalDateTime upcoming=today.plusDays(2).atTime(9,0);long future=n(schedule.draft(null,m("room_id",roomA,"nurse_id",nurse,"vaccine_id",vaccine,"starts_at",upcoming.toString(),"ends_at",upcoming.plusHours(1).toString(),"capacity",8)),"shift_id");schedule.publish(future);
        long parallel=n(schedule.draft(null,m("room_id",roomB,"nurse_id",nurseB,"vaccine_id",vaccine,"starts_at",upcoming.toString(),"ends_at",upcoming.plusHours(1).toString(),"capacity",6)),"shift_id");schedule.publish(parallel);
        long pendingUser=resident("booked"),pending=book(pendingUser,future);resident("fresh");
        as(scheduler,Role.SCHEDULER);long draft=n(schedule.draft(null,m("room_id",roomA,"nurse_id",nurse,"vaccine_id",vaccine,"starts_at",upcoming.plusMinutes(75).toString(),"ends_at",upcoming.plusMinutes(135).toString(),"capacity",5)),"shift_id");
        as(warehouse,Role.WAREHOUSE_ADMIN);var check=inventory.checkInventory().getFirst();assertEquals(19,n(check,"physical_quantity"));assertEquals(14,n(check,"reserved_quantity"));assertEquals(0,n(check,"physical_difference"));assertEquals(0,n(check,"reserved_difference"));
        assertEquals(11,db.queryForObject("SELECT COUNT(*) FROM user_account",Integer.class));assertEquals(5,db.queryForObject("SELECT COUNT(*) FROM appointment",Integer.class));
        credentials.sort(Comparator.comparingInt(account->"simple_resident_booked".equals(account.get("username"))?-1:0));
        Files.writeString(runtime.resolve("demo-accounts.json"),json.writerWithDefaultPrettyPrinter().writeValueAsString(credentials));
        var manifest=m("version","SIMPLE_V2_ROOMS","state","READY","generated_at",now.toString(),"database","vaccine_simple_v1","physical",19,"reserved",14,"available",5,"accounts",11,"roles",5,"tables",8,"foreign_keys",13,"rooms",2,"history",history.toString(),"upcoming",upcoming.toString(),"shift_ids",m("historical",historical,"upcoming",future,"parallel",parallel,"draft",draft),"appointment_ids",m("completed",finished,"cancelled",cancelled,"notgiven",notGiven,"noshow",noShow,"booked",pending));
        Files.writeString(runtime.resolve("manifest.json"),json.writerWithDefaultPrettyPrinter().writeValueAsString(manifest));UserContext.clear();System.out.println("SIMPLE_V2_ROOMS READY: 8 tables, 5 roles, 11 accounts, 2 rooms, physical 19, reserved 14");
    }
}
