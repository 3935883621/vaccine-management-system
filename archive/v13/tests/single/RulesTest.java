package com.vaccine.single;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.Map;
import com.fasterxml.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

class RulesTest {
    @TempDir Path runtime;
    @Test void currencyRoundingAndPrecisionBoundaries() {
        assertEquals(new BigDecimal("3.34"),Rules.money(new BigDecimal("0.3335").multiply(new BigDecimal("10"))));
        assertThrows(RuntimeException.class,()->Rules.decimal(Map.of("amount","0.001"),"amount",2));
        assertThrows(RuntimeException.class,()->Rules.decimal(Map.of("amount","-1"),"amount",2));
        assertThrows(RuntimeException.class,()->Rules.money(new BigDecimal("1000000000000")));
    }
    @Test void identityCipherUsesFreshIvAndDigestSurvivesRestart() throws Exception {
        var settings=new SingleSettings(new ObjectMapper(),runtime.toString());
        var ciphertext=settings.encrypt("TEST-PASSPORT");
        assertNotEquals(ciphertext,settings.encrypt("TEST-PASSPORT"));assertFalse(ciphertext.contains("TEST-PASSPORT"));
        var restarted=new SingleSettings(new ObjectMapper(),runtime.toString());
        assertEquals(settings.digest("PASSPORT","TEST-PASSPORT"),restarted.digest("PASSPORT","TEST-PASSPORT"));
        assertNotEquals(settings.digest("PASSPORT","TEST-PASSPORT"),settings.digest("OTHER","TEST-PASSPORT"));
    }
    @Test void institutionConfigurationContainsOnlyPublicFields() throws Exception {
        var settings=new SingleSettings(new ObjectMapper(),runtime.toString());
        settings.institution(Map.of("name","测试机构","address","测试地址","phone","13800000000","secret","must-not-leak"));
        assertFalse(settings.institution().containsKey("secret"));assertEquals(3,settings.institution().size());
    }
    @Test void institutionPhoneAcceptsMobileAndAreaCodeLandline() throws Exception {
        var settings=new SingleSettings(new ObjectMapper(),runtime.toString());
        for(String phone:java.util.List.of("13800000000","19912345678","010-12345678","01012345678","0571-87654321-123"," 13800000000 ")) {
            settings.institution(Map.of("name","测试机构","address","测试地址","phone",phone));
            assertEquals(phone.trim(),settings.institution().get("phone"));
        }
    }
    @Test void invalidInstitutionPhoneCannotOverwriteSavedConfiguration() throws Exception {
        var settings=new SingleSettings(new ObjectMapper(),runtime.toString());
        settings.institution(Map.of("name","测试机构","address","测试地址","phone","010-12345678"));
        String original=java.nio.file.Files.readString(runtime.resolve("institution.json"));
        for(String phone:java.util.List.of("","待机构配置","123456","12345678901","1380000000","138000000000","1380000abcd","138 0000 0000","010-123","010-12345678-ext","010-12345678-1234567")) {
            assertThrows(com.vaccine.common.BusinessException.class,()->settings.institution(Map.of("name","错误覆盖","address","测试地址","phone",phone)),phone);
            assertEquals("010-12345678",settings.institution().get("phone"));
            assertEquals(original,java.nio.file.Files.readString(runtime.resolve("institution.json")));
        }
    }
    @Test void administratorShortcutReusesBootstrapAccountInsteadOfCreatingAnother() throws Exception {
        var mapper=new ObjectMapper();var settings=new SingleSettings(mapper,runtime.toString());
        settings.bootstrapPassword("Bootstrap-Test-123!");
        var accounts=java.util.List.of(Map.of("username","scheduler","password","Scheduler-Test-123!","role","SCHEDULER"),Map.of("username","old-demo-admin","password","Obsolete-Test-123!","role","SUPER_ADMIN"));
        java.nio.file.Files.writeString(runtime.resolve("demo-accounts.json"),mapper.writeValueAsString(accounts));
        settings.reconcileDemoAdministrator("admin");
        var result=mapper.readTree(java.nio.file.Files.readString(runtime.resolve("demo-accounts.json")));
        assertEquals(2,result.size());assertEquals("scheduler",result.get(0).get("username").asText());
        assertEquals("admin",result.get(1).get("username").asText());assertEquals("SUPER_ADMIN",result.get(1).get("role").asText());
        assertEquals("Bootstrap-Test-123!",result.get(1).get("password").asText());
        String saved=java.nio.file.Files.readString(runtime.resolve("demo-accounts.json"));settings.reconcileDemoAdministrator("admin");assertEquals(saved,java.nio.file.Files.readString(runtime.resolve("demo-accounts.json")));
    }
    @Test void prepaymentUsesTwentyPercentAndExactTwentyFourHourBoundary() {
        assertEquals(new BigDecimal("24.00"),SimulatedPaymentService.deposit(new BigDecimal("120.00")));
        assertEquals(new BigDecimal("0.01"),SimulatedPaymentService.deposit(new BigDecimal("0.03")));
        assertEquals(new BigDecimal("0.00"),SimulatedPaymentService.deposit(new BigDecimal("0.01")));
        var start=java.time.LocalDateTime.of(2027,1,10,9,0);
        assertTrue(SimulatedPaymentService.earlyCancellation(start,start.minusHours(24)));
        assertTrue(SimulatedPaymentService.earlyCancellation(start,start.minusHours(24).minusSeconds(1)));
        assertFalse(SimulatedPaymentService.earlyCancellation(start,start.minusHours(24).plusSeconds(1)));
    }
}
