package com.trustdesk.api.library;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.ResultActions;

import com.fasterxml.jackson.databind.JsonNode;
import com.trustdesk.api.docservice.DocServiceClient;
import com.trustdesk.api.docservice.DraftCitation;
import com.trustdesk.api.docservice.DraftResult;
import com.trustdesk.api.docservice.DraftSource;
import com.trustdesk.api.docservice.Embeddings;
import com.trustdesk.api.docservice.ParsedChunk;
import com.trustdesk.api.docservice.ParsedDocument;
import com.trustdesk.api.support.AbstractIntegrationTest;
import com.trustdesk.api.support.TestWorkbooks;

/** Câu đã duyệt được dùng lại ở bảng hỏi sau mà không gọi LLM; hai người sửa cùng câu thì người sau nhận 409. */
class AnswerLibraryTest extends AbstractIntegrationTest {

    private static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private static final String MFA_TEXT = "Multi-factor authentication is required for all administrative access.";

    @MockitoBean
    private DocServiceClient docService;

    @BeforeEach
    void setUp() {
        reset(docService);
        when(docService.parse(anyString(), any())).thenReturn(new ParsedDocument("markdown", List.of(
            new ParsedChunk(0, "Access Control Policy > Authentication", MFA_TEXT, 12, null, null))));
        when(docService.embed(anyList(), anyString(), any())).thenAnswer(call -> {
            List<String> texts = call.getArgument(0);
            return new Embeddings("fake", 2, texts.stream().map(t -> new float[] {1f, 0f}).toList());
        });
        when(docService.draft(anyString(), anyList())).thenAnswer(call -> {
            List<DraftSource> sources = call.getArgument(1);
            return new DraftResult("fake-llm", "Yes. MFA is required for administrative access.", "YES",
                List.of(new DraftCitation(sources.get(0).id(), sources.get(0).text())), 900, 40);
        });
    }

    @Test
    void approvedAnswersAreReusedWithoutCallingTheLlm() throws Exception {
        String token = register("Library Corp");
        uploadPolicy(token);

        // Bảng hỏi thứ nhất: AI soạn, người dùng duyệt
        long first = questionnaire(token);
        JsonNode q1 = questions(token, first).get(0);
        draft(token, first, q1.get("id").asLong()).andExpect(jsonPath("$.model").value("fake-llm"));
        setStatus(token, first, q1.get("id").asLong(), "APPROVED", null).andExpect(status().isOk());

        mvc.perform(get("/api/library").header(HttpHeaders.AUTHORIZATION, bearer(token)))
            .andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].question").value("Is MFA required for administrative access?"))
            .andExpect(jsonPath("$[0].citations[0].quote").value(MFA_TEXT))
            .andExpect(jsonPath("$[0].timesReused").value(0));

        // Bảng hỏi thứ hai có cùng câu hỏi: lấy từ kho, không gọi LLM thêm lần nào
        long second = questionnaire(token);
        JsonNode q2 = questions(token, second).get(0);
        draft(token, second, q2.get("id").asLong())
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.model").value("approved-answer-library"))
            .andExpect(jsonPath("$.confidence").value("HIGH"))
            .andExpect(jsonPath("$.citations[0].quote").value(MFA_TEXT));
        verify(docService, times(1)).draft(anyString(), anyList());

        mvc.perform(get("/api/questionnaires/{id}/questions", second).header(HttpHeaders.AUTHORIZATION, bearer(token)))
            .andExpect(jsonPath("$[0].answeredBy").value("LIBRARY"))
            .andExpect(jsonPath("$[0].answer").value("Yes. MFA is required for administrative access."))
            .andExpect(jsonPath("$[0].citations[0].documentTitle").value("Access Control Policy"));

        usage(token, first)
            .andExpect(jsonPath("$.llmCalls").value(1))
            .andExpect(jsonPath("$.libraryHits").value(0))
            .andExpect(jsonPath("$.promptTokens").value(900))
            .andExpect(jsonPath("$.outputTokens").value(40));
        usage(token, second)
            .andExpect(jsonPath("$.llmCalls").value(0))
            .andExpect(jsonPath("$.libraryHits").value(1))
            .andExpect(jsonPath("$.librarySavings").value(1.0));
        mvc.perform(get("/api/library").header(HttpHeaders.AUTHORIZATION, bearer(token)))
            .andExpect(jsonPath("$[0].timesReused").value(1));
    }

    @Test
    void deletingALibraryEntryMakesTheAiDraftAgain() throws Exception {
        String token = register("Forget Corp");
        uploadPolicy(token);
        long first = questionnaire(token);
        long q1 = questions(token, first).get(0).get("id").asLong();
        draft(token, first, q1);
        setStatus(token, first, q1, "APPROVED", null);
        String library = mvc.perform(get("/api/library").header(HttpHeaders.AUTHORIZATION, bearer(token)))
            .andReturn().getResponse().getContentAsString();
        long entry = json.readTree(library).get(0).get("id").asLong();

        mvc.perform(delete("/api/library/{id}", entry).header(HttpHeaders.AUTHORIZATION, bearer(token)))
            .andExpect(status().isNoContent());

        long second = questionnaire(token);
        draft(token, second, questions(token, second).get(0).get("id").asLong())
            .andExpect(jsonPath("$.model").value("fake-llm"));
        verify(docService, times(2)).draft(anyString(), anyList());
    }

    @Test
    void libraryIsPerTenant() throws Exception {
        String owner = register("Library Owner Corp");
        String other = register("Library Other Corp");
        uploadPolicy(owner);
        uploadPolicy(other);
        long first = questionnaire(owner);
        long q1 = questions(owner, first).get(0).get("id").asLong();
        draft(owner, first, q1);
        setStatus(owner, first, q1, "APPROVED", null);

        mvc.perform(get("/api/library").header(HttpHeaders.AUTHORIZATION, bearer(other)))
            .andExpect(jsonPath("$.length()").value(0));
        long otherQuestionnaire = questionnaire(other);
        draft(other, otherQuestionnaire, questions(other, otherQuestionnaire).get(0).get("id").asLong())
            .andExpect(jsonPath("$.model").value("fake-llm"));
    }

    @Test
    void staleVersionsAreRejectedSoNobodyOverwritesSomeoneElse() throws Exception {
        String token = register("Locking Corp");
        long id = questionnaire(token);
        JsonNode question = questions(token, id).get(0);
        long questionId = question.get("id").asLong();
        long opened = question.get("version").asLong();

        // Người A lưu trước
        answer(token, id, questionId, "Yes, for all admins.", opened).andExpect(status().isOk());
        // Người B vẫn đang sửa trên bản cũ
        answer(token, id, questionId, "No.", opened)
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("changed by someone else")));
        setStatus(token, id, questionId, "APPROVED", opened).andExpect(status().isConflict());

        long latest = questions(token, id).get(0).get("version").asLong();
        setStatus(token, id, questionId, "APPROVED", latest).andExpect(status().isOk());
        mvc.perform(get("/api/questionnaires/{id}/questions", id).header(HttpHeaders.AUTHORIZATION, bearer(token)))
            .andExpect(jsonPath("$[0].answer").value("Yes, for all admins."));
    }

    private void uploadPolicy(String token) throws Exception {
        mvc.perform(multipart("/api/documents")
                .file(new MockMultipartFile("file", "access.md", "text/markdown", "# Access".getBytes()))
                .header(HttpHeaders.AUTHORIZATION, bearer(token)))
            .andExpect(status().isCreated());
    }

    private long questionnaire(String token) throws Exception {
        String created = mvc.perform(multipart("/api/questionnaires/upload")
                .file(new MockMultipartFile("file", "q.xlsx", XLSX, TestWorkbooks.securityQuestionnaire()))
                .header(HttpHeaders.AUTHORIZATION, bearer(token)))
            .andExpect(status().isCreated())
            .andReturn().getResponse().getContentAsString();
        long id = json.readTree(created).get("id").asLong();
        var mapping = Map.of("sheetName", TestWorkbooks.SHEET, "questionColumn", "B", "answerColumn", "C",
            "startRow", 3);
        mvc.perform(put("/api/questionnaires/{id}/mapping", id).header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(mapping)))
            .andExpect(status().isOk());
        return id;
    }

    private JsonNode questions(String token, long id) throws Exception {
        return json.readTree(mvc.perform(get("/api/questionnaires/{id}/questions", id)
                .header(HttpHeaders.AUTHORIZATION, bearer(token)))
            .andReturn().getResponse().getContentAsString());
    }

    private ResultActions draft(String token, long id, long questionId) throws Exception {
        return mvc.perform(post("/api/questionnaires/{id}/questions/{qid}/draft", id, questionId)
            .header(HttpHeaders.AUTHORIZATION, bearer(token)));
    }

    private ResultActions setStatus(String token, long id, long questionId, String status, Long version)
        throws Exception {
        var body = version == null ? Map.of("status", status) : Map.of("status", status, "version", version);
        return mvc.perform(put("/api/questionnaires/{id}/questions/{qid}/status", id, questionId)
            .header(HttpHeaders.AUTHORIZATION, bearer(token))
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private ResultActions answer(String token, long id, long questionId, String text, long version) throws Exception {
        return mvc.perform(put("/api/questionnaires/{id}/questions/{qid}/answer", id, questionId)
            .header(HttpHeaders.AUTHORIZATION, bearer(token))
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("answer", text, "version", version))));
    }

    private ResultActions usage(String token, long id) throws Exception {
        return mvc.perform(get("/api/questionnaires/{id}/usage", id).header(HttpHeaders.AUTHORIZATION, bearer(token)));
    }
}
