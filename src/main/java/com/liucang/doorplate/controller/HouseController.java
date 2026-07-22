package com.liucang.doorplate.controller;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.liucang.doorplate.common.ApiResponse;
import com.liucang.doorplate.common.BusinessException;
import com.liucang.doorplate.common.PageResult;
import com.liucang.doorplate.security.LoginUser;
import com.liucang.doorplate.security.RequestContext;
import com.liucang.doorplate.service.BusinessSupportService;
import com.liucang.doorplate.service.DatabaseService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.*;

@RestController
public class HouseController {
    private final DatabaseService db;
    private final BusinessSupportService support;
    private final String publicBaseUrl;

    public HouseController(DatabaseService db, BusinessSupportService support,
                           @Value("${app.public-base-url:http://localhost:5173}") String publicBaseUrl) {
        this.db = db;
        this.support = support;
        this.publicBaseUrl = publicBaseUrl.replaceAll("/$", "");
    }

    @GetMapping("/api/houses")
    public ApiResponse<PageResult<Map<String, Object>>> list(@RequestParam(defaultValue = "1") int pageNum,
                                                             @RequestParam(defaultValue = "10") int pageSize,
                                                             @RequestParam(required = false) Long communityId,
                                                             @RequestParam(required = false) Long buildingId,
                                                             @RequestParam(required = false) Long ownerId,
                                                             @RequestParam(required = false) String usageStatus,
                                                             @RequestParam(required = false) String keyword,
                                                             HttpServletRequest request) {
        LoginUser login = RequestContext.user(request);
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        List<Object> args = new ArrayList<>();
        if (communityId != null) { where.append(" AND c.id=?"); args.add(communityId); }
        if (buildingId != null) { where.append(" AND h.building_id=?"); args.add(buildingId); }
        if (ownerId != null) { where.append(" AND h.owner_id=?"); args.add(ownerId); }
        if (usageStatus != null && !usageStatus.isBlank()) { where.append(" AND h.usage_status=?"); args.add(usageStatus); }
        if (keyword != null && !keyword.isBlank()) {
            where.append(" AND (b.name LIKE ? OR h.room_no LIKE ? OR u.real_name LIKE ?)");
            String like = "%" + keyword.trim() + "%"; args.add(like); args.add(like); args.add(like);
        }
        if ("OWNER".equals(login.role())) { where.append(" AND h.owner_id=?"); args.add(login.id()); }
        if ("TENANT".equals(login.role())) {
            where.append(" AND EXISTS(SELECT 1 FROM tenancy_record tr JOIN tenant_profile tp ON tp.id=tr.tenant_id WHERE tr.house_id=h.id AND tp.user_id=? AND tr.status='LIVING')");
            args.add(login.id());
        }
        String from = " FROM house h JOIN building b ON b.id=h.building_id JOIN community c ON c.id=b.community_id LEFT JOIN sys_user u ON u.id=h.owner_id";
        String select = "SELECT h.id,h.public_id AS publicId,c.id AS communityId,c.name AS communityName,b.id AS buildingId,b.name AS buildingName,h.owner_id AS ownerId,u.real_name AS ownerName,h.unit_no AS unitNo,h.room_no AS roomNo,h.floor_no AS floorNo,h.area,h.house_type AS houseType,h.usage_status AS usageStatus,h.qr_enabled AS qrEnabled,h.remark,h.created_at AS createdAt";
        return ApiResponse.ok(db.page(select + from + where + " ORDER BY h.id DESC", "SELECT COUNT(*)" + from + where, args, pageNum, pageSize));
    }

    @GetMapping("/api/houses/options")
    public ApiResponse<List<Map<String, Object>>> options(HttpServletRequest request) {
        LoginUser login = RequestContext.user(request);
        if ("OWNER".equals(login.role())) {
            return ApiResponse.ok(db.query("SELECT h.id,CONCAT(c.name,' / ',b.name,' / ',h.unit_no,h.room_no) AS label,h.public_id AS publicId FROM house h JOIN building b ON b.id=h.building_id JOIN community c ON c.id=b.community_id WHERE h.owner_id=? ORDER BY h.id", login.id()));
        }
        return ApiResponse.ok(db.query("SELECT h.id,CONCAT(c.name,' / ',b.name,' / ',h.unit_no,h.room_no) AS label,h.public_id AS publicId FROM house h JOIN building b ON b.id=h.building_id JOIN community c ON c.id=b.community_id ORDER BY h.id"));
    }

    @PostMapping("/api/houses")
    public ApiResponse<Map<String, Object>> create(@Valid @RequestBody HouseRequest body, HttpServletRequest request) {
        LoginUser user = RequestContext.requireRole(request, "ADMIN");
        String publicId = UUID.randomUUID().toString();
        Map<String, Object> values = values(body); values.put("publicId", publicId);
        Number id = db.insert("INSERT INTO house(public_id,building_id,owner_id,unit_no,room_no,floor_no,area,house_type,usage_status,qr_enabled,remark) VALUES(:publicId,:buildingId,:ownerId,:unitNo,:roomNo,:floorNo,:area,:houseType,:usageStatus,:qrEnabled,:remark)", values);
        support.log(user, "房屋管理", "新增房屋", body.unitNo() + body.roomNo(), request);
        return ApiResponse.ok(Map.of("id", id.longValue(), "publicId", publicId));
    }

    @PutMapping("/api/houses/{id}")
    public ApiResponse<Void> update(@PathVariable long id, @Valid @RequestBody HouseRequest body, HttpServletRequest request) {
        LoginUser user = RequestContext.requireRole(request, "ADMIN");
        db.update("UPDATE house SET building_id=?,owner_id=?,unit_no=?,room_no=?,floor_no=?,area=?,house_type=?,usage_status=?,qr_enabled=?,remark=? WHERE id=?",
                body.buildingId(), body.ownerId(), body.unitNo(), body.roomNo(), body.floorNo(), body.area(), body.houseType(), body.usageStatus(), body.qrEnabled(), body.remark(), id);
        support.log(user, "房屋管理", "修改房屋", "房屋ID：" + id, request);
        return ApiResponse.ok();
    }

    @DeleteMapping("/api/houses/{id}")
    public ApiResponse<Void> delete(@PathVariable long id, HttpServletRequest request) {
        LoginUser user = RequestContext.requireRole(request, "ADMIN");
        db.update("DELETE FROM house WHERE id=?", id);
        support.log(user, "房屋管理", "删除房屋", "房屋ID：" + id, request);
        return ApiResponse.ok();
    }

    @PutMapping("/api/houses/{id}/regenerate-qr")
    public ApiResponse<Map<String, String>> regenerate(@PathVariable long id, HttpServletRequest request) {
        LoginUser user = RequestContext.requireRole(request, "ADMIN");
        String publicId = UUID.randomUUID().toString();
        db.update("UPDATE house SET public_id=?,qr_enabled=1 WHERE id=?", publicId, id);
        support.log(user, "智慧门牌", "重新生成二维码", "房屋ID：" + id, request);
        return ApiResponse.ok(Map.of("publicId", publicId));
    }

    @GetMapping(value = "/api/public/doorplates/{publicId}/qr.png", produces = "image/png")
    public void qr(@PathVariable String publicId,
                   @RequestParam(required = false) String baseUrl,
                   HttpServletResponse response) throws Exception {
        Map<String, Object> house = db.one("SELECT id,qr_enabled FROM house WHERE public_id=?", publicId);
        if (house == null || ((Number) house.get("qr_enabled")).intValue() != 1) throw new BusinessException(404, "智慧门牌不存在或已停用");
        String safeBaseUrl = baseUrl != null && baseUrl.matches("^https?://[a-zA-Z0-9.:-]+$")
                ? baseUrl.replaceAll("/$", "") : publicBaseUrl;
        String url = safeBaseUrl + "/doorplate/" + publicId;
        BitMatrix matrix = new QRCodeWriter().encode(url, BarcodeFormat.QR_CODE, 360, 360);
        response.setContentType("image/png");
        response.setHeader("Content-Disposition", "inline; filename=doorplate.png");
        MatrixToImageWriter.writeToStream(matrix, "PNG", response.getOutputStream());
    }

    @GetMapping("/api/public/doorplates/{publicId}")
    public ApiResponse<Map<String, Object>> publicDoorplate(@PathVariable String publicId) {
        Map<String, Object> house = db.one("SELECT h.id,h.owner_id AS ownerId,c.name AS communityName,c.address,b.name AS buildingName,h.unit_no AS unitNo,h.room_no AS roomNo,h.floor_no AS floorNo,h.area,h.house_type AS houseType,h.usage_status AS usageStatus,h.qr_enabled AS qrEnabled FROM house h JOIN building b ON b.id=h.building_id JOIN community c ON c.id=b.community_id WHERE h.public_id=?", publicId);
        if (house == null || ((Number) house.get("qrEnabled")).intValue() != 1) throw new BusinessException(404, "智慧门牌不存在或已停用");
        long tenantCount = db.count("SELECT COUNT(*) FROM tenancy_record WHERE house_id=? AND status='LIVING'", house.get("id"));
        Map<String, Object> result = new LinkedHashMap<>(house);
        result.put("ownerRegistered", result.get("ownerId") != null);
        result.remove("id"); result.remove("ownerId"); result.remove("qrEnabled");
        result.put("currentTenantCount", tenantCount);
        result.put("policeContacts", db.query("SELECT real_name AS name,phone,police_no AS policeNo FROM sys_user WHERE role='POLICE' AND status=1 ORDER BY id"));
        result.put("notices", db.query("SELECT id,title,type,published_at AS publishedAt FROM notice WHERE status='PUBLISHED' ORDER BY pinned DESC,published_at DESC LIMIT 3"));
        return ApiResponse.ok(result);
    }

    @GetMapping("/api/houses/{id}/archive")
    public ApiResponse<Map<String, Object>> archive(@PathVariable long id, HttpServletRequest request) {
        LoginUser login = RequestContext.user(request);
        assertHouseAccess(id, login);
        Map<String, Object> house = db.one("SELECT h.*,c.name AS communityName,b.name AS buildingName,u.real_name AS ownerName,u.phone AS ownerPhone FROM house h JOIN building b ON b.id=h.building_id JOIN community c ON c.id=b.community_id LEFT JOIN sys_user u ON u.id=h.owner_id WHERE h.id=?", id);
        if (house == null) throw new BusinessException(404, "房屋不存在");
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("house", house);
        result.put("tenants", db.query("SELECT tr.id,tp.name,tp.phone,tp.id_card AS idCard,tr.start_date AS startDate,tr.end_date AS endDate,tr.status,tr.source FROM tenancy_record tr JOIN tenant_profile tp ON tp.id=tr.tenant_id WHERE tr.house_id=? ORDER BY tr.created_at DESC", id));
        result.put("permits", db.query("SELECT pa.id,u.real_name AS applicantName,pa.status,pa.created_at AS createdAt,pa.review_comment AS reviewComment FROM permit_application pa JOIN sys_user u ON u.id=pa.applicant_id WHERE pa.house_id=? ORDER BY pa.created_at DESC", id));
        result.put("patrols", db.query("SELECT pt.id,pt.title,u.real_name AS policeName,pt.status,pt.planned_date AS plannedDate,pt.completed_at AS completedAt FROM patrol_task pt JOIN sys_user u ON u.id=pt.police_id WHERE pt.house_id=? ORDER BY pt.created_at DESC", id));
        return ApiResponse.ok(result);
    }

    private void assertHouseAccess(long houseId, LoginUser login) {
        if ("ADMIN".equals(login.role()) || "POLICE".equals(login.role())) return;
        if ("OWNER".equals(login.role()) && db.count("SELECT COUNT(*) FROM house WHERE id=? AND owner_id=?", houseId, login.id()) > 0) return;
        if ("TENANT".equals(login.role()) && db.count("SELECT COUNT(*) FROM tenancy_record tr JOIN tenant_profile tp ON tp.id=tr.tenant_id WHERE tr.house_id=? AND tp.user_id=?", houseId, login.id()) > 0) return;
        throw new BusinessException(403, "无权查看该房屋档案");
    }

    private Map<String, Object> values(HouseRequest body) {
        Map<String, Object> map = new HashMap<>();
        map.put("buildingId", body.buildingId()); map.put("ownerId", body.ownerId());
        map.put("unitNo", body.unitNo()); map.put("roomNo", body.roomNo()); map.put("floorNo", body.floorNo());
        map.put("area", body.area()); map.put("houseType", body.houseType()); map.put("usageStatus", body.usageStatus());
        map.put("qrEnabled", body.qrEnabled() == null ? 1 : body.qrEnabled()); map.put("remark", body.remark());
        return map;
    }

    public record HouseRequest(@NotNull(message = "请选择楼栋") Long buildingId, Long ownerId,
                               @NotBlank(message = "请输入单元") String unitNo,
                               @NotBlank(message = "请输入房号") String roomNo,
                               @NotNull(message = "请输入楼层") Integer floorNo,
                               BigDecimal area, String houseType,
                               @NotBlank(message = "请选择房屋状态") String usageStatus,
                               Integer qrEnabled, String remark) {
    }
}
