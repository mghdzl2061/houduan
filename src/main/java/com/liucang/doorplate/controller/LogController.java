package com.liucang.doorplate.controller;

import com.liucang.doorplate.common.ApiResponse;
import com.liucang.doorplate.common.PageResult;
import com.liucang.doorplate.security.LoginUser;
import com.liucang.doorplate.security.RequestContext;
import com.liucang.doorplate.service.DatabaseService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/logs")
public class LogController {
    private final DatabaseService db;

    public LogController(DatabaseService db) {
        this.db = db;
    }

    @GetMapping
    public ApiResponse<PageResult<Map<String, Object>>> list(@RequestParam(defaultValue = "1") int pageNum,
                                                             @RequestParam(defaultValue = "10") int pageSize,
                                                             @RequestParam(required = false) String keyword,
                                                             @RequestParam(required = false) String module,
                                                             HttpServletRequest request) {
        LoginUser login = RequestContext.user(request);
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        List<Object> args = new ArrayList<>();
        if (!"ADMIN".equals(login.role())) {
            where.append(" AND operator_id=?");
            args.add(login.id());
        }
        if (keyword != null && !keyword.isBlank()) {
            where.append(" AND (operator_name LIKE ? OR action LIKE ? OR detail LIKE ?)");
            String like = "%" + keyword.trim() + "%"; args.add(like); args.add(like); args.add(like);
        }
        if (module != null && !module.isBlank()) { where.append(" AND module=?"); args.add(module); }
        String select = "SELECT id,operator_id AS operatorId,operator_name AS operatorName,module,action,detail,result,ip_address AS ipAddress,created_at AS createdAt FROM operation_log";
        return ApiResponse.ok(db.page(select + where + " ORDER BY id DESC", "SELECT COUNT(*) FROM operation_log" + where, args, pageNum, pageSize));
    }
}

