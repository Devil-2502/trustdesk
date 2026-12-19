package com.trustdesk.api.tenant;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Chạy toàn bộ ứng dụng với MySQL 8.4 thật (Testcontainers) để chứng minh
 * dữ liệu của tenant này không lộ sang tenant khác.
 */
@SpringBootTest(properties = "trustdesk.jwt.secret=test-secret-test-secret-test-secret-0001")
@AutoConfigureMockMvc
@Testcontainers
class TenantIsolationTest {

    @Container
    @ServiceConnection
    static MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.4");

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    @Test
    void tenantsOnlySeeTheirOwnQuestionnaires() throws Exception {
        String tokenA = register("Tenant A");
        String tokenB = register("Tenant B");

        long a1 = create(tokenA, "A1");
        create(tokenA, "A2");
        create(tokenB, "B1");

        mvc.perform(get("/api/questionnaires").header(HttpHeaders.AUTHORIZATION, bearer(tokenB)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].name").value("B1"));

        mvc.perform(get("/api/questionnaires").header(HttpHeaders.AUTHORIZATION, bearer(tokenA)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(2));
    }

    @Test
    void readingAnotherTenantsQuestionnaireByIdReturns404() throws Exception {
        String tokenA = register("Tenant A");
        String tokenB = register("Tenant B");
        long a1 = create(tokenA, "Secret of A");

        // 404 chứ không phải 403: không tiết lộ rằng id này tồn tại
        mvc.perform(get("/api/questionnaires/{id}", a1).header(HttpHeaders.AUTHORIZATION, bearer(tokenB)))
            .andExpect(status().isNotFound());

        mvc.perform(get("/api/questionnaires/{id}", a1).header(HttpHeaders.AUTHORIZATION, bearer(tokenA)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.name").value("Secret of A"));
    }

    @Test
    void questionnairesRequireAuthentication() throws Exception {
        mvc.perform(get("/api/questionnaires")).andExpect(status().isUnauthorized());
    }

    private String register(String tenantName) throws Exception {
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

    private long create(String token, String name) throws Exception {
        String response = mvc.perform(post("/api/questionnaires")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("name", name))))
            .andExpect(status().isCreated())
            .andReturn().getResponse().getContentAsString();
        return json.readTree(response).get("id").asLong();
    }

    private static String bearer(String token) {
        return "Bearer " + token;
    }
}
