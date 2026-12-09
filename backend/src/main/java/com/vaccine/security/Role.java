package com.vaccine.security;

/**
 * 系统角色（4 类账号）
 */
public enum Role {

    RESIDENT("居民"),
    SCHEDULER("机构排班人员"),
    PURCHASER("机构采购人员"),

    SUPER_ADMIN("超级管理员");

    private final String label;

    Role(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
