package com.vaccine.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import jakarta.validation.constraints.*;

/**
 * 登录请求（4 角色统一入口）
 */
@Data
public class LoginRequest {

    @NotBlank(message = "用户名不能为空")
    @Size(max=50, message="字段长度超过限制")
    private String username;

    @NotBlank(message = "密码不能为空")
    @Size(min=6,max=72,message="密码长度为6至72个字符")
    private String password;

    /** 角色：USER / INSTITUTION_ADMIN / MANUFACTURER / SUPER_ADMIN */
    @NotBlank(message = "角色不能为空")
    private String role;
}
