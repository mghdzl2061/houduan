package com.liucang.doorplate.controller;

import com.liucang.doorplate.common.ApiResponse;
import com.liucang.doorplate.common.BusinessException;
import com.liucang.doorplate.common.PageResult;
import com.liucang.doorplate.security.LoginUser;
import com.liucang.doorplate.security.RequestContext;
import com.liucang.doorplate.service.BusinessSupportService;
import com.liucang.doorplate.service.DatabaseService;
import com.liucang.doorplate.service.PatrolAssignmentService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.*;

@RestController
public class TenantController {
    private final DatabaseService db;
    private final BusinessSupportService support;
    private final PasswordEncoder passwordEncoder;
    private final PatrolAssignmentService patrolAssignment;

    public TenantController(DatabaseService db, BusinessSupportService support, PasswordEncoder passwordEncoder, PatrolAssignmentService patrolAssignment) {
        this.db = db;
        this.support = support;
        this.passwordEncoder = passwordEncoder;
        this.patrolAssignment = patrolAssignment;
    }

    @GetMapping("/api/tenants")
    public ApiResponse<PageResult<Map<String, Object>>> tenants(@RequestParam(defaultValue = "1") int pageNum,
                                                                @RequestParam(defaultValue = "10") int pageSize,
                                                                @RequestParam(required = false) String keyword,
                                                                @RequestParam(required = false) String status,
                                                                HttpServletRequest request) {
        LoginUser login = RequestContext.user(request);
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        List<Object> args = new ArrayList<>();
        if (keyword != null && !keyword.isBlank()) {
            where.append(" AND (tp.name LIKE ? OR tp.phone LIKE ? OR tp.id_card LIKE ?)");
            String like = "%" + keyword.trim() + "%"; args.add(like); args.add(like); args.add(like);
        }
        if (status != null && !status.isBlank()) { where.append(" AND tr.status=?"); args.add(status); }
        if ("OWNER".equals(login.role())) { where.append(" AND tr.owner_id=?"); args.add(login.id()); }
        if ("TENANT".equals(login.role())) { where.append(" AND tp.user_id=?"); args.add(login.id()); }
        String from = " FROM tenant_profile tp LEFT JOIN tenancy_record tr ON tr.id=(SELECT tr2.id FROM tenancy_record tr2 WHERE tr2.tenant_id=tp.id ORDER BY tr2.created_at DESC LIMIT 1) LEFT JOIN house h ON h.id=tr.house_id LEFT JOIN building b ON b.id=h.building_id LEFT JOIN community c ON c.id=b.community_id LEFT JOIN sys_user o ON o.id=tr.owner_id";
        String select = "SELECT tp.id,tp.user_id AS userId,tp.name,tp.phone,tp.id_card AS idCard,tp.gender,tp.hometown,tp.emergency_contact AS emergencyContact,tp.emergency_phone AS emergencyPhone,tr.id AS tenancyId,tr.status,CONCAT(c.name,' / ',b.name,' / ',h.unit_no,h.room_no) AS houseName,o.real_name AS ownerName,tr.start_date AS startDate,tr.end_date AS endDate,tp.created_at AS createdAt";
        return ApiResponse.ok(db.page(select + from + where + " ORDER BY tp.id DESC", "SELECT COUNT(*)" + from + where, args, pageNum, pageSize));
    }

    @PostMapping("/api/tenants")
    public ApiResponse<Map<String, Object>> createTenant(@Valid @RequestBody TenantProfileRequest body,
                                                         HttpServletRequest request) {
        LoginUser login = RequestContext.requireRole(request, "ADMIN", "POLICE");
        if (db.count("SELECT COUNT(*) FROM tenant_profile WHERE id_card=?", body.idCard()) > 0) {
            throw new BusinessException("该身份证号已建立承租人档案");
        }
        Number id = db.insert("INSERT INTO tenant_profile(user_id,name,phone,id_card,gender,hometown,emergency_contact,emergency_phone) VALUES(:userId,:name,:phone,:idCard,:gender,:hometown,:emergencyContact,:emergencyPhone)", tenantValues(body));
        support.log(login, "承租人管理", "新增档案", body.name(), request);
        return ApiResponse.ok(Map.of("id", id.longValue()));
    }

    @PutMapping("/api/tenants/{id}")
    public ApiResponse<Void> updateTenant(@PathVariable long id, @Valid @RequestBody TenantProfileRequest body,
                                          HttpServletRequest request) {
        LoginUser login = RequestContext.requireRole(request, "ADMIN", "POLICE");
        db.update("UPDATE tenant_profile SET user_id=?,name=?,phone=?,id_card=?,gender=?,hometown=?,emergency_contact=?,emergency_phone=? WHERE id=?",
                body.userId(), body.name(), body.phone(), body.idCard(), body.gender(), body.hometown(), body.emergencyContact(), body.emergencyPhone(), id);
        support.log(login, "承租人管理", "修改档案", body.name(), request);
        return ApiResponse.ok();
    }

    @DeleteMapping("/api/tenants/{id}")
    public ApiResponse<Void> deleteTenant(@PathVariable long id, HttpServletRequest request) {
        LoginUser login = RequestContext.requireRole(request, "ADMIN");
        db.update("DELETE FROM tenant_profile WHERE id=?", id);
        support.log(login, "承租人管理", "删除档案", "承租人ID：" + id, request);
        return ApiResponse.ok();
    }

    @GetMapping("/api/tenancies")
    public ApiResponse<PageResult<Map<String, Object>>> tenancies(@RequestParam(defaultValue = "1") int pageNum,
                                                                  @RequestParam(defaultValue = "10") int pageSize,
                                                                  @RequestParam(required = false) String keyword,
                                                                  @RequestParam(required = false) String status,
                                                                  @RequestParam(required = false) String source,
                                                                  HttpServletRequest request) {
        LoginUser login = RequestContext.user(request);
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        List<Object> args = new ArrayList<>();
        if (keyword != null && !keyword.isBlank()) {
            where.append(" AND (tp.name LIKE ? OR tp.phone LIKE ? OR h.room_no LIKE ? OR o.real_name LIKE ?)");
            String like = "%" + keyword.trim() + "%"; args.add(like); args.add(like); args.add(like); args.add(like);
        }
        if (status != null && !status.isBlank()) { where.append(" AND tr.status=?"); args.add(status); }
        if (source != null && !source.isBlank()) { where.append(" AND tr.source=?"); args.add(source); }
        if ("OWNER".equals(login.role())) { where.append(" AND tr.owner_id=?"); args.add(login.id()); }
        if ("TENANT".equals(login.role())) { where.append(" AND tp.user_id=?"); args.add(login.id()); }
        String from = " FROM tenancy_record tr JOIN tenant_profile tp ON tp.id=tr.tenant_id JOIN house h ON h.id=tr.house_id JOIN building b ON b.id=h.building_id JOIN community c ON c.id=b.community_id JOIN sys_user o ON o.id=tr.owner_id LEFT JOIN sys_user r ON r.id=tr.reviewer_id LEFT JOIN sys_user a ON a.id=tp.user_id";
        String select = "SELECT tr.id,tr.house_id AS houseId,CONCAT(c.name,' / ',b.name,' / ',h.unit_no,h.room_no) AS houseName,tr.owner_id AS ownerId,o.real_name AS ownerName,tr.tenant_id AS tenantId,tp.name AS tenantName,tp.phone,tp.id_card AS idCard,a.username AS accountUsername,tr.start_date AS startDate,tr.end_date AS endDate,tr.actual_move_out_date AS actualMoveOutDate,tr.source,tr.status,tr.attachment,tr.remark,r.real_name AS reviewerName,tr.review_comment AS reviewComment,tr.reviewed_at AS reviewedAt,tr.created_at AS createdAt";
        return ApiResponse.ok(db.page(select + from + where + " ORDER BY tr.id DESC", "SELECT COUNT(*)" + from + where, args, pageNum, pageSize));
    }

    @PostMapping("/api/tenancies")
    @Transactional
    public ApiResponse<Map<String, Object>> register(@Valid @RequestBody TenancyRequest body,
                                                     HttpServletRequest request) {
        LoginUser login = RequestContext.requireRole(request, "ADMIN", "OWNER", "TENANT");
        Map<String, Object> house = db.one("SELECT id,owner_id FROM house WHERE id=?", body.houseId());
        if (house == null || house.get("owner_id") == null) throw new BusinessException("房屋尚未绑定房东");
        long ownerId = ((Number) house.get("owner_id")).longValue();
        if ("OWNER".equals(login.role()) && ownerId != login.id()) throw new BusinessException(403, "只能登记本人房屋的承租人");

        Map<String, Object> tenant = db.one("SELECT id,user_id FROM tenant_profile WHERE id_card=?", body.idCard());
        long tenantId;
        if (tenant == null) {
            Map<String, Object> values = new HashMap<>();
            if ("TENANT".equals(login.role())) {
                values.put("userId", login.id());
            } else {
                values.put("userId", body.userId());
            }
            values.put("name", body.tenantName()); values.put("phone", body.phone()); values.put("idCard", body.idCard());
            values.put("gender", body.gender()); values.put("hometown", body.hometown());
            values.put("emergencyContact", body.emergencyContact()); values.put("emergencyPhone", body.emergencyPhone());
            tenantId = db.insert("INSERT INTO tenant_profile(user_id,name,phone,id_card,gender,hometown,emergency_contact,emergency_phone) VALUES(:userId,:name,:phone,:idCard,:gender,:hometown,:emergencyContact,:emergencyPhone)", values).longValue();
        } else {
            tenantId = ((Number) tenant.get("id")).longValue();
            db.update("UPDATE tenant_profile SET name=?,phone=?,gender=?,hometown=?,emergency_contact=?,emergency_phone=? WHERE id=?",
                    body.tenantName(), body.phone(), body.gender(), body.hometown(), body.emergencyContact(), body.emergencyPhone(), tenantId);
        }
        if (db.count("SELECT COUNT(*) FROM tenancy_record WHERE house_id=? AND tenant_id=? AND status IN ('PENDING','LIVING')", body.houseId(), tenantId) > 0) {
            throw new BusinessException("该承租人已有待审核或在住记录");
        }
        String source = "TENANT".equals(login.role()) ? "TENANT" : ("OWNER".equals(login.role()) ? "OWNER" : "ADMIN");
        Map<String, Object> values = new HashMap<>();
        values.put("houseId", body.houseId()); values.put("ownerId", ownerId); values.put("tenantId", tenantId);
        values.put("startDate", body.startDate()); values.put("endDate", body.endDate()); values.put("source", source);
        values.put("attachment", body.attachment()); values.put("remark", body.remark());
        long id = db.insert("INSERT INTO tenancy_record(house_id,owner_id,tenant_id,start_date,end_date,source,status,attachment,remark) VALUES(:houseId,:ownerId,:tenantId,:startDate,:endDate,:source,'PENDING',:attachment,:remark)", values).longValue();
        for (Map<String, Object> police : db.query("SELECT id FROM sys_user WHERE role='POLICE' AND status=1")) {
            support.message(((Number) police.get("id")).longValue(), "新的入住申请待审核", body.tenantName() + "提交了入住登记，请及时审核。", "AUDIT", "TENANCY", id);
        }
        support.log(login, "承租人管理", "登记入住", body.tenantName() + "，来源：" + source, request);
        return ApiResponse.ok(Map.of("id", id, "status", "PENDING"));
    }

    @PutMapping("/api/tenancies/{id}/review")
    @Transactional
    public ApiResponse<Map<String, Object>> review(@PathVariable long id, @Valid @RequestBody ReviewRequest body,
                                                   HttpServletRequest request) {
        LoginUser login = RequestContext.requireRole(request, "ADMIN", "POLICE");
        if (!Set.of("LIVING", "REJECTED").contains(body.status())) throw new BusinessException("审核状态不正确");
        Map<String, Object> record = db.one("SELECT tr.house_id,tr.owner_id,tp.id AS tenantProfileId,tp.user_id,tp.name,tp.phone,tp.id_card AS idCard FROM tenancy_record tr JOIN tenant_profile tp ON tp.id=tr.tenant_id WHERE tr.id=? AND tr.status='PENDING'", id);
        if (record == null) throw new BusinessException("申请不存在或已经审核");
        Map<String, Object> account = null;
        if ("LIVING".equals(body.status())) account = ensureTenantAccount(record);
        db.update("UPDATE tenancy_record SET status=?,reviewer_id=?,review_comment=?,reviewed_at=NOW() WHERE id=?",
                body.status(), login.id(), body.comment(), id);
        if ("LIVING".equals(body.status())) {
            db.update("UPDATE house SET usage_status='RENTED' WHERE id=?", record.get("house_id"));
            patrolAssignment.assignAfterApproval(((Number) record.get("house_id")).longValue(), login.id(), "承租人登记审核通过");
        }
        String resultText = "LIVING".equals(body.status()) ? "审核通过" : "审核驳回";
        support.message(((Number) record.get("owner_id")).longValue(), "承租人登记" + resultText,
                record.get("name") + "的入住登记已" + resultText + "。", "AUDIT", "TENANCY", id);
        if (account != null) {
            long userId = ((Number) account.get("userId")).longValue();
            String content = Boolean.TRUE.equals(account.get("created"))
                    ? "您的入住申请已审核通过。登录账号为" + account.get("username") + "，初始密码为123456，请登录后及时修改密码。"
                    : "您的入住申请已审核通过并关联现有账号。";
            support.message(userId, "入住申请审核通过", content, "AUDIT", "TENANCY", id);
        } else if (record.get("user_id") != null) support.message(((Number) record.get("user_id")).longValue(), "入住申请" + resultText,
                "您的入住申请已" + resultText + "。", "AUDIT", "TENANCY", id);
        support.log(login, "入住审核", resultText, "入住记录ID：" + id, request);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("status", body.status());
        if (account != null) {
            result.put("accountCreated", account.get("created"));
            result.put("username", account.get("username"));
            if (Boolean.TRUE.equals(account.get("created"))) result.put("initialPassword", "123456");
        }
        return ApiResponse.ok(result);
    }

    @PutMapping("/api/tenancies/{id}/move-out")
    @Transactional
    public ApiResponse<Void> moveOut(@PathVariable long id, @RequestBody(required = false) Map<String, String> body,
                                     HttpServletRequest request) {
        LoginUser login = RequestContext.requireRole(request, "ADMIN", "POLICE", "OWNER", "TENANT");
        Map<String, Object> row = db.one("SELECT tr.house_id,tr.owner_id,tp.user_id FROM tenancy_record tr JOIN tenant_profile tp ON tp.id=tr.tenant_id WHERE tr.id=? AND tr.status='LIVING'", id);
        if (row == null) throw new BusinessException("当前记录不是在住状态");
        if ("OWNER".equals(login.role()) && ((Number) row.get("owner_id")).longValue() != login.id()) throw new BusinessException(403, "无权操作该记录");
        if ("TENANT".equals(login.role()) && (row.get("user_id") == null || ((Number) row.get("user_id")).longValue() != login.id())) throw new BusinessException(403, "无权操作该记录");
        LocalDate date = body != null && body.get("moveOutDate") != null ? LocalDate.parse(body.get("moveOutDate")) : LocalDate.now();
        db.update("UPDATE tenancy_record SET status='MOVED_OUT',actual_move_out_date=? WHERE id=?", date, id);
        long living = db.count("SELECT COUNT(*) FROM tenancy_record WHERE house_id=? AND status='LIVING'", row.get("house_id"));
        if (living == 0) db.update("UPDATE house SET usage_status='VACANT' WHERE id=?", row.get("house_id"));
        support.log(login, "承租人管理", "办理迁出", "租住记录ID：" + id, request);
        return ApiResponse.ok();
    }

    private Map<String, Object> tenantValues(TenantProfileRequest body) {
        Map<String, Object> map = new HashMap<>();
        map.put("userId", body.userId()); map.put("name", body.name()); map.put("phone", body.phone());
        map.put("idCard", body.idCard()); map.put("gender", body.gender()); map.put("hometown", body.hometown());
        map.put("emergencyContact", body.emergencyContact()); map.put("emergencyPhone", body.emergencyPhone());
        return map;
    }

    private Map<String, Object> ensureTenantAccount(Map<String, Object> record) {
        if (record.get("user_id") != null) {
            Map<String, Object> user = db.one("SELECT id,username,role FROM sys_user WHERE id=?", record.get("user_id"));
            if (user == null || !"TENANT".equals(user.get("role"))) throw new BusinessException("承租人档案关联的账号异常");
            return Map.of("userId", user.get("id"), "username", user.get("username"), "created", false);
        }
        String phone = String.valueOf(record.get("phone")).trim();
        String idCard = String.valueOf(record.get("idCard")).trim();
        Map<String, Object> existing = db.one("SELECT id,username,role FROM sys_user WHERE username=? OR phone=? OR id_card=? ORDER BY id LIMIT 1", phone, phone, idCard);
        long userId;
        String username;
        boolean created;
        if (existing != null) {
            if (!"TENANT".equals(existing.get("role"))) throw new BusinessException("该手机号或证件已绑定其他角色账号");
            userId = ((Number) existing.get("id")).longValue();
            username = String.valueOf(existing.get("username"));
            db.update("UPDATE sys_user SET status=1 WHERE id=?", userId);
            created = false;
        } else {
            Map<String, Object> values = new HashMap<>();
            values.put("username", phone); values.put("password", passwordEncoder.encode("123456"));
            values.put("realName", record.get("name")); values.put("phone", phone); values.put("idCard", idCard);
            userId = db.insert("INSERT INTO sys_user(username,password,real_name,phone,id_card,role,status) VALUES(:username,:password,:realName,:phone,:idCard,'TENANT',1)", values).longValue();
            username = phone;
            created = true;
        }
        db.update("UPDATE tenant_profile SET user_id=? WHERE id=?", userId, record.get("tenantProfileId"));
        return Map.of("userId", userId, "username", username, "created", created);
    }

    public record TenantProfileRequest(Long userId, @NotBlank(message = "请输入承租人姓名") String name,
                                       @NotBlank(message = "请输入手机号") String phone,
                                       @NotBlank(message = "请输入身份证号") String idCard,
                                       String gender, String hometown, String emergencyContact, String emergencyPhone) {
    }

    public record TenancyRequest(@NotNull(message = "请选择房屋") Long houseId, Long userId,
                                 @NotBlank(message = "请输入承租人姓名") String tenantName,
                                 @NotBlank(message = "请输入手机号") String phone,
                                 @NotBlank(message = "请输入身份证号") String idCard,
                                 String gender, String hometown, String emergencyContact, String emergencyPhone,
                                 @NotNull(message = "请选择入住日期") LocalDate startDate,
                                 LocalDate endDate, String attachment, String remark) {
    }

    public record ReviewRequest(@NotBlank(message = "请选择审核结果") String status, String comment) {
    }
}
