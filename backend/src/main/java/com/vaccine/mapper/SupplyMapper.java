package com.vaccine.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.vaccine.entity.Supply;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

public interface SupplyMapper extends BaseMapper<Supply> {
    @Select("SELECT * FROM supply WHERE supply_id = #{supplyId} FOR UPDATE")
    Supply selectByIdForUpdate(@Param("supplyId") Long supplyId);

    /** 持有批次锁后使用当前读，避免 REPEATABLE READ 下读取旧快照而漏算供货。 */
    @Select("SELECT * FROM supply WHERE batch_id = #{batchId} ORDER BY supply_id FOR UPDATE")
    List<Supply> selectByBatchIdForUpdate(@Param("batchId") Long batchId);
}
