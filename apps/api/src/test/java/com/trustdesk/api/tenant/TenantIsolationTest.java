package com.trustdesk.api.tenant;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import com.trustdesk.api.support.AbstractIntegrationTest;

/** Chứng minh dữ liệu của tenant này không lộ sang tenant khác. */
class TenantIsolationTest extends AbstractIntegrationTest {

    @Test
    void tenantsOnlySeeTheirOwnQuestionnaires() throws Exception {
        String tokenA = register("Tenant A");
        String tokenB = register("Tenant B");

        create(tokenA, "A1");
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

    private long create(String token, String name) throws Exception {
        String response = mvc.perform(post("/api/questionnaires")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("name", name))))
            .andExpect(status().isCreated())
            .andReturn().getResponse().getContentAsString();
        return json.readTree(response).get("id").asLong();
    }
}
