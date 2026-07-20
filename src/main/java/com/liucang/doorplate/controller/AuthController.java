package com.liucang.doorplate.controller;

import com.liucang.doorplate.common.ApiResponse;
import com.liucang.doorplate.common.BusinessException;
import com.liucang.doorplate.security.LoginUser;
import com.liucang.doorplate.security.RequestContext;
import com.liucang.doorplate.security.TokenService;
import com.liucang.doorplate.service.BusinessSupportService;
import com.liucang.doorplate.service.DatabaseService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final DatabaseService db;
    private final TokenService tokenService;
    private final PasswordEncoder passwordEncoder;
    private final BusinessSupportService support;

    public AuthController(DatabaseService db, TokenService tokenService,
                          PasswordEncoder passwordEncoder, BusinessSupportService support) {
        this.db = db;
        this.tokenService = tokenService;
        this.passwordEncoder = passwordEncoder;
        this.support = support;
    }

    @PostMapping("/login")
    @Operation(summary = "账号登录")
    public ApiResponse<Map<String, Object>> login(@Valid @RequestBody LoginRequest body,
                                                   HttpServletRequest request) {
        Map<String, Object> row = db.one("SELECT id,username,password,real_name,role,status FROM sys_user WHERE username=?", body.username());
        if (row == null || ((Number) row.get("status")).intValue() != 1
                || !passwordEncoder.matches(body.password(), String.valueOf(row.get("password")))) {
            throw new BusinessException(401, "账号或密码不正确");
        }
        LoginUser user = new LoginUser(((Number) row.get("id")).longValue(),
                String.valueOf(row.get("username")), String.valueOf(row.get("real_name")), String.valueOf(row.get("role")));
        String token = tokenService.create(user);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("token", token);
        result.put("user", Map.of("id", user.id(), "username", user.username(), "realName", user.realName(), "role", user.role()));
        support.log(user, "登录", "账号登录", "用户登录系统", request);
        return ApiResponse.ok(result);
    }

    @GetMapping("/me")
    @Operation(summary = "获取当前用户")
    public ApiResponse<Map<String, Object>> me(HttpServletRequest request) {
        LoginUser login = RequestContext.user(request);
        Map<String, Object> row = db.one("SELECT id,username,real_name AS realName,phone,id_card AS idCard,role,police_no AS policeNo,avatar,status,created_at AS createdAt FROM sys_user WHERE id=?", login.id());
        return ApiResponse.ok(row);
    }

    @PutMapping("/profile")
    @Operation(summary = "修改个人资料")
    public ApiResponse<Void> profile(@RequestBody ProfileRequest body, HttpServletRequest request) {
        LoginUser user = RequestContext.user(request);
        db.update("UPDATE sys_user SET real_name=?,phone=?,id_card=? WHERE id=?",
                body.realName(), body.phone(), body.idCard(), user.id());
        support.log(user, "个人中心", "修改资料", "修改个人基本资料", request);
        return ApiResponse.ok();
    }

    @PutMapping("/password")
    @Operation(summary = "修改密码")
    public ApiResponse<Void> password(@Valid @RequestBody PasswordRequest body, HttpServletRequest request) {
        LoginUser user = RequestContext.user(request);
        Map<String, Object> row = db.one("SELECT password FROM sys_user WHERE id=?", user.id());
        if (row == null || !passwordEncoder.matches(body.oldPassword(), String.valueOf(row.get("password")))) {
            throw new BusinessException("原密码不正确");
        }
        db.update("UPDATE sys_user SET password=? WHERE id=?", passwordEncoder.encode(body.newPassword()), user.id());
        support.log(user, "个人中心", "修改密码", "用户修改登录密码", request);
        return ApiResponse.ok();
    }

    public record LoginRequest(@NotBlank(message = "请输入账号") String username,
                               @NotBlank(message = "请输入密码") String password) {
    }

    public record ProfileRequest(String realName, String phone, String idCard) {
    }

    public record PasswordRequest(@NotBlank(message = "请输入原密码") String oldPassword,
                                  @NotBlank(message = "请输入新密码") String newPassword) {
    }
}

