package com.vaccine.security;

/**
 * 单机构系统角色
 */
public enum Role {

    RESIDENT("居民"),
    SCHEDULER("机构排班人员"),
    PURCHASER("机构采购人员"),
    STAFF_MANAGER("护士信息管理员"),
    NURSE("接种护士"),

    SUPER_ADMIN("超级管理员");

    private final String label;

    Role(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
