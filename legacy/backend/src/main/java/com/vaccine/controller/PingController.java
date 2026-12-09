package com.vaccine.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 健康检查接口（第 0 步验收：GET /api/ping 返回 200）
 */
@RestController
@RequestMapping("/api")
public class PingController {
    private final com.vaccine.workflow.WorkflowSchema schema;
    public PingController(com.vaccine.workflow.WorkflowSchema schema) { this.schema=schema; }

    @GetMapping("/ping")
    public Map<String, Object> ping() {
        if(!schema.ready())throw new com.vaccine.common.BusinessException(503,"数据升级尚未完成");
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", "ok");
        body.put("service", "vaccine-backend");
        body.put("time", LocalDateTime.now().toString());
        return body;
    }
}
