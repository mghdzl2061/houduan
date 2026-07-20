package com.liucang.doorplate.controller;

import com.liucang.doorplate.common.ApiResponse;
import com.liucang.doorplate.common.PageResult;
import com.liucang.doorplate.security.LoginUser;
import com.liucang.doorplate.security.RequestContext;
import com.liucang.doorplate.service.BusinessSupportService;
import com.liucang.doorplate.service.DatabaseService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/communities")
public class CommunityController {
    private final DatabaseService db;
    private final BusinessSupportService support;

    public CommunityController(DatabaseService db, BusinessSupportService support) {
        this.db = db;
        this.support = support;
    }

    @GetMapping
    public ApiResponse<PageResult<Map<String, Object>>> list(@RequestParam(defaultValue = "1") int pageNum,
                                                             @RequestParam(defaultValue = "10") int pageSize,
                                                             @RequestParam(required = false) String keyword,
                                                             HttpServletRequest request) {
        RequestContext.user(request);
        String where = " WHERE 1=1";
        List<Object> args = new ArrayList<>();
        if (keyword != null && !keyword.isBlank()) {
            where += " AND (name LIKE ? OR address LIKE ? OR police_station LIKE ?)";
            String like = "%" + keyword.trim() + "%";
            args.add(like); args.add(like); args.add(like);
        }
        String select = "SELECT id,name,address,police_station AS policeStation,contact_phone AS contactPhone,description,status,created_at AS createdAt FROM community";
        return ApiResponse.ok(db.page(select + where + " ORDER BY id DESC", "SELECT COUNT(*) FROM community" + where, args, pageNum, pageSize));
    }

    @GetMapping("/options")
    public ApiResponse<List<Map<String, Object>>> options(HttpServletRequest request) {
        RequestContext.user(request);
        return ApiResponse.ok(db.query("SELECT id,name AS label FROM community WHERE status=1 ORDER BY name"));
    }

    @PostMapping
    public ApiResponse<Map<String, Object>> create(@Valid @RequestBody CommunityRequest body, HttpServletRequest request) {
        LoginUser user = RequestContext.requireRole(request, "ADMIN");
        Number id = db.insert("INSERT INTO community(name,address,police_station,contact_phone,description,status) VALUES(:name,:address,:policeStation,:contactPhone,:description,:status)",
                values(body));
        support.log(user, "社区管理", "新增社区", body.name(), request);
        return ApiResponse.ok(Map.of("id", id.longValue()));
    }

    @PutMapping("/{id}")
    public ApiResponse<Void> update(@PathVariable long id, @Valid @RequestBody CommunityRequest body, HttpServletRequest request) {
        LoginUser user = RequestContext.requireRole(request, "ADMIN");
        db.update("UPDATE community SET name=?,address=?,police_station=?,contact_phone=?,description=?,status=? WHERE id=?",
                body.name(), body.address(), body.policeStation(), body.contactPhone(), body.description(), body.status(), id);
        support.log(user, "社区管理", "修改社区", body.name(), request);
        return ApiResponse.ok();
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable long id, HttpServletRequest request) {
        LoginUser user = RequestContext.requireRole(request, "ADMIN");
        db.update("DELETE FROM community WHERE id=?", id);
        support.log(user, "社区管理", "删除社区", "社区ID：" + id, request);
        return ApiResponse.ok();
    }

    private Map<String, Object> values(CommunityRequest body) {
        Map<String, Object> map = new java.util.HashMap<>();
        map.put("name", body.name()); map.put("address", body.address());
        map.put("policeStation", body.policeStation()); map.put("contactPhone", body.contactPhone());
        map.put("description", body.description()); map.put("status", body.status() == null ? 1 : body.status());
        return map;
    }

    public record CommunityRequest(@NotBlank(message = "请输入社区名称") String name,
                                   @NotBlank(message = "请输入社区地址") String address,
                                   String policeStation, String contactPhone, String description, Integer status) {
    }
}

