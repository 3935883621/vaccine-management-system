package com.vaccine.single;

import com.vaccine.common.BusinessException;
import java.math.*;
import java.time.*;
import java.util.*;

final class Rules {
    static final ZoneId ZONE=ZoneId.of("Asia/Shanghai");
    static LocalDateTime now() { return LocalDateTime.now(ZONE).withNano(0); }
    static LocalDate today() { return now().toLocalDate(); }
    static void check(boolean condition,String message) { if(!condition) throw BusinessException.badRequest(message); }
    static String text(Map<String,Object> m,String key,int max) {
        String value=Objects.toString(m.get(key),"").trim(); check(!value.isEmpty()&&value.length()<=max,key+"不能为空且长度不能超过"+max);return value;
    }
    static String optional(Map<String,Object> m,String key,int max) {String s=Objects.toString(m.get(key),"").trim();check(s.length()<=max,key+"过长");return s;}
    static long id(Map<String,Object> m,String key) { try {long n=Long.parseLong(Objects.toString(m.get(key),""));check(n>0,key+"必须为正整数");return n;}catch(NumberFormatException e){throw BusinessException.badRequest(key+"格式无效");} }
    static int positive(Map<String,Object> m,String key) {long n=id(m,key);check(n<=10000000,key+"超过上限");return (int)n;}
    static BigDecimal decimal(Map<String,Object> m,String key,int scale) {try {var n=new BigDecimal(Objects.toString(m.get(key),""));check(n.signum()>=0&&n.scale()<=scale&&n.compareTo(BigDecimal.TEN.pow(14-scale))<0,key+"精度或范围无效");return n.setScale(scale);}catch(NumberFormatException e){throw BusinessException.badRequest(key+"金额无效");}}
    static BigDecimal money(BigDecimal value) {var n=value.setScale(2,RoundingMode.HALF_UP);check(n.abs().compareTo(BigDecimal.TEN.pow(12))<0,"金额超过上限");return n;}
    static LocalDate date(Map<String,Object> m,String key) {return LocalDate.parse(text(m,key,10));}
    static LocalDateTime time(Map<String,Object> m,String key) {return LocalDateTime.parse(text(m,key,30).replace(' ','T')).withNano(0);}
    static long number(Map<String,Object> m,String key) {return ((Number)m.get(key)).longValue();}
    static BigDecimal amount(Map<String,Object> m,String key) {return (BigDecimal)m.get(key);}
}
