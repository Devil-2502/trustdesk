package com.trustdesk.api.answering;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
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

import com.trustdesk.api.docservice.DocServiceClient;
import com.trustdesk.api.docservice.DraftCitation;
import com.trustdesk.api.docservice.DraftResult;
import com.trustdesk.api.docservice.DraftSource;
import com.trustdesk.api.docservice.DraftUnavailableException;
import com.trustdesk.api.docservice.Embeddings;
import com.trustdesk.api.docservice.ParsedChunk;
import com.trustdesk.api.docservice.ParsedDocument;
import com.trustdesk.api.support.AbstractIntegrationTest;
import com.trustdesk.api.support.TestWorkbooks;

/** Luồng soạn nháp đầy đủ: câu hỏi từ Excel -> truy xuất trên MySQL thật -> LLM giả -> kiểm tra trích dẫn. */
class AnswerDraftTest extends AbstractIntegrationTest {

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
    }

    @Test
    void draftWithARealQuoteIsVerified() throws Exception {
        String token = register("Draft Corp");
        uploadPolicy(token);
        long[] ids = questionnaireWithQuestions(token);
        when(docService.draft(anyString(), anyList())).thenAnswer(call -> {
            List<DraftSource> sources = call.getArgument(1);
            DraftSource source = sources.get(0);
            return new DraftResult("fake-llm", "Yes. MFA is required for all administrative access.", "YES",
                List.of(new DraftCitation(source.id(), source.text())));
        });

        draft(token, ids[0], ids[1])
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.answerType").value("YES"))
            .andExpect(jsonPath("$.confidence").value("HIGH"))
            .andExpect(jsonPath("$.status").value("DRAFT"))
            .andExpect(jsonPath("$.citations[0].documentTitle").value("Access Control Policy"))
            .andExpect(jsonPath("$.citations[0].quote").value(MFA_TEXT))
            .andExpect(jsonPath("$.rejectedCitations.length()").value(0));

        // Câu hỏi được gửi đúng nguyên văn từ file Excel
        verify(docService).draft(eq("Is MFA required for administrative access?"), anyList());
    }

    @Test
    void fabricatedCitationsAreRemovedAndTheAnswerNeedsReview() throws Exception {
        String token = register("Fabricated Corp");
        uploadPolicy(token);
        long[] ids = questionnaireWithQuestions(token);
        when(docService.draft(anyString(), anyList())).thenAnswer(call -> {
            List<DraftSource> sources = call.getArgument(1);
            return new DraftResult("fake-llm", "Yes, with hardware tokens.", "YES", List.of(
                new DraftCitation(987654321L, MFA_TEXT),                                  // id bịa
                new DraftCitation(sources.get(0).id(), "MFA uses hardware tokens for everyone."))); // câu bịa
        });

        draft(token, ids[0], ids[1])
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.citations.length()").value(0))
            .andExpect(jsonPath("$.rejectedCitations.length()").value(2))
            .andExpect(jsonPath("$.confidence").value("LOW"))
            .andExpect(jsonPath("$.status").value("NEEDS_REVIEW"));
    }

    @Test
    void emptyKnowledgeBaseAnswersNotEnoughInformationWithoutCallingTheLlm() throws Exception {
        String token = register("Empty KB Corp");
        long[] ids = questionnaireWithQuestions(token);

        draft(token, ids[0], ids[1])
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.answerType").value("NOT_ENOUGH_INFORMATION"))
            .andExpect(jsonPath("$.status").value("NEEDS_REVIEW"));

        verify(docService, never()).draft(anyString(), anyList());
    }

    @Test
    void llmFailuresAreReportedAs503() throws Exception {
        String token = register("Quota Corp");
        uploadPolicy(token);
        long[] ids = questionnaireWithQuestions(token);
        when(docService.draft(anyString(), anyList()))
            .thenThrow(new DraftUnavailableException("Drafting failed (429): quota exceeded"));

        draft(token, ids[0], ids[1])
            .andExpect(status().isServiceUnavailable())
            .andExpect(jsonPath("$.detail").value("Drafting failed (429): quota exceeded"));
    }

    @Test
    void otherTenantsCannotDraftAnswersForTheQuestion() throws Exception {
        String owner = register("Owner Draft Corp");
        String other = register("Other Draft Corp");
        long[] ids = questionnaireWithQuestions(owner);

        draft(other, ids[0], ids[1]).andExpect(status().isNotFound());
        verify(docService, never()).draft(anyString(), anyList());
        verify(docService, never()).embed(anyList(), eq("query"), isNull());
    }

    private void uploadPolicy(String token) throws Exception {
        mvc.perform(multipart("/api/documents")
                .file(new MockMultipartFile("file", "access.md", "text/markdown", "# Access".getBytes()))
                .header(HttpHeaders.AUTHORIZATION, bearer(token)))
            .andExpect(status().isCreated());
    }

    /** Upload bảng hỏi mẫu, map cột, trả về {questionnaireId, id của câu hỏi MFA}. */
    private long[] questionnaireWithQuestions(String token) throws Exception {
        String created = mvc.perform(multipart("/api/questionnaires/upload")
                .file(new MockMultipartFile("file", "q.xlsx", XLSX, TestWorkbooks.securityQuestionnaire()))
                .header(HttpHeaders.AUTHORIZATION, bearer(token)))
            .andExpect(status().isCreated())
            .andReturn().getResponse().getContentAsString();
        long id = json.readTree(created).get("id").asLong();

        var mapping = Map.of("sheetName", TestWorkbooks.SHEET, "questionColumn", "B", "answerColumn", "C",
            "startRow", 3);
        mvc.perform(put("/api/questionnaires/{id}/mapping", id)
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(mapping)))
            .andExpect(status().isOk());

        String questions = mvc.perform(get("/api/questionnaires/{id}/questions", id)
                .header(HttpHeaders.AUTHORIZATION, bearer(token)))
            .andReturn().getResponse().getContentAsString();
        return new long[] {id, json.readTree(questions).get(0).get("id").asLong()};
    }

    private ResultActions draft(String token, long questionnaireId, long questionId) throws Exception {
        return mvc.perform(post("/api/questionnaires/{id}/questions/{qid}/draft", questionnaireId, questionId)
            .header(HttpHeaders.AUTHORIZATION, bearer(token)));
    }
}
