package com.liucang.doorplate.controller;

import com.liucang.doorplate.common.ApiResponse;
import com.liucang.doorplate.common.PageResult;
import com.liucang.doorplate.security.LoginUser;
import com.liucang.doorplate.security.RequestContext;
import com.liucang.doorplate.service.DatabaseService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/messages")
public class MessageController {
    private final DatabaseService db;

    public MessageController(DatabaseService db) {
        this.db = db;
    }

    @GetMapping
    public ApiResponse<PageResult<Map<String, Object>>> list(@RequestParam(defaultValue = "1") int pageNum,
                                                             @RequestParam(defaultValue = "10") int pageSize,
                                                             @RequestParam(required = false) Integer isRead,
                                                             @RequestParam(required = false) String type,
                                                             HttpServletRequest request) {
        LoginUser login = RequestContext.user(request);
        StringBuilder where = new StringBuilder(" WHERE receiver_id=?");
        List<Object> args = new ArrayList<>(); args.add(login.id());
        if (isRead != null) { where.append(" AND is_read=?"); args.add(isRead); }
        if (type != null && !type.isBlank()) { where.append(" AND type=?"); args.add(type); }
        String select = "SELECT id,title,content,type,business_type AS businessType,business_id AS businessId,is_read AS isRead,read_at AS readAt,created_at AS createdAt FROM message";
        return ApiResponse.ok(db.page(select + where + " ORDER BY id DESC", "SELECT COUNT(*) FROM message" + where, args, pageNum, pageSize));
    }

    @GetMapping("/unread-count")
    public ApiResponse<Map<String, Long>> unread(HttpServletRequest request) {
        LoginUser login = RequestContext.user(request);
        return ApiResponse.ok(Map.of("count", db.count("SELECT COUNT(*) FROM message WHERE receiver_id=? AND is_read=0", login.id())));
    }

    @PutMapping("/{id}/read")
    public ApiResponse<Void> read(@PathVariable long id, HttpServletRequest request) {
        LoginUser login = RequestContext.user(request);
        db.update("UPDATE message SET is_read=1,read_at=NOW() WHERE id=? AND receiver_id=?", id, login.id());
        return ApiResponse.ok();
    }

    @PutMapping("/read-all")
    public ApiResponse<Void> readAll(HttpServletRequest request) {
        LoginUser login = RequestContext.user(request);
        db.update("UPDATE message SET is_read=1,read_at=NOW() WHERE receiver_id=? AND is_read=0", login.id());
        return ApiResponse.ok();
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable long id, HttpServletRequest request) {
        LoginUser login = RequestContext.user(request);
        db.update("DELETE FROM message WHERE id=? AND receiver_id=?", id, login.id());
        return ApiResponse.ok();
    }
}

