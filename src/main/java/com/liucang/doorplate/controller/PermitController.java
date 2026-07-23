package com.liucang.doorplate.controller;

import com.liucang.doorplate.common.ApiResponse;
import com.liucang.doorplate.common.BusinessException;
import com.liucang.doorplate.common.PageResult;
import com.liucang.doorplate.security.LoginUser;
import com.liucang.doorplate.security.RequestContext;
import com.liucang.doorplate.service.BusinessSupportService;
import com.liucang.doorplate.service.DatabaseService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/api/permits")
public class PermitController {
    private final DatabaseService db;
    private final BusinessSupportService support;

    public PermitController(DatabaseService db, BusinessSupportService support) {
        this.db = db;
        this.support = support;
    }

    @GetMapping
    public ApiResponse<PageResult<Map<String, Object>>> list(@RequestParam(defaultValue = "1") int pageNum,
                                                             @RequestParam(defaultValue = "10") int pageSize,
                                                             @RequestParam(required = false) String status,
                                                             @RequestParam(required = false) String keyword,
                                                             HttpServletRequest request) {
        LoginUser login = RequestContext.user(request);
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        List<Object> args = new ArrayList<>();
        if (status != null && !status.isBlank()) { where.append(" AND pa.status=?"); args.add(status); }
        if (keyword != null && !keyword.isBlank()) {
            where.append(" AND (u.real_name LIKE ? OR u.phone LIKE ? OR h.room_no LIKE ?)");
            String like = "%" + keyword.trim() + "%"; args.add(like); args.add(like); args.add(like);
        }
        if (!Set.of("ADMIN", "POLICE").contains(login.role())) { where.append(" AND pa.applicant_id=?"); args.add(login.id()); }
        String from = " FROM permit_application pa JOIN sys_user u ON u.id=pa.applicant_id JOIN house h ON h.id=pa.house_id JOIN building b ON b.id=h.building_id JOIN community c ON c.id=b.community_id LEFT JOIN sys_user r ON r.id=pa.reviewer_id";
        String select = "SELECT pa.id,pa.applicant_id AS applicantId,u.real_name AS applicantName,u.phone,pa.house_id AS houseId,CONCAT(c.name,' / ',b.name,' / ',h.unit_no,h.room_no) AS houseName,pa.tenancy_id AS tenancyId,pa.reason,pa.attachment,pa.status,r.real_name AS reviewerName,pa.review_comment AS reviewComment,pa.reviewed_at AS reviewedAt,pa.created_at AS createdAt,pa.updated_at AS updatedAt";
        return ApiResponse.ok(db.page(select + from + where + " ORDER BY pa.id DESC", "SELECT COUNT(*)" + from + where, args, pageNum, pageSize));
    }

    @GetMapping("/eligible-houses")
    public ApiResponse<List<Map<String, Object>>> eligibleHouses(HttpServletRequest request) {
        LoginUser login = RequestContext.requireRole(request, "OWNER", "TENANT");
        if ("OWNER".equals(login.role())) {
            return ApiResponse.ok(db.query("SELECT h.id,NULL AS tenancyId,CONCAT(c.name,' / ',b.name,' / ',h.unit_no,h.room_no) AS label FROM house h JOIN building b ON b.id=h.building_id JOIN community c ON c.id=b.community_id WHERE h.owner_id=? ORDER BY h.id", login.id()));
        }
        return ApiResponse.ok(db.query("SELECT h.id,tr.id AS tenancyId,CONCAT(c.name,' / ',b.name,' / ',h.unit_no,h.room_no) AS label FROM tenancy_record tr JOIN tenant_profile tp ON tp.id=tr.tenant_id JOIN house h ON h.id=tr.house_id JOIN building b ON b.id=h.building_id JOIN community c ON c.id=b.community_id WHERE tp.user_id=? AND tr.status='LIVING' ORDER BY tr.id DESC", login.id()));
    }

    @PostMapping
    @Transactional
    public ApiResponse<Map<String, Object>> create(@Valid @RequestBody PermitRequest body,
                                                   HttpServletRequest request) {
        LoginUser login = RequestContext.requireRole(request, "TENANT", "OWNER", "ADMIN");
        long applicantId;
        if ("ADMIN".equals(login.role())) {
            if (body.applicantId() == null) throw new BusinessException("请选择申请人");
            applicantId = body.applicantId();
        } else applicantId = login.id();
        Map<String, Object> applicant = db.one("SELECT id,real_name,role FROM sys_user WHERE id=? AND status=1", applicantId);
        if (applicant == null || !Set.of("OWNER", "TENANT").contains(String.valueOf(applicant.get("role")))) {
            throw new BusinessException("申请人账号不存在或角色不符合要求");
        }
        Long tenancyId = null;
        if ("OWNER".equals(String.valueOf(applicant.get("role")))) {
            if (db.count("SELECT COUNT(*) FROM house WHERE id=? AND owner_id=?", body.houseId(), applicantId) == 0) {
                throw new BusinessException("申请人不是该房屋的房东");
            }
        } else {
            Map<String, Object> tenancy = db.one("SELECT tr.id FROM tenancy_record tr JOIN tenant_profile tp ON tp.id=tr.tenant_id WHERE tr.house_id=? AND tp.user_id=? AND tr.status='LIVING' ORDER BY tr.id DESC LIMIT 1", body.houseId(), applicantId);
            if (tenancy == null) throw new BusinessException("申请人没有该房屋的有效入住记录");
            tenancyId = ((Number) tenancy.get("id")).longValue();
        }
        Map<String, Object> values = new HashMap<>();
        values.put("applicantId", applicantId); values.put("houseId", body.houseId()); values.put("tenancyId", tenancyId);
        values.put("reason", body.reason()); values.put("attachment", body.attachment());
        long id = db.insert("INSERT INTO permit_application(applicant_id,house_id,tenancy_id,reason,attachment,status) VALUES(:applicantId,:houseId,:tenancyId,:reason,:attachment,'PENDING')", values).longValue();
        for (Map<String, Object> police : db.query("SELECT id FROM sys_user WHERE role='POLICE' AND status=1")) {
            support.message(((Number) police.get("id")).longValue(), "新的居住证申请", applicant.get("real_name") + "提交了居住证申请。", "PERMIT", "PERMIT", id);
        }
        support.log(login, "居住证管理", "提交申请", "居住证申请ID：" + id, request);
        return ApiResponse.ok(Map.of("id", id, "status", "PENDING"));
    }

    @PutMapping("/{id}/review")
    @Transactional
    public ApiResponse<Void> review(@PathVariable long id, @Valid @RequestBody ReviewRequest body,
                                    HttpServletRequest request) {
        LoginUser login = RequestContext.requireRole(request, "POLICE", "ADMIN");
        if (!Set.of("PROCESSING", "APPROVED", "REJECTED", "COLLECTED").contains(body.status())) {
            throw new BusinessException("办理状态不正确");
        }
        Map<String, Object> row = db.one("SELECT applicant_id,status FROM permit_application WHERE id=?", id);
        if (row == null) throw new BusinessException(404, "居住证申请不存在");
        db.update("UPDATE permit_application SET status=?,reviewer_id=?,review_comment=?,reviewed_at=NOW() WHERE id=?",
                body.status(), login.id(), body.comment(), id);
        support.message(((Number) row.get("applicant_id")).longValue(), "居住证办理状态已更新",
                "您的居住证申请状态已更新为“" + statusText(body.status()) + "”。", "PERMIT", "PERMIT", id);
        support.log(login, "居住证管理", "更新办理状态", "申请ID：" + id + "，状态：" + body.status(), request);
        return ApiResponse.ok();
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable long id, HttpServletRequest request) {
        LoginUser login = RequestContext.requireRole(request, "ADMIN");
        db.update("DELETE FROM permit_application WHERE id=?", id);
        support.log(login, "居住证管理", "删除申请", "申请ID：" + id, request);
        return ApiResponse.ok();
    }

    private String statusText(String status) {
        return switch (status) {
            case "PROCESSING" -> "审核中";
            case "APPROVED" -> "已通过";
            case "REJECTED" -> "已驳回";
            case "COLLECTED" -> "已领取";
            default -> status;
        };
    }

    public record PermitRequest(Long applicantId, @NotNull(message = "请选择房屋") Long houseId,
                                Long tenancyId, @NotBlank(message = "请填写申请原因") String reason,
                                String attachment) {
    }

    public record ReviewRequest(@NotBlank(message = "请选择办理状态") String status, String comment) {
    }
}

