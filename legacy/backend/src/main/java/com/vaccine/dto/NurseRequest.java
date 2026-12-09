package com.vaccine.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import jakarta.validation.constraints.*;

/**
 * 护士创建/修改请求（institution_id 由系统取管理员所属机构自动写入）
 */
@Data
public class NurseRequest {

    @NotBlank(message = "护士姓名不能为空")
    @Size(max=50,message="护士姓名最多50个字符")
    private String name;

    @NotBlank(message = "工号不能为空")
    @Size(max=50, message="字段长度超过限制")
    private String employeeNo;

    @Size(max=50,message="职称最多50个字符")
    private String title;

    @Size(max=20,message="联系电话过长")
    private String phone;
}
