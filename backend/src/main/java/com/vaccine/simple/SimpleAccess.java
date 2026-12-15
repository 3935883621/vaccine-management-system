package com.vaccine.simple;

import com.vaccine.common.BusinessException;
import com.vaccine.security.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Component;
import java.sql.Statement;
import java.time.*;
import java.util.*;

@Component
@RequiredArgsConstructor
public class SimpleAccess {
    final JdbcTemplate db;
    private final Clock clock;
    public LocalDateTime now() { return LocalDateTime.now(clock).withNano(0); }
    public long actor() { if(UserContext.userId()==null)throw BusinessException.unauthorized("请登录");return UserContext.userId(); }
    public void allow(Role... roles) {
        long id=actor();
        if(Arrays.stream(roles).noneMatch(r->r==UserContext.role()))throw BusinessException.forbidden("当前身份无权办理此业务");
        var row=one("SELECT role,enabled,token_version FROM user_account WHERE user_id=?",id);
        Long version=UserContext.get().getTokenVersion();
        if(!Input.enabled(row)||!row.get("role").equals(UserContext.role().name())||(version!=null&&version!=Input.n(row,"token_version")))throw BusinessException.unauthorized("账号已停用或登录态已变更");
    }
    public void lockAnonymous() { db.queryForObject("SELECT user_id FROM user_account WHERE role='SUPER_ADMIN' FOR UPDATE",Long.class); }
    public void lock() { lockAnonymous();allow(UserContext.role()); }
    public Map<String,Object> one(String sql,Object... args) { var rows=db.queryForList(sql,args);if(rows.isEmpty())throw BusinessException.badRequest("记录不存在");return rows.getFirst(); }
    public long count(String sql,Object... args) { return db.queryForObject(sql,Long.class,args); }
    public long insert(String sql,Object... args) {
        var key=new GeneratedKeyHolder();db.update(connection->{var statement=connection.prepareStatement(sql,Statement.RETURN_GENERATED_KEYS);for(int i=0;i<args.length;i++)statement.setObject(i+1,args[i]);return statement;},key);return Objects.requireNonNull(key.getKey()).longValue();
    }
    public void noAuditOverrides(Map<String,Object> m) {
        for(String k:List.of("created_by_user_id","scheduler_user_id","closed_by_user_id","warehouse_user_id"))Input.check(!m.containsKey(k),"操作人由当前登录身份确定，不能提交"+k);
    }
}
