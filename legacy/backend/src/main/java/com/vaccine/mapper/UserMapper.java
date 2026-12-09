package com.vaccine.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.vaccine.entity.User;

public interface UserMapper extends BaseMapper<User> {
    @org.apache.ibatis.annotations.Select("SELECT * FROM `user` WHERE user_id = #{userId} FOR UPDATE")
    User selectByIdForUpdate(@org.apache.ibatis.annotations.Param("userId") Long userId);
}
