package com.liucang.doorplate.controller;

import com.liucang.doorplate.common.ApiResponse;
import com.liucang.doorplate.security.LoginUser;
import com.liucang.doorplate.security.RequestContext;
import com.liucang.doorplate.service.DatabaseService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/dashboard")
public class DashboardController {
    private final DatabaseService db;

    public DashboardController(DatabaseService db) {
        this.db = db;
    }

    @GetMapping
    public ApiResponse<Map<String, Object>> dashboard(HttpServletRequest request) {
        LoginUser login = RequestContext.user(request);
        db.update("UPDATE patrol_task SET status='OVERDUE' WHERE status IN ('PENDING','IN_PROGRESS') AND planned_date<CURDATE()");
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("summary", Map.of(
                "houseCount", db.count("SELECT COUNT(*) FROM house"),
                "tenantCount", db.count("SELECT COUNT(*) FROM tenancy_record WHERE status='LIVING'"),
                "pendingAuditCount", db.count("SELECT (SELECT COUNT(*) FROM tenancy_record WHERE status='PENDING')+(SELECT COUNT(*) FROM permit_application WHERE status IN ('PENDING','PROCESSING'))+(SELECT COUNT(*) FROM owner_application WHERE status='PENDING')"),
                "pendingPatrolCount", "POLICE".equals(login.role())
                        ? db.count("SELECT COUNT(*) FROM patrol_task WHERE police_id=? AND status IN ('PENDING','IN_PROGRESS','OVERDUE')", login.id())
                        : db.count("SELECT COUNT(*) FROM patrol_task WHERE status IN ('PENDING','IN_PROGRESS','OVERDUE')")
        ));
        result.put("houseStatus", db.query("SELECT usage_status AS name,COUNT(*) AS value FROM house GROUP BY usage_status"));
        result.put("policeCompleted", db.query("SELECT u.real_name AS name,COUNT(pt.id) AS value FROM sys_user u LEFT JOIN patrol_task pt ON pt.police_id=u.id AND pt.status='COMPLETED' WHERE u.role='POLICE' GROUP BY u.id,u.real_name ORDER BY value DESC"));
        result.put("applicationTrend", db.query("SELECT d.day,COALESCE(t.tenancyCount,0) AS tenancyCount,COALESCE(p.permitCount,0) AS permitCount FROM (SELECT DATE_SUB(CURDATE(), INTERVAL n DAY) AS day FROM (SELECT 0 n UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4 UNION ALL SELECT 5 UNION ALL SELECT 6) x) d LEFT JOIN (SELECT DATE(created_at) day,COUNT(*) tenancyCount FROM tenancy_record WHERE created_at>=DATE_SUB(CURDATE(),INTERVAL 6 DAY) GROUP BY DATE(created_at)) t ON t.day=d.day LEFT JOIN (SELECT DATE(created_at) day,COUNT(*) permitCount FROM permit_application WHERE created_at>=DATE_SUB(CURDATE(),INTERVAL 6 DAY) GROUP BY DATE(created_at)) p ON p.day=d.day ORDER BY d.day"));
        result.put("recentNotices", db.query("SELECT id,title,type,pinned,published_at AS publishedAt FROM notice WHERE status='PUBLISHED' ORDER BY pinned DESC,published_at DESC LIMIT 5"));
        return ApiResponse.ok(result);
    }
}

