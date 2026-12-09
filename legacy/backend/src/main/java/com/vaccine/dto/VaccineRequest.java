package com.vaccine.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.util.List;

/**
 * 疫苗创建/修改请求（manufacturerIds 由超管指定；生产商端忽略，自动关联本厂）
 */
@Data
public class VaccineRequest {

    @NotBlank(message = "疫苗名称不能为空")
    @Size(max=100,message="名称长度超过限制")
    private String name;

    @NotBlank(message = "疫苗类型不能为空")
    @Size(max=20, message="字段长度超过限制")
    private String type;

    @Size(max=100,message="名称长度超过限制")
    private String disease;

    @NotNull(message = "全程剂次不能为空")
    @Min(value = 1, message = "全程剂次至少为 1")
    @Max(value=20,message="剂次最多20")
    private Integer dosesRequired;

    @Digits(integer=3,fraction=1,message="温度最多三位整数、一位小数")
    private BigDecimal storageTempMin;

    @Digits(integer=3,fraction=1,message="温度最多三位整数、一位小数")
    private BigDecimal storageTempMax;

    @Size(max=255,message="说明长度超过限制")
    private String description;

    /** 关联生产商 ID 列表（仅超管端使用，落库 vaccine_manufacturer） */
    private List<Long> manufacturerIds;
}
