package com.vaccine.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.vaccine.entity.Batch;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

public interface BatchMapper extends BaseMapper<Batch> {
    /** 修改批次与创建供货共用批次锁，避免供货校验和批次修改相互穿透。 */
    @Select("SELECT * FROM batch WHERE batch_id = #{batchId} FOR UPDATE")
    Batch selectByIdForUpdate(@Param("batchId") Long batchId);
}
