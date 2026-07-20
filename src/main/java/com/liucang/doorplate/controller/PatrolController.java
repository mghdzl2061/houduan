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

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

@RestController
@RequestMapping("/api/patrols")
public class PatrolController {
    private final DatabaseService db;
    private final BusinessSupportService support;

    public PatrolController(DatabaseService db, BusinessSupportService support) {
        this.db = db;
        this.support = support;
    }

    @GetMapping("/tasks")
    public ApiResponse<PageResult<Map<String, Object>>> tasks(@RequestParam(defaultValue = "1") int pageNum,
                                                              @RequestParam(defaultValue = "10") int pageSize,
                                                              @RequestParam(required = false) String status,
                                                              @RequestParam(required = false) String keyword,
                                                              @RequestParam(required = false) Long policeId,
                                                              HttpServletRequest request) {
        LoginUser login = RequestContext.user(request);
        db.update("UPDATE patrol_task SET status='OVERDUE' WHERE status IN ('PENDING','IN_PROGRESS') AND planned_date<CURDATE()");
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        List<Object> args = new ArrayList<>();
        if (status != null && !status.isBlank()) { where.append(" AND pt.status=?"); args.add(status); }
        if (policeId != null) { where.append(" AND pt.police_id=?"); args.add(policeId); }
        if (keyword != null && !keyword.isBlank()) {
            where.append(" AND (pt.title LIKE ? OR h.room_no LIKE ? OR u.real_name LIKE ?)");
            String like = "%" + keyword.trim() + "%"; args.add(like); args.add(like); args.add(like);
        }
        if ("POLICE".equals(login.role())) { where.append(" AND pt.police_id=?"); args.add(login.id()); }
        String from = " FROM patrol_task pt JOIN house h ON h.id=pt.house_id JOIN building b ON b.id=h.building_id JOIN community c ON c.id=b.community_id JOIN sys_user u ON u.id=pt.police_id JOIN sys_user creator ON creator.id=pt.created_by LEFT JOIN patrol_record pr ON pr.task_id=pt.id";
        String select = "SELECT pt.id,pt.title,pt.house_id AS houseId,h.public_id AS publicId,CONCAT(c.name,' / ',b.name,' / ',h.unit_no,h.room_no) AS houseName,pt.police_id AS policeId,u.real_name AS policeName,pt.description,pt.planned_date AS plannedDate,pt.priority,pt.status,creator.real_name AS creatorName,pt.completed_at AS completedAt,pt.created_at AS createdAt,pr.checkin_time AS checkinTime,pr.longitude,pr.latitude,pr.content,pr.exception_description AS exceptionDescription,pr.image_urls AS imageUrls";
        return ApiResponse.ok(db.page(select + from + where + " ORDER BY pt.id DESC", "SELECT COUNT(*)" + from + where, args, pageNum, pageSize));
    }

    @PostMapping("/tasks")
    @Transactional
    public ApiResponse<Map<String, Object>> createTask(@Valid @RequestBody TaskRequest body,
                                                       HttpServletRequest request) {
        LoginUser login = RequestContext.requireRole(request, "ADMIN", "POLICE");
        Map<String, Object> values = new HashMap<>();
        values.put("title", body.title()); values.put("houseId", body.houseId()); values.put("policeId", body.policeId());
        values.put("description", body.description()); values.put("plannedDate", body.plannedDate());
        values.put("priority", body.priority() == null ? "NORMAL" : body.priority()); values.put("createdBy", login.id());
        long id = db.insert("INSERT INTO patrol_task(title,house_id,police_id,description,planned_date,priority,status,created_by) VALUES(:title,:houseId,:policeId,:description,:plannedDate,:priority,'PENDING',:createdBy)", values).longValue();
        support.message(body.policeId(), "新的巡查任务", "您有一项新的巡查任务：" + body.title() + "。", "PATROL", "PATROL", id);
        support.log(login, "巡查管理", "创建任务", body.title(), request);
        return ApiResponse.ok(Map.of("id", id));
    }

    @PutMapping("/tasks/{id}")
    public ApiResponse<Void> updateTask(@PathVariable long id, @Valid @RequestBody TaskRequest body,
                                        HttpServletRequest request) {
        LoginUser login = RequestContext.requireRole(request, "ADMIN", "POLICE");
        if (db.count("SELECT COUNT(*) FROM patrol_task WHERE id=? AND status IN ('PENDING','OVERDUE')", id) == 0) throw new BusinessException("只有未完成任务可以修改");
        db.update("UPDATE patrol_task SET title=?,house_id=?,police_id=?,description=?,planned_date=?,priority=? WHERE id=?",
                body.title(), body.houseId(), body.policeId(), body.description(), body.plannedDate(), body.priority(), id);
        support.log(login, "巡查管理", "修改任务", "任务ID：" + id, request);
        return ApiResponse.ok();
    }

    @DeleteMapping("/tasks/{id}")
    public ApiResponse<Void> deleteTask(@PathVariable long id, HttpServletRequest request) {
        LoginUser login = RequestContext.requireRole(request, "ADMIN");
        if (db.count("SELECT COUNT(*) FROM patrol_task WHERE id=? AND status='COMPLETED'", id) > 0) throw new BusinessException("已完成任务不能删除");
        db.update("DELETE FROM patrol_task WHERE id=?", id);
        support.log(login, "巡查管理", "删除任务", "任务ID：" + id, request);
        return ApiResponse.ok();
    }

    @PutMapping("/tasks/{id}/start")
    public ApiResponse<Void> start(@PathVariable long id, HttpServletRequest request) {
        LoginUser login = RequestContext.requireRole(request, "POLICE", "ADMIN");
        int changed = "POLICE".equals(login.role())
                ? db.update("UPDATE patrol_task SET status='IN_PROGRESS' WHERE id=? AND police_id=? AND status IN ('PENDING','OVERDUE')", id, login.id())
                : db.update("UPDATE patrol_task SET status='IN_PROGRESS' WHERE id=? AND status IN ('PENDING','OVERDUE')", id);
        if (changed == 0) throw new BusinessException("任务不存在、无权执行或状态不正确");
        return ApiResponse.ok();
    }

    @PostMapping("/tasks/{id}/complete")
    @Transactional
    public ApiResponse<Void> complete(@PathVariable long id, @Valid @RequestBody CompleteRequest body,
                                      HttpServletRequest request) {
        LoginUser login = RequestContext.requireRole(request, "POLICE", "ADMIN");
        Map<String, Object> task = db.one("SELECT house_id,police_id,status,created_by,title FROM patrol_task WHERE id=?", id);
        if (task == null || "COMPLETED".equals(task.get("status"))) throw new BusinessException("任务不存在或已经完成");
        if ("POLICE".equals(login.role()) && ((Number) task.get("police_id")).longValue() != login.id()) throw new BusinessException(403, "只能完成分配给自己的任务");
        Map<String, Object> values = new HashMap<>();
        values.put("taskId", id); values.put("houseId", task.get("house_id")); values.put("policeId", task.get("police_id"));
        values.put("longitude", body.longitude()); values.put("latitude", body.latitude()); values.put("content", body.content());
        values.put("exceptionDescription", body.exceptionDescription()); values.put("imageUrls", body.imageUrls());
        db.insert("INSERT INTO patrol_record(task_id,house_id,police_id,checkin_time,longitude,latitude,content,exception_description,image_urls) VALUES(:taskId,:houseId,:policeId,NOW(),:longitude,:latitude,:content,:exceptionDescription,:imageUrls)", values);
        db.update("UPDATE patrol_task SET status='COMPLETED',completed_at=NOW() WHERE id=?", id);
        support.message(((Number) task.get("created_by")).longValue(), "巡查任务已完成", "任务“" + task.get("title") + "”已经完成。", "PATROL", "PATROL", id);
        support.log(login, "巡查管理", "完成巡查", "任务ID：" + id, request);
        return ApiResponse.ok();
    }

    public record TaskRequest(@NotBlank(message = "请输入任务标题") String title,
                              @NotNull(message = "请选择房屋") Long houseId,
                              @NotNull(message = "请选择执行民警") Long policeId,
                              String description,
                              @NotNull(message = "请选择计划日期") LocalDate plannedDate,
                              String priority) {
    }

    public record CompleteRequest(BigDecimal longitude, BigDecimal latitude,
                                  @NotBlank(message = "请填写巡查内容") String content,
                                  String exceptionDescription, String imageUrls) {
    }
}
