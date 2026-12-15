package com.vaccine.simple;

import com.vaccine.common.BusinessException;
import java.time.*;
import java.util.*;

final class Input {
    static void check(boolean value, String message) { if (!value) throw BusinessException.badRequest(message); }
    static String text(Map<String,Object> m, String key, int limit) {
        String value=Objects.toString(m.get(key), "").trim();
        check(!value.isEmpty() && value.length()<=limit, key+"不能为空且长度不超过"+limit); return value;
    }
    static String optional(Map<String,Object> m,String key,int limit) {
        String value=Objects.toString(m.get(key), "").trim();check(value.length()<=limit,key+"过长");return value;
    }
    static long id(Map<String,Object> m,String key) {
        try { long value=Long.parseLong(text(m,key,20));check(value>0,key+"必须为正整数");return value; }
        catch(NumberFormatException e) { throw BusinessException.badRequest(key+"必须为正整数"); }
    }
    static java.math.BigDecimal money(Map<String,Object> m,String key) {
        String raw=text(m,key,40);if(m.get(key) instanceof Number){try{raw=new java.math.BigDecimal(raw).toPlainString();}catch(NumberFormatException e){throw BusinessException.badRequest(key+"须为有效金额");}}check(raw.matches("(?:0|[1-9][0-9]{0,7})(?:\\.[0-9]{1,2})?"),key+"须为0至99999999.99元、最多两位小数");
        return new java.math.BigDecimal(raw).setScale(2);
    }
    static int quantity(Map<String,Object> m,String key) { long n=id(m,key);check(n<=10000000,key+"超过上限");return (int)n; }
    static long n(Map<String,Object> row,String key) { return ((Number)row.get(key)).longValue(); }
    static boolean enabled(Map<String,Object> row) { Object value=row.get("enabled");return value instanceof Boolean b ? b : ((Number)value).intValue()==1; }
    static LocalDate date(Map<String,Object> m,String key) { return LocalDate.parse(text(m,key,10)); }
    static LocalDateTime time(Map<String,Object> m,String key) { return LocalDateTime.parse(text(m,key,30).replace(' ','T')).withNano(0); }
    static LocalDateTime dt(Map<String,Object> m,String key) { Object v=m.get(key);return v instanceof java.sql.Timestamp t ? t.toLocalDateTime() : (LocalDateTime)v; }
    static String phone(Map<String,Object> m) { String p=text(m,"phone",30);check(p.matches("1[3-9][0-9]{9}"),"联系电话须为11位手机号");return p; }
    static String username(Map<String,Object> m) { String u=text(m,"username",50);check(u.matches("[A-Za-z0-9_]{3,50}"),"账号须为3—50位字母、数字或下划线");return u; }
    static String password(Map<String,Object> m,String key) { String p=text(m,key,72);check(p.getBytes(java.nio.charset.StandardCharsets.UTF_8).length<=72 && p.length()>=10,"密码须至少10位且UTF-8不超过72字节");return p; }
}
