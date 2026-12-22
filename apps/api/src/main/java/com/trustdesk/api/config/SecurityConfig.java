package com.trustdesk.api.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

import com.trustdesk.api.security.JwtAuthenticationFilter;
import com.trustdesk.api.security.JwtService;

import jakarta.servlet.DispatcherType;

/** API stateless xác thực bằng JWT. */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, JwtService jwtService) throws Exception {
        http
            .csrf(AbstractHttpConfigurer::disable)
            .httpBasic(AbstractHttpConfigurer::disable)
            .formLogin(AbstractHttpConfigurer::disable)
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            // Thiếu hoặc sai token: trả 401 thay vì 403 mặc định
            .exceptionHandling(ex -> ex.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
            .authorizeHttpRequests(auth -> auth
                // SSE: request gốc đã được xác thực; lần dispatch ASYNC sau đó (khi stream kết thúc) không mang JWT
                .dispatcherTypeMatchers(DispatcherType.ASYNC).permitAll()
                // /error phải mở, nếu không lỗi 400/409 ở endpoint công khai sẽ bị che thành 401
                .requestMatchers("/api/health", "/actuator/health", "/error").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/auth/register", "/api/auth/login").permitAll()
                // Trang đăng nhập hỏi demo có bật không và mở phiên demo, trước khi có token
                .requestMatchers(HttpMethod.GET, "/api/demo").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/demo/session").permitAll()
                .anyRequest().authenticated())
            .addFilterBefore(new JwtAuthenticationFilter(jwtService), UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
