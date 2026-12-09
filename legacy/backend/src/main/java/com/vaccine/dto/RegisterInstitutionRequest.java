package com.vaccine.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import jakarta.validation.constraints.*;

/**
 * 超级管理员注册机构请求（同时创建机构管理员账号）
 */
@Data
public class RegisterInstitutionRequest {

    @NotBlank(message = "机构名称不能为空")
    @Size(max=100,message="名称长度超过限制")
    private String name;

    @Size(max=255,message="说明长度超过限制")
    private String address;

    @Size(max=20,message="联系电话过长")
    private String contactPhone;

    @Size(max=50,message="地区最多50个字符")
    private String region;

    @NotBlank(message = "管理员用户名不能为空")
    @Size(max=50, message="字段长度超过限制")
    private String adminUsername;

    @NotBlank(message = "管理员密码不能为空")
    @Size(min=6,max=72,message="密码长度为6至72个字符")
    private String adminPassword;

    @NotBlank(message = "管理员姓名不能为空")
    @Size(max=50, message="字段长度超过限制")
    private String adminRealName;

    @Size(max=20,message="联系电话过长")
    private String adminPhone;
}
