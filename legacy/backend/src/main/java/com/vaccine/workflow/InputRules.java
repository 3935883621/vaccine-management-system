package com.vaccine.workflow;
import com.vaccine.common.BusinessException;
import java.time.LocalDate;

public final class InputRules {
    private InputRules() {}
    public static void identity(String value,LocalDate birth,Integer gender) {
        if(value==null||!value.matches("[1-9][0-9]{16}[0-9Xx]")) fail("身份证格式无效（格式校验不等于实名认证）");
        int[] weights={7,9,10,5,8,4,2,1,6,3,7,9,10,5,8,4,2};int sum=0;
        for(int i=0;i<17;i++)sum+=(value.charAt(i)-'0')*weights[i];
        if(Character.toUpperCase(value.charAt(17))!="10X98765432".charAt(sum%11)) fail("身份证校验位无效");
        try {var d=LocalDate.of(Integer.parseInt(value.substring(6,10)),Integer.parseInt(value.substring(10,12)),Integer.parseInt(value.substring(12,14)));
            if(d.isAfter(LocalDate.now())||(birth!=null&&!birth.equals(d)))fail("出生日期与身份证不一致");
            if(gender!=null&&gender!=(value.charAt(16)%2==1?1:2))fail("性别与身份证不一致");
        }catch(java.time.DateTimeException e){fail("身份证出生日期无效");}
    }
    private static void fail(String s){throw BusinessException.badRequest(s);}
}
