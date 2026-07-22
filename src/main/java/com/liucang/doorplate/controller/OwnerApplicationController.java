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
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
public class OwnerApplicationController {
    private final DatabaseService db;
    private final BusinessSupportService support;
    private final PasswordEncoder passwordEncoder;
    private final PatrolAssignmentService patrolAssignment;

    public OwnerApplicationController(DatabaseService db, BusinessSupportService support, PasswordEncoder passwordEncoder, PatrolAssignmentService patrolAssignment) {
        this.db = db;
        this.support = support;
        this.passwordEncoder = passwordEncoder;
        this.patrolAssignment = patrolAssignment;
    }

    @GetMapping("/api/public/owner-registration/options")
    public ApiResponse<Map<String, Object>> registrationOptions() {
        Map<String, Object> result = new LinkedHashMap<>();
        Map<String, Object> counts = db.one("SELECT COUNT(*) AS totalCount, SUM(CASE WHEN h.owner_id IS NULL AND NOT EXISTS (SELECT 1 FROM owner_application p WHERE p.house_id=h.id AND p.status='PENDING') THEN 1 ELSE 0 END) AS availableCount FROM house h WHERE h.qr_enabled=1");
        result.put("totalCount", counts == null ? 0 : ((Number) counts.get("totalCount")).longValue());
        result.put("availableCount", counts == null || counts.get("availableCount") == null ? 0 : ((Number) counts.get("availableCount")).longValue());
        result.put("houses", db.query("SELECT h.public_id AS publicId,CONCAT(c.name,' / ',b.name,' / ',h.unit_no,h.room_no) AS label FROM house h JOIN building b ON b.id=h.building_id JOIN community c ON c.id=b.community_id WHERE h.qr_enabled=1 AND h.owner_id IS NULL AND NOT EXISTS (SELECT 1 FROM owner_application p WHERE p.house_id=h.id AND p.status='PENDING') ORDER BY c.id,b.id,h.unit_no,h.room_no"));
        return ApiResponse.ok(result);
    }

    @PostMapping("/api/public/owner-applications")
    @Transactional
    public ApiResponse<Map<String, Object>> apply(@Valid @RequestBody ApplyRequest body, HttpServletRequest request) {
        String applicationType = body.applicationType() == null ? "NEW" : body.applicationType().trim().toUpperCase();
        if (!Set.of("NEW", "EXISTING").contains(applicationType)) throw new BusinessException("申请方式不正确");

        String name = body.name().trim();
        String phone = body.phone().trim();
        String idCard = body.idCard().trim();
        Map<String, Object> house = db.one("SELECT h.id,h.owner_id,CONCAT(c.name,' / ',b.name,' / ',h.unit_no,h.room_no) AS houseName FROM house h JOIN building b ON b.id=h.building_id JOIN community c ON c.id=b.community_id WHERE h.public_id=? AND h.qr_enabled=1", body.publicId());
        if (house == null) throw new BusinessException(404, "智慧门牌不存在或已停用");
        if (house.get("owner_id") != null) throw new BusinessException("该房屋已登记房东，如需变更请联系管理员");
        long houseId = ((Number) house.get("id")).longValue();
        if (db.count("SELECT COUNT(*) FROM owner_application WHERE house_id=? AND status='PENDING'", houseId) > 0) {
            throw new BusinessException("该房屋已有待审核的房东认证申请");
        }

        long userId = "NEW".equals(applicationType)
                ? registerOrReuseDisabledOwner(name, phone, idCard)
                : verifyExistingOwner(name, phone, idCard, body.password());

        Map<String, Object> values = new HashMap<>();
        values.put("houseId", houseId); values.put("userId", userId); values.put("applicationType", applicationType);
        values.put("name", name); values.put("phone", phone); values.put("idCard", idCard); values.put("attachment", body.attachment());
        long id = db.insert("INSERT INTO owner_application(house_id,applicant_user_id,application_type,applicant_name,phone,id_card,attachment,status) VALUES(:houseId,:userId,:applicationType,:name,:phone,:idCard,:attachment,'PENDING')", values).longValue();
        for (Map<String, Object> reviewer : db.query("SELECT id FROM sys_user WHERE role IN ('ADMIN','POLICE') AND status=1")) {
            support.message(((Number) reviewer.get("id")).longValue(), "新的房东认证申请", name + "申请认证房屋：" + house.get("houseName") + "。", "AUDIT", "OWNER_APPLICATION", id);
        }
        support.log(null, "房东认证", "提交申请", name + "，房屋：" + house.get("houseName"), request);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", id); result.put("status", "PENDING"); result.put("applicationType", applicationType); result.put("username", phone);
        return ApiResponse.ok(result);
    }

    private long registerOrReuseDisabledOwner(String name, String phone, String idCard) {
        List<Map<String, Object>> matches = db.query("SELECT id,username,phone,id_card,role,status FROM sys_user WHERE username=? OR phone=? OR id_card=? ORDER BY id", phone, phone, idCard);
        if (matches.isEmpty()) {
            Map<String, Object> values = new HashMap<>();
            values.put("username", phone); values.put("password", passwordEncoder.encode("123456"));
            values.put("realName", name); values.put("phone", phone); values.put("idCard", idCard);
            return db.insert("INSERT INTO sys_user(username,password,real_name,phone,id_card,role,status) VALUES(:username,:password,:realName,:phone,:idCard,'OWNER',0)", values).longValue();
        }
        if (matches.size() > 1) throw new BusinessException("手机号或身份证号与多个账号重复，请联系管理员处理");
        Map<String, Object> owner = matches.getFirst();
        if (!"OWNER".equals(String.valueOf(owner.get("role")))) throw new BusinessException("该手机号或身份证号已绑定其他角色账号");
        if (((Number) owner.get("status")).intValue() == 1) throw new BusinessException("该信息已有房东账号，请选择“已有房东账号”申请绑定房屋");
        if (!phone.equals(String.valueOf(owner.get("username"))) || !phone.equals(String.valueOf(owner.get("phone")))
                || !idCard.equals(String.valueOf(owner.get("id_card")))) {
            throw new BusinessException("手机号或身份证号与已注册信息不一致，请联系管理员处理");
        }
        long userId = ((Number) owner.get("id")).longValue();
        if (db.count("SELECT COUNT(*) FROM owner_application WHERE applicant_user_id=? AND status='PENDING'", userId) > 0) {
            throw new BusinessException("您的房东账号注册申请正在审核，请审核通过后再申请其他房屋");
        }
        db.update("UPDATE sys_user SET real_name=?,password=? WHERE id=?", name, passwordEncoder.encode("123456"), userId);
        return userId;
    }

    private long verifyExistingOwner(String name, String phone, String idCard, String password) {
        if (password == null || password.isBlank()) throw new BusinessException("请输入已有账号的登录密码");
        List<Map<String, Object>> matches = db.query("SELECT id,username,password,real_name,phone,id_card,role,status FROM sys_user WHERE username=? OR phone=? ORDER BY id", phone, phone);
        if (matches.size() != 1) throw new BusinessException("房东账号不存在，请检查手机号");
        Map<String, Object> owner = matches.getFirst();
        if (!"OWNER".equals(String.valueOf(owner.get("role")))) throw new BusinessException("该账号不是房东账号");
        if (((Number) owner.get("status")).intValue() != 1) throw new BusinessException("该房东账号尚未通过认证，暂不能追加房屋");
        if (!passwordEncoder.matches(password, String.valueOf(owner.get("password")))) throw new BusinessException("已有账号的登录密码不正确");
        if (!name.equals(String.valueOf(owner.get("real_name")))) throw new BusinessException("申请人姓名与已有账号不一致");
        Object savedIdCard = owner.get("id_card");
        if (savedIdCard != null && !String.valueOf(savedIdCard).isBlank() && !idCard.equals(String.valueOf(savedIdCard))) {
            throw new BusinessException("身份证号与已有账号不一致");
        }
        long userId = ((Number) owner.get("id")).longValue();
        if (savedIdCard == null || String.valueOf(savedIdCard).isBlank()) {
            if (db.count("SELECT COUNT(*) FROM sys_user WHERE id<>? AND id_card=?", userId, idCard) > 0) {
                throw new BusinessException("该身份证号已绑定其他账号");
            }
            db.update("UPDATE sys_user SET id_card=? WHERE id=?", idCard, userId);
        }
        return userId;
    }

    @GetMapping("/api/owner-applications")
    public ApiResponse<PageResult<Map<String, Object>>> list(@RequestParam(defaultValue = "1") int pageNum,
                                                              @RequestParam(defaultValue = "10") int pageSize,
                                                              @RequestParam(required = false) String keyword,
                                                              @RequestParam(required = false) String status,
                                                              HttpServletRequest request) {
        RequestContext.requireRole(request, "ADMIN", "POLICE");
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        List<Object> args = new ArrayList<>();
        if (keyword != null && !keyword.isBlank()) {
            where.append(" AND (oa.applicant_name LIKE ? OR oa.phone LIKE ? OR oa.id_card LIKE ? OR h.room_no LIKE ?)");
            String like = "%" + keyword.trim() + "%"; args.add(like); args.add(like); args.add(like); args.add(like);
        }
        if (status != null && !status.isBlank()) { where.append(" AND oa.status=?"); args.add(status); }
        String from = " FROM owner_application oa JOIN house h ON h.id=oa.house_id JOIN building b ON b.id=h.building_id JOIN community c ON c.id=b.community_id JOIN sys_user a ON a.id=oa.applicant_user_id LEFT JOIN sys_user r ON r.id=oa.reviewer_id";
        String select = "SELECT oa.id,oa.house_id AS houseId,oa.application_type AS applicationType,CONCAT(c.name,' / ',b.name,' / ',h.unit_no,h.room_no) AS houseName,oa.applicant_name AS applicantName,oa.phone,oa.id_card AS idCard,a.username AS accountUsername,a.status AS accountStatus,oa.attachment,oa.status,r.real_name AS reviewerName,oa.review_comment AS reviewComment,oa.reviewed_at AS reviewedAt,oa.created_at AS createdAt";
        return ApiResponse.ok(db.page(select + from + where + " ORDER BY oa.id DESC", "SELECT COUNT(*)" + from + where, args, pageNum, pageSize));
    }

    @PutMapping("/api/owner-applications/{id}/review")
    @Transactional
    public ApiResponse<Map<String, Object>> review(@PathVariable long id, @Valid @RequestBody ReviewRequest body,
                                                   HttpServletRequest request) {
        LoginUser login = RequestContext.requireRole(request, "ADMIN", "POLICE");
        if (!Set.of("APPROVED", "REJECTED").contains(body.status())) throw new BusinessException("审核状态不正确");
        Map<String, Object> application = db.one("SELECT oa.*,h.owner_id,u.username,u.role,u.status AS account_status FROM owner_application oa JOIN house h ON h.id=oa.house_id JOIN sys_user u ON u.id=oa.applicant_user_id WHERE oa.id=? AND oa.status='PENDING'", id);
        if (application == null) throw new BusinessException("申请不存在或已经审核");
        long userId = ((Number) application.get("applicant_user_id")).longValue();
        String username = String.valueOf(application.get("username"));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("status", body.status()); result.put("applicationType", application.get("application_type"));
        if ("APPROVED".equals(body.status())) {
            if (application.get("owner_id") != null) throw new BusinessException("该房屋已经绑定房东");
            if (!"OWNER".equals(String.valueOf(application.get("role")))) throw new BusinessException("申请账号不是房东角色");
            boolean activated = ((Number) application.get("account_status")).intValue() == 0;
            if (activated) db.update("UPDATE sys_user SET status=1 WHERE id=?", userId);
            db.update("UPDATE house SET owner_id=? WHERE id=?", userId, application.get("house_id"));
            patrolAssignment.assignAfterApproval(((Number) application.get("house_id")).longValue(), login.id(), "房东登记审核通过");
            support.message(userId, "房东认证审核通过", activated
                    ? "您的房东账号和房屋认证已通过。登录账号为" + username + "，初始密码为123456。"
                    : "您的新房屋认证已通过，该房屋已绑定到现有房东账号。", "AUDIT", "OWNER_APPLICATION", id);
            result.put("accountActivated", activated); result.put("username", username);
            if (activated) result.put("initialPassword", "123456");
        } else if (((Number) application.get("account_status")).intValue() == 1) {
            support.message(userId, "房东认证申请未通过", body.comment() == null || body.comment().isBlank() ? "您的房屋认证申请未通过。" : "您的房屋认证申请未通过：" + body.comment(), "AUDIT", "OWNER_APPLICATION", id);
        }
        db.update("UPDATE owner_application SET status=?,reviewer_id=?,review_comment=?,reviewed_at=NOW() WHERE id=?",
                body.status(), login.id(), body.comment(), id);
        support.log(login, "房东认证", "APPROVED".equals(body.status()) ? "审核通过" : "审核驳回", "申请ID：" + id, request);
        return ApiResponse.ok(result);
    }

    public record ApplyRequest(@NotBlank(message = "房屋标识不能为空") String publicId,
                               String applicationType,
                               @NotBlank(message = "请输入姓名") String name,
                               @NotBlank(message = "请输入手机号") String phone,
                               @NotBlank(message = "请输入身份证号") String idCard,
                               String password,
                               @NotBlank(message = "请上传房产或身份证明") String attachment) {}

    public record ReviewRequest(@NotBlank(message = "请选择审核结果") String status, String comment) {}
}
