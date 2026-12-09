package com.vaccine.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import jakarta.validation.constraints.*;

/**
 * 超级管理员注册生产商请求（含登录账号）
 */
@Data
public class RegisterManufacturerRequest {

    @NotBlank(message = "生产商名称不能为空")
    @Size(max=100,message="名称长度超过限制")
    private String name;

    @NotBlank(message = "生产许可证号不能为空")
    @Size(max=50, message="字段长度超过限制")
    private String licenseNo;

    @Size(max=20,message="联系电话过长")
    private String contactPhone;

    @Size(max=255,message="说明长度超过限制")
    private String address;

    @NotBlank(message = "登录用户名不能为空")
    @Size(max=50, message="字段长度超过限制")
    private String username;

    @NotBlank(message = "登录密码不能为空")
    @Size(min=6,max=72,message="密码长度为6至72个字符")
    private String password;
}
