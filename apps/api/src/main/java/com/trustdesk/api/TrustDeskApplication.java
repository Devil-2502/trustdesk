package com.trustdesk.api;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;

// Tắt tài khoản mặc định do Spring tự sinh; app dùng JWT riêng
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
public class TrustDeskApplication {

    public static void main(String[] args) {
        SpringApplication.run(TrustDeskApplication.class, args);
    }
}
