package com.liucang.doorplate.service;

import com.liucang.doorplate.security.LoginUser;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Service;

@Service
public class BusinessSupportService {
    private final DatabaseService db;

    public BusinessSupportService(DatabaseService db) {
        this.db = db;
    }

    public void message(long receiverId, String title, String content, String type,
                        String businessType, Long businessId) {
        db.update("INSERT INTO message(receiver_id,title,content,type,business_type,business_id) VALUES(?,?,?,?,?,?)",
                receiverId, title, content, type, businessType, businessId);
    }

    public void log(LoginUser user, String module, String action, String detail, HttpServletRequest request) {
        String ip = request == null ? null : request.getRemoteAddr();
        db.update("INSERT INTO operation_log(operator_id,operator_name,module,action,detail,result,ip_address) VALUES(?,?,?,?,?,'SUCCESS',?)",
                user == null ? null : user.id(), user == null ? "访客" : user.realName(), module, action, detail, ip);
    }
}

