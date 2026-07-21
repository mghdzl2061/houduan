package com.liucang.doorplate.controller;

import com.liucang.doorplate.common.ApiResponse;
import com.liucang.doorplate.common.BusinessException;
import com.liucang.doorplate.common.PageResult;
import com.liucang.doorplate.security.LoginUser;
import com.liucang.doorplate.security.RequestContext;
import com.liucang.doorplate.service.BusinessSupportService;
import com.liucang.doorplate.service.DatabaseService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/users")
public class UserController {
    private final DatabaseService db;
    private final PasswordEncoder passwordEncoder;
    private final BusinessSupportService support;

    public UserController(DatabaseService db, PasswordEncoder passwordEncoder, BusinessSupportService support) {
        this.db = db;
        this.passwordEncoder = passwordEncoder;
        this.support = support;
    }

    @GetMapping
    @Operation(summary = "分页查询用户")
    public ApiResponse<PageResult<Map<String, Object>>> list(
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "10") int pageSize,
            @RequestParam(required = false) String role,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Integer status,
            HttpServletRequest request) {
        RequestContext.requireRole(request, "ADMIN", "POLICE");
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        List<Object> args = new ArrayList<>();
        if (role != null && !role.isBlank()) { where.append(" AND role=?"); args.add(role); }
        if (keyword != null && !keyword.isBlank()) {
            where.append(" AND (username LIKE ? OR real_name LIKE ? OR phone LIKE ?)");
            String like = "%" + keyword.trim() + "%";
            args.add(like); args.add(like); args.add(like);
        }
        if (status != null) { where.append(" AND status=?"); args.add(status); }
        String fields = "SELECT id,username,real_name AS realName,phone,id_card AS idCard,role,police_no AS policeNo,status,created_at AS createdAt FROM sys_user";
        return ApiResponse.ok(db.page(fields + where + " ORDER BY id DESC", "SELECT COUNT(*) FROM sys_user" + where,
                args, pageNum, pageSize));
    }

    @GetMapping("/options")
    @Operation(summary = "获取角色用户选项")
    public ApiResponse<List<Map<String, Object>>> options(@RequestParam(required = false) String role,
                                                          HttpServletRequest request) {
        RequestContext.user(request);
        if (role == null || role.isBlank()) {
            return ApiResponse.ok(db.query("SELECT id,real_name AS label,role FROM sys_user WHERE status=1 ORDER BY real_name"));
        }
        return ApiResponse.ok(db.query("SELECT id,real_name AS label,role FROM sys_user WHERE status=1 AND role=? ORDER BY real_name", role));
    }

    @GetMapping("/police-contacts")
    @Operation(summary = "获取社区民警联系方式")
    public ApiResponse<List<Map<String, Object>>> policeContacts(HttpServletRequest request) {
        RequestContext.user(request);
        return ApiResponse.ok(db.query("SELECT id,real_name AS name,phone,police_no AS policeNo FROM sys_user WHERE role='POLICE' AND status=1 ORDER BY id"));
    }

    @PostMapping
    @Operation(summary = "新增用户")
    public ApiResponse<Map<String, Object>> create(@Valid @RequestBody UserRequest body, HttpServletRequest request) {
        LoginUser user = RequestContext.requireRole(request, "ADMIN");
        if (db.count("SELECT COUNT(*) FROM sys_user WHERE username=?", body.username()) > 0) {
            throw new BusinessException("登录账号已存在");
        }
        Number id = db.insert("INSERT INTO sys_user(username,password,real_name,phone,id_card,role,police_no,status) " +
                        "VALUES(:username,:password,:realName,:phone,:idCard,:role,:policeNo,:status)",
                Map.of("username", body.username(), "password", passwordEncoder.encode(body.password()),
                        "realName", body.realName(), "phone", empty(body.phone()), "idCard", empty(body.idCard()),
                        "role", body.role(), "policeNo", empty(body.policeNo()), "status", body.status() == null ? 1 : body.status()));
        support.log(user, "用户管理", "新增用户", "新增账号：" + body.username(), request);
        return ApiResponse.ok(Map.of("id", id.longValue()));
    }

    @PutMapping("/{id}")
    @Operation(summary = "修改用户")
    public ApiResponse<Void> update(@PathVariable long id, @RequestBody UserUpdateRequest body, HttpServletRequest request) {
        LoginUser user = RequestContext.requireRole(request, "ADMIN");
        db.update("UPDATE sys_user SET real_name=?,phone=?,id_card=?,role=?,police_no=?,status=? WHERE id=?",
                body.realName(), body.phone(), body.idCard(), body.role(), body.policeNo(), body.status(), id);
        support.log(user, "用户管理", "修改用户", "修改用户ID：" + id, request);
        return ApiResponse.ok();
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "删除用户")
    public ApiResponse<Void> delete(@PathVariable long id, HttpServletRequest request) {
        LoginUser user = RequestContext.requireRole(request, "ADMIN");
        if (id == user.id()) throw new BusinessException("不能删除当前登录账号");
        db.update("DELETE FROM sys_user WHERE id=?", id);
        support.log(user, "用户管理", "删除用户", "删除用户ID：" + id, request);
        return ApiResponse.ok();
    }

    private Object empty(String value) {
        return value == null || value.isBlank() ? "" : value;
    }

    public record UserRequest(@NotBlank(message = "请输入登录账号") String username,
                              @NotBlank(message = "请输入初始密码") String password,
                              @NotBlank(message = "请输入姓名") String realName,
                              String phone, String idCard,
                              @NotBlank(message = "请选择角色") String role,
                              String policeNo, Integer status) {
    }

    public record UserUpdateRequest(String realName, String phone, String idCard,
                                    String role, String policeNo, Integer status) {
    }
}

