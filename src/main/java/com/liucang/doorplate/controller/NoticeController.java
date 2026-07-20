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
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/api/notices")
public class NoticeController {
    private final DatabaseService db;
    private final BusinessSupportService support;

    public NoticeController(DatabaseService db, BusinessSupportService support) {
        this.db = db;
        this.support = support;
    }

    @GetMapping
    public ApiResponse<PageResult<Map<String, Object>>> list(@RequestParam(defaultValue = "1") int pageNum,
                                                             @RequestParam(defaultValue = "10") int pageSize,
                                                             @RequestParam(required = false) String keyword,
                                                             @RequestParam(required = false) String status,
                                                             @RequestParam(required = false) String type,
                                                             HttpServletRequest request) {
        RequestContext.user(request);
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        List<Object> args = new ArrayList<>();
        if (keyword != null && !keyword.isBlank()) { where.append(" AND (n.title LIKE ? OR n.content LIKE ?)"); String like = "%" + keyword.trim() + "%"; args.add(like); args.add(like); }
        if (status != null && !status.isBlank()) { where.append(" AND n.status=?"); args.add(status); }
        if (type != null && !type.isBlank()) { where.append(" AND n.type=?"); args.add(type); }
        String from = " FROM notice n JOIN sys_user u ON u.id=n.publisher_id";
        String select = "SELECT n.id,n.title,n.content,n.type,n.status,n.pinned,u.real_name AS publisherName,n.published_at AS publishedAt,n.created_at AS createdAt";
        return ApiResponse.ok(db.page(select + from + where + " ORDER BY n.pinned DESC,n.id DESC", "SELECT COUNT(*)" + from + where, args, pageNum, pageSize));
    }

    @PostMapping
    public ApiResponse<Map<String, Object>> create(@Valid @RequestBody NoticeRequest body, HttpServletRequest request) {
        LoginUser login = RequestContext.requireRole(request, "ADMIN", "POLICE");
        Map<String, Object> values = new HashMap<>();
        values.put("title", body.title()); values.put("content", body.content()); values.put("type", body.type());
        values.put("status", body.status() == null ? "DRAFT" : body.status()); values.put("pinned", body.pinned() == null ? 0 : body.pinned()); values.put("publisherId", login.id());
        long id = db.insert("INSERT INTO notice(title,content,type,status,pinned,publisher_id,published_at) VALUES(:title,:content,:type,:status,:pinned,:publisherId,IF(:status='PUBLISHED',NOW(),NULL))", values).longValue();
        support.log(login, "通知公告", "新增公告", body.title(), request);
        return ApiResponse.ok(Map.of("id", id));
    }

    @PutMapping("/{id}")
    public ApiResponse<Void> update(@PathVariable long id, @Valid @RequestBody NoticeRequest body, HttpServletRequest request) {
        LoginUser login = RequestContext.requireRole(request, "ADMIN", "POLICE");
        db.update("UPDATE notice SET title=?,content=?,type=?,status=?,pinned=?,published_at=IF(?='PUBLISHED',COALESCE(published_at,NOW()),published_at) WHERE id=?",
                body.title(), body.content(), body.type(), body.status(), body.pinned(), body.status(), id);
        support.log(login, "通知公告", "修改公告", body.title(), request);
        return ApiResponse.ok();
    }

    @PutMapping("/{id}/publish")
    @Transactional
    public ApiResponse<Void> publish(@PathVariable long id, HttpServletRequest request) {
        LoginUser login = RequestContext.requireRole(request, "ADMIN", "POLICE");
        Map<String, Object> notice = db.one("SELECT title,type FROM notice WHERE id=?", id);
        db.update("UPDATE notice SET status='PUBLISHED',published_at=NOW() WHERE id=?", id);
        if (notice != null && ("SAFETY".equals(notice.get("type")) || "POLICY".equals(notice.get("type")))) {
            for (Map<String, Object> user : db.query("SELECT id FROM sys_user WHERE status=1")) {
                support.message(((Number) user.get("id")).longValue(), "重要公告：" + notice.get("title"), "请及时查看最新公告。", "NOTICE", "NOTICE", id);
            }
        }
        support.log(login, "通知公告", "发布公告", notice == null ? String.valueOf(id) : String.valueOf(notice.get("title")), request);
        return ApiResponse.ok();
    }

    @PutMapping("/{id}/withdraw")
    public ApiResponse<Void> withdraw(@PathVariable long id, HttpServletRequest request) {
        LoginUser login = RequestContext.requireRole(request, "ADMIN", "POLICE");
        db.update("UPDATE notice SET status='WITHDRAWN' WHERE id=?", id);
        support.log(login, "通知公告", "撤回公告", "公告ID：" + id, request);
        return ApiResponse.ok();
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable long id, HttpServletRequest request) {
        LoginUser login = RequestContext.requireRole(request, "ADMIN");
        db.update("DELETE FROM notice WHERE id=?", id);
        support.log(login, "通知公告", "删除公告", "公告ID：" + id, request);
        return ApiResponse.ok();
    }

    public record NoticeRequest(@NotBlank(message = "请输入公告标题") String title,
                                @NotBlank(message = "请输入公告内容") String content,
                                @NotBlank(message = "请选择公告类型") String type,
                                String status, Integer pinned) {
    }
}

