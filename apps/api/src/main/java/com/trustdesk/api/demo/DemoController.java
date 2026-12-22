package com.trustdesk.api.demo;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.trustdesk.api.auth.TokenResponse;

import jakarta.servlet.http.HttpServletRequest;

/** Công khai, không cần đăng nhập: trang đăng nhập dùng để hiện nút "Thử demo" và mở một phiên demo. */
@RestController
@RequestMapping("/api/demo")
public class DemoController {

    private final DemoTemplate template;
    private final DemoSessionService sessions;

    public DemoController(DemoTemplate template, DemoSessionService sessions) {
        this.template = template;
        this.sessions = sessions;
    }

    @GetMapping
    public DemoTemplate.Status status() {
        return template.status();
    }

    /**
     * Mở một phiên demo mới: một công ty riêng đã có sẵn dữ liệu, hết hạn sau 24 giờ.
     * IP lấy sau khi Tomcat đã đọc X-Forwarded-For từ proxy tin cậy (server.forward-headers-strategy).
     */
    @PostMapping("/session")
    @ResponseStatus(HttpStatus.CREATED)
    public TokenResponse start(HttpServletRequest request) {
        return sessions.create(request.getRemoteAddr());
    }
}
