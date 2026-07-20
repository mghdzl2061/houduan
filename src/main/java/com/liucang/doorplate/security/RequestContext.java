package com.liucang.doorplate.security;

import com.liucang.doorplate.common.BusinessException;
import jakarta.servlet.http.HttpServletRequest;

import java.util.Arrays;

public final class RequestContext {
    private RequestContext() {
    }

    public static LoginUser user(HttpServletRequest request) {
        Object value = request.getAttribute(AuthInterceptor.LOGIN_USER);
        if (value instanceof LoginUser user) return user;
        throw new BusinessException(401, "请先登录");
    }

    public static LoginUser requireRole(HttpServletRequest request, String... roles) {
        LoginUser user = user(request);
        if (Arrays.stream(roles).noneMatch(user.role()::equals)) {
            throw new BusinessException(403, "当前账号没有此操作权限");
        }
        return user;
    }
}

