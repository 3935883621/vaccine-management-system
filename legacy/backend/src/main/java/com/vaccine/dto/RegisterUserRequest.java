package com.vaccine.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import jakarta.validation.constraints.*;

import java.time.LocalDate;

/**
 * 居民自助注册请求
 */
@Data
public class RegisterUserRequest {

    @NotBlank(message = "用户名不能为空")
    @Size(max=50, message="字段长度超过限制")
    private String username;

    @NotBlank(message = "密码不能为空")
    @Size(min=6,max=72,message="密码长度为6至72个字符")
    private String password;

    @NotBlank(message = "真实姓名不能为空")
    @Size(max=50, message="字段长度超过限制")
    private String realName;

    @NotBlank(message = "身份证号不能为空")
    private String idCard;

    @Size(max=20,message="联系电话过长")
    private String phone;

    /** 性别：1=男 2=女 */
    @Min(1) @Max(2)
    private Integer gender;

    @PastOrPresent
    private LocalDate birthDate;
}
