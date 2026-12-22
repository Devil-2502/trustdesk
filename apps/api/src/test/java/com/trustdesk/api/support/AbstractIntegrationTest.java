package com.trustdesk.api.support;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.MySQLContainer;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Lớp cha cho integration test: chạy cả ứng dụng với MySQL 8.4 thật.
 *
 * Container được khởi động một lần và dùng chung cho mọi lớp test (singleton container),
 * thay vì mỗi lớp một container: CI nhanh hơn đáng kể.
 */
@SpringBootTest(properties = {
    "trustdesk.jwt.secret=test-secret-test-secret-test-secret-0001",
    "trustdesk.storage.dir=target/test-uploads",
    // Không chạy worker nền trong test: test job gọi worker.runOnce() để chạy tuần tự, kiểm chứng được.
    // (Mỗi lớp test có thể tạo một Spring context riêng; worker nền của context cũ sẽ tranh việc với mock mới.)
    "trustdesk.jobs.enabled=false",
    "trustdesk.jobs.backoff-base=PT0S"
})
@AutoConfigureMockMvc
public abstract class AbstractIntegrationTest {

    @ServiceConnection
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4");

    static {
        MYSQL.start();
    }

    @Autowired
    protected MockMvc mvc;

    @Autowired
    protected ObjectMapper json;

    /** Đăng ký user mới với một tenant mới, trả về access token. */
    protected String register(String tenantName) throws Exception {
        var body = Map.of(
            "email", "user-" + UUID.randomUUID() + "@example.com",
            "password", "matkhau123",
            "tenantName", tenantName);
        String response = mvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body)))
            .andExpect(status().isCreated())
            .andReturn().getResponse().getContentAsString();
        return json.readTree(response).get("accessToken").asText();
    }

    protected static String bearer(String token) {
        return "Bearer " + token;
    }
}
