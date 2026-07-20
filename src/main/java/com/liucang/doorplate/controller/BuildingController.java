package com.liucang.doorplate.controller;

import com.liucang.doorplate.common.ApiResponse;
import com.liucang.doorplate.common.PageResult;
import com.liucang.doorplate.security.LoginUser;
import com.liucang.doorplate.security.RequestContext;
import com.liucang.doorplate.service.BusinessSupportService;
import com.liucang.doorplate.service.DatabaseService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/buildings")
public class BuildingController {
    private final DatabaseService db;
    private final BusinessSupportService support;

    public BuildingController(DatabaseService db, BusinessSupportService support) {
        this.db = db;
        this.support = support;
    }

    @GetMapping
    public ApiResponse<PageResult<Map<String, Object>>> list(@RequestParam(defaultValue = "1") int pageNum,
                                                             @RequestParam(defaultValue = "10") int pageSize,
                                                             @RequestParam(required = false) Long communityId,
                                                             @RequestParam(required = false) String keyword,
                                                             HttpServletRequest request) {
        RequestContext.user(request);
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        List<Object> args = new ArrayList<>();
        if (communityId != null) { where.append(" AND b.community_id=?"); args.add(communityId); }
        if (keyword != null && !keyword.isBlank()) { where.append(" AND b.name LIKE ?"); args.add("%" + keyword.trim() + "%"); }
        String from = " FROM building b JOIN community c ON c.id=b.community_id";
        String select = "SELECT b.id,b.community_id AS communityId,c.name AS communityName,b.name,b.address_detail AS addressDetail,b.floors,b.units,b.status,b.created_at AS createdAt";
        return ApiResponse.ok(db.page(select + from + where + " ORDER BY b.id DESC", "SELECT COUNT(*)" + from + where, args, pageNum, pageSize));
    }

    @GetMapping("/options")
    public ApiResponse<List<Map<String, Object>>> options(@RequestParam(required = false) Long communityId,
                                                          HttpServletRequest request) {
        RequestContext.user(request);
        if (communityId == null) return ApiResponse.ok(db.query("SELECT id,name AS label,community_id AS communityId FROM building WHERE status=1 ORDER BY name"));
        return ApiResponse.ok(db.query("SELECT id,name AS label,community_id AS communityId FROM building WHERE status=1 AND community_id=? ORDER BY name", communityId));
    }

    @PostMapping
    public ApiResponse<Map<String, Object>> create(@Valid @RequestBody BuildingRequest body, HttpServletRequest request) {
        LoginUser user = RequestContext.requireRole(request, "ADMIN");
        Map<String, Object> values = values(body);
        Number id = db.insert("INSERT INTO building(community_id,name,address_detail,floors,units,status) VALUES(:communityId,:name,:addressDetail,:floors,:units,:status)", values);
        support.log(user, "楼栋管理", "新增楼栋", body.name(), request);
        return ApiResponse.ok(Map.of("id", id.longValue()));
    }

    @PutMapping("/{id}")
    public ApiResponse<Void> update(@PathVariable long id, @Valid @RequestBody BuildingRequest body, HttpServletRequest request) {
        LoginUser user = RequestContext.requireRole(request, "ADMIN");
        db.update("UPDATE building SET community_id=?,name=?,address_detail=?,floors=?,units=?,status=? WHERE id=?",
                body.communityId(), body.name(), body.addressDetail(), body.floors(), body.units(), body.status(), id);
        support.log(user, "楼栋管理", "修改楼栋", body.name(), request);
        return ApiResponse.ok();
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable long id, HttpServletRequest request) {
        LoginUser user = RequestContext.requireRole(request, "ADMIN");
        db.update("DELETE FROM building WHERE id=?", id);
        support.log(user, "楼栋管理", "删除楼栋", "楼栋ID：" + id, request);
        return ApiResponse.ok();
    }

    private Map<String, Object> values(BuildingRequest body) {
        Map<String, Object> map = new HashMap<>();
        map.put("communityId", body.communityId()); map.put("name", body.name());
        map.put("addressDetail", body.addressDetail()); map.put("floors", body.floors());
        map.put("units", body.units()); map.put("status", body.status() == null ? 1 : body.status());
        return map;
    }

    public record BuildingRequest(@NotNull(message = "请选择社区") Long communityId,
                                  @NotBlank(message = "请输入楼栋名称") String name,
                                  String addressDetail,
                                  @Min(value = 1, message = "楼层数至少为1") int floors,
                                  @Min(value = 1, message = "单元数至少为1") int units,
                                  Integer status) {
    }
}

