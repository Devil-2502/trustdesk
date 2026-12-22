package com.trustdesk.api.demo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import com.fasterxml.jackson.databind.JsonNode;
import com.trustdesk.api.docservice.DocServiceClient;
import com.trustdesk.api.docservice.DraftCitation;
import com.trustdesk.api.docservice.DraftResult;
import com.trustdesk.api.docservice.DraftSource;
import com.trustdesk.api.docservice.Embeddings;
import com.trustdesk.api.docservice.ParsedChunk;
import com.trustdesk.api.docservice.ParsedDocument;
import com.trustdesk.api.support.AbstractIntegrationTest;

/**
 * Demo mode trên MySQL thật: nạp tenant mẫu (LLM giả), mở phiên demo, kiểm tra cách ly, giới hạn lượt và dọn dẹp.
 */
@TestPropertySource(properties = {
    "trustdesk.demo.enabled=true",
    "trustdesk.demo.seed-on-startup=false",
    "trustdesk.demo.sessions-per-ip-per-hour=3",
    "trustdesk.demo.llm-calls-per-tenant-per-day=2"
})
class DemoTest extends AbstractIntegrationTest {

    @MockitoBean
    private DocServiceClient docService;

    @Autowired
    private DemoTemplate template;

    @Autowired
    private DemoCleanup cleanup;

    @Autowired
    private JdbcTemplate jdbc;

    private static int ipCounter;

    @BeforeEach
    void setUp() {
        when(docService.parse(anyString(), any())).thenAnswer(call -> {
            String filename = call.getArgument(0);
            String title = filename.replaceAll("^\\d+-|\\.md$", "").replace('-', ' ');
            return new ParsedDocument("markdown", List.of(
                new ParsedChunk(0, title + " > Controls", "Policy text for " + title + ". Access is reviewed quarterly.",
                    20, null, null)));
        });
        when(docService.embed(anyList(), anyString(), any())).thenAnswer(call -> {
            List<String> texts = call.getArgument(0);
            return new Embeddings("fake", 2, texts.stream().map(t -> new float[] {1f, 0f}).toList());
        });
        when(docService.draft(anyString(), anyList())).thenAnswer(call -> {
            List<DraftSource> sources = call.getArgument(1);
            DraftSource source = sources.get(0);
            return new DraftResult("fake-llm", "Yes. " + source.text(), "YES",
                List.of(new DraftCitation(source.id(), source.text())));
        });
        template.ensureTemplate();
    }

    @Test
    void demoIsAdvertisedOnceTheTemplateIsReady() throws Exception {
        mvc.perform(get("/api/demo"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.enabled").value(true))
            .andExpect(jsonPath("$.ready").value(true));
    }

    @Test
    void aDemoSessionIsAPrivateCopyOfTheTemplate() throws Exception {
        String token = startDemo();

        mvc.perform(get("/api/me").header(HttpHeaders.AUTHORIZATION, bearer(token)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.role").value("OWNER"))
            .andExpect(jsonPath("$.demo").value(true))
            .andExpect(jsonPath("$.demoExpiresAt").isNotEmpty());

        JsonNode documents = getJson(token, "/api/documents");
        assertThat(documents.size()).isEqualTo(7);
        JsonNode questionnaires = getJson(token, "/api/questionnaires");
        assertThat(questionnaires.size()).isEqualTo(2);
        JsonNode claims = getJson(token, "/api/claims");
        assertThat(claims.size()).isEqualTo(2);
        JsonNode library = getJson(token, "/api/library");
        assertThat(library.size()).isGreaterThan(0);

        // Bảng hỏi đầu tiên đã có câu trả lời; trích dẫn trỏ vào đoạn của chính tenant demo này
        long firstId = idOf(questionnaires, "Acme vendor security questionnaire");
        JsonNode questions = getJson(token, "/api/questionnaires/" + firstId + "/questions");
        JsonNode answered = null;
        for (JsonNode q : questions) {
            if (q.get("citations").size() > 0) {
                answered = q;
                break;
            }
        }
        assertThat(answered).isNotNull();
        long chunkId = answered.get("citations").get(0).get("chunkId").asLong();
        mvc.perform(get("/api/documents/chunks/{id}", chunkId).header(HttpHeaders.AUTHORIZATION, bearer(token)))
            .andExpect(status().isOk());
        Long chunkTenant = jdbc.queryForObject("SELECT tenant_id FROM document_chunks WHERE id = ?", Long.class, chunkId);
        Long demoTenant = jdbc.queryForObject("SELECT tenant_id FROM questionnaires WHERE id = ?", Long.class, firstId);
        assertThat(chunkTenant).isEqualTo(demoTenant);

        // Kho câu trả lời cũng trỏ vào đoạn của tenant demo
        String citations = jdbc.queryForObject(
            "SELECT citations_json FROM approved_answers WHERE tenant_id = ? LIMIT 1", String.class, demoTenant);
        List<Long> templateChunks = jdbc.queryForList(
            "SELECT c.id FROM document_chunks c JOIN tenants t ON t.id = c.tenant_id WHERE t.kind = 'TEMPLATE'",
            Long.class);
        for (Long templateChunk : templateChunks) {
            assertThat(citations).doesNotContain("\"chunkId\":" + templateChunk + ",");
        }
    }

    @Test
    void twoVisitorsNeverSeeEachOthersChanges() throws Exception {
        String alice = startDemo();
        String bob = startDemo();
        long aliceQuestionnaire = idOf(getJson(alice, "/api/questionnaires"), "Globex supplier security assessment");
        JsonNode question = getJson(alice, "/api/questionnaires/" + aliceQuestionnaire + "/questions").get(0);

        var body = new HashMap<String, Object>();
        body.put("answer", "Changed by Alice");
        body.put("version", question.get("version").asLong());
        mvc.perform(put("/api/questionnaires/{id}/questions/{qid}/answer", aliceQuestionnaire, question.get("id").asLong())
                .header(HttpHeaders.AUTHORIZATION, bearer(alice))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body)))
            .andExpect(status().isOk());

        // Bob không thấy bảng hỏi của Alice, và bản của Bob vẫn trống
        mvc.perform(get("/api/questionnaires/{id}/questions", aliceQuestionnaire)
                .header(HttpHeaders.AUTHORIZATION, bearer(bob)))
            .andExpect(status().isNotFound());
        long bobQuestionnaire = idOf(getJson(bob, "/api/questionnaires"), "Globex supplier security assessment");
        assertThat(getJson(bob, "/api/questionnaires/" + bobQuestionnaire + "/questions").get(0).get("answer").isNull())
            .isTrue();
    }

    @Test
    void demoLimitsProtectTheSharedAiBudget() throws Exception {
        // Quá số phiên cho phép từ một IP
        RequestPostProcessor sameIp = request -> {
            request.setRemoteAddr("203.0.113.77");
            return request;
        };
        for (int i = 0; i < 3; i++) {
            mvc.perform(post("/api/demo/session").with(sameIp)).andExpect(status().isCreated());
        }
        mvc.perform(post("/api/demo/session").with(sameIp))
            .andExpect(status().isTooManyRequests())
            .andExpect(jsonPath("$.detail").value(containsString("Too many demo sessions")));

        // Hết lượt gọi AI trong ngày của tenant demo (giới hạn 2 trong test)
        String token = startDemo();
        long second = idOf(getJson(token, "/api/questionnaires"), "Globex supplier security assessment");
        JsonNode questions = getJson(token, "/api/questionnaires/" + second + "/questions");
        // Câu chưa có trong kho mới tốn lượt gọi LLM; trong dữ liệu mẫu đó là các câu cuối (câu mới)
        int llmCalls = 0;
        int lastStatus = 200;
        for (int i = questions.size() - 1; i >= 0 && lastStatus != 429; i--) {
            lastStatus = mvc.perform(post("/api/questionnaires/{id}/questions/{qid}/draft", second,
                    questions.get(i).get("id").asLong()).header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andReturn().getResponse().getStatus();
            if (lastStatus == 200) {
                llmCalls++;
            }
        }
        assertThat(lastStatus).isEqualTo(429);

        // Demo không được thêm thành viên (tránh dùng demo để tạo tài khoản thật)
        mvc.perform(post("/api/team/members").header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"someone@example.com\",\"role\":\"VIEWER\",\"password\":\"password-123\"}"))
            .andExpect(status().isForbidden());

        // Tenant thật không bị giới hạn bởi demo
        String regular = register("Regular Corp");
        mvc.perform(multipart("/api/documents")
                .file(new MockMultipartFile("file", "a.md", "text/markdown", "# A".getBytes()))
                .header(HttpHeaders.AUTHORIZATION, bearer(regular)))
            .andExpect(status().isCreated());
        assertThat(llmCalls).isLessThanOrEqualTo(2);
    }

    @Test
    void expiredDemosAreDeletedWithTheirFilesAndUsers() throws Exception {
        String token = startDemo();
        JsonNode me = getJson(token, "/api/me");
        long tenantId = me.get("tenantId").asLong();
        long userId = me.get("userId").asLong();
        Path tenantFiles = Path.of("target/test-uploads", String.valueOf(tenantId));
        assertThat(Files.exists(tenantFiles)).isTrue();

        jdbc.update("UPDATE tenants SET expires_at = NOW() - INTERVAL 1 HOUR WHERE id = ?", tenantId);
        assertThat(cleanup.removeExpired()).isGreaterThanOrEqualTo(1);

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM tenants WHERE id = ?", Integer.class, tenantId)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE id = ?", Integer.class, userId)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM questions WHERE tenant_id = ?", Integer.class, tenantId))
            .isZero();
        assertThat(Files.exists(tenantFiles)).isFalse();
        // Tenant mẫu vẫn còn nguyên
        mvc.perform(get("/api/demo")).andExpect(jsonPath("$.ready").value(true));
    }

    // ---- Hỗ trợ ---------------------------------------------------------------------------------------------

    /** Mỗi phiên một IP khác nhau để không chạm giới hạn số phiên mỗi IP. */
    private String startDemo() throws Exception {
        String ip = "198.51.100." + (++ipCounter % 250 + 1);
        String body = mvc.perform(post("/api/demo/session").with(request -> {
                request.setRemoteAddr(ip);
                return request;
            }))
            .andExpect(status().isCreated())
            .andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("accessToken").asText();
    }

    private JsonNode getJson(String token, String path) throws Exception {
        String body = mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, bearer(token)))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        return json.readTree(body);
    }

    private static long idOf(JsonNode questionnaires, String name) {
        for (JsonNode q : questionnaires) {
            if (name.equals(q.get("name").asText())) {
                return q.get("id").asLong();
            }
        }
        throw new AssertionError("No questionnaire named " + name + " in " + questionnaires);
    }
}
