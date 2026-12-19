package com.trustdesk.api.retrieval;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.ResultActions;

import com.trustdesk.api.docservice.DocServiceClient;
import com.trustdesk.api.docservice.EmbeddingUnavailableException;
import com.trustdesk.api.docservice.Embeddings;
import com.trustdesk.api.docservice.ParsedChunk;
import com.trustdesk.api.docservice.ParsedDocument;
import com.trustdesk.api.support.AbstractIntegrationTest;

/**
 * Hybrid retrieval trên MySQL thật (FULLTEXT thật), với embedding giả có chủ đích:
 * vector chỉ "hiểu" ý MFA, còn full-text chỉ khớp đúng chữ.
 */
class HybridSearchTest extends AbstractIntegrationTest {

    private static final float[] MFA = {1f, 0f};
    private static final float[] OTHER = {0f, 1f};
    private static final float[] MOSTLY_OTHER = {0.6f, 0.8f};

    private static final ParsedDocument POLICY = new ParsedDocument("markdown", List.of(
        new ParsedChunk(0, "Access Control Policy > Authentication",
            "Multi-factor authentication is required for administrators.", 10, null, null),
        new ParsedChunk(1, "Access Control Policy > Passwords",
            "Passwords must be at least 14 characters long.", 9, null, null),
        new ParsedChunk(2, "Backup Policy > Backups",
            "Backups are encrypted with AES-256 and retained for 35 days.", 12, null, null)));

    @MockitoBean
    private DocServiceClient docService;

    @BeforeEach
    void setUp() {
        reset(docService);
        when(docService.parse(anyString(), any())).thenReturn(POLICY);
        // Embedding tài liệu: chunk multi-factor gần "MFA", chunk backup gần "OTHER" nhất, chunk mật khẩu ở giữa
        when(docService.embed(anyList(), eq("document"), anyList())).thenAnswer(call -> {
            List<String> texts = call.getArgument(0);
            List<float[]> vectors = texts.stream()
                .map(t -> t.contains("Multi-factor") ? MFA : t.contains("Passwords") ? MOSTLY_OTHER : OTHER)
                .toList();
            return new Embeddings("fake", 2, vectors);
        });
    }

    @Test
    void vectorSearchFindsSynonymsThatFullTextMisses() throws Exception {
        String token = register("Search Corp");
        upload(token);
        // "2FA" không xuất hiện chữ nào trong tài liệu, nhưng vector của câu hỏi gần chunk MFA
        when(docService.embed(eq(List.of("Is 2FA enforced?")), eq("query"), isNull()))
            .thenReturn(new Embeddings("fake", 2, List.of(MFA)));

        search(token, "Is 2FA enforced?")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.vectorSearch").value(true))
            .andExpect(jsonPath("$.results[0].heading").value("Access Control Policy > Authentication"))
            .andExpect(jsonPath("$.results[0].documentTitle").value("Access Control Policy"))
            .andExpect(jsonPath("$.results[0].vectorRank").value(1))
            .andExpect(jsonPath("$.results[0].fullTextRank").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    void fullTextFindsExactTermsAndBothMethodsAreFused() throws Exception {
        String token = register("Keyword Corp");
        upload(token);
        when(docService.embed(anyList(), eq("query"), isNull()))
            .thenReturn(new Embeddings("fake", 2, List.of(OTHER)));

        // Chỉ chunk backup chứa "encrypted" và "AES-256"; "are", "with" là stopword nên bị bỏ qua
        search(token, "Are backups encrypted with AES-256?")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.results[0].heading").value("Backup Policy > Backups"))
            .andExpect(jsonPath("$.results[0].fullTextRank").value(1))
            .andExpect(jsonPath("$.results[0].vectorRank").value(1));
    }

    @Test
    void fallsBackToFullTextWhenTheQueryCannotBeEmbedded() throws Exception {
        String token = register("Fallback Corp");
        upload(token);
        when(docService.embed(anyList(), eq("query"), isNull()))
            .thenThrow(new EmbeddingUnavailableException("Embedding failed (429): quota"));

        search(token, "password characters")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.vectorSearch").value(false))
            .andExpect(jsonPath("$.vectorSearchError").value("Embedding failed (429): quota"))
            .andExpect(jsonPath("$.results[0].heading").value("Access Control Policy > Passwords"));
    }

    @Test
    void searchNeverReturnsAnotherTenantsChunks() throws Exception {
        String owner = register("Owner Search Corp");
        String other = register("Other Search Corp");
        upload(owner);
        when(docService.embed(anyList(), eq("query"), isNull()))
            .thenReturn(new Embeddings("fake", 2, List.of(MFA)));

        search(other, "multi-factor authentication administrators")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.results.length()").value(0));
    }

    @Test
    void singleMethodModesAreAvailableForEvaluation() throws Exception {
        String token = register("Mode Corp");
        upload(token);
        when(docService.embed(anyList(), eq("query"), isNull()))
            .thenReturn(new Embeddings("fake", 2, List.of(MFA)));

        // Chỉ full-text: "2FA" không khớp chữ nào nên không có kết quả
        mvc.perform(get("/api/search").param("q", "Is 2FA enforced?").param("mode", "fulltext")
                .header(HttpHeaders.AUTHORIZATION, bearer(token)))
            .andExpect(jsonPath("$.vectorSearch").value(false))
            .andExpect(jsonPath("$.results.length()").value(0));

        // Chỉ vector: không có hạng full-text nào
        mvc.perform(get("/api/search").param("q", "Is 2FA enforced?").param("mode", "vector")
                .header(HttpHeaders.AUTHORIZATION, bearer(token)))
            .andExpect(jsonPath("$.vectorSearch").value(true))
            .andExpect(jsonPath("$.results[0].heading").value("Access Control Policy > Authentication"))
            .andExpect(jsonPath("$.results[*].fullTextRank", org.hamcrest.Matchers.everyItem(
                org.hamcrest.Matchers.nullValue())));
    }

    @Test
    void invalidQueriesAreRejected() throws Exception {
        String token = register("Validation Corp");

        search(token, " ").andExpect(status().isBadRequest());
        mvc.perform(get("/api/search").param("q", "mfa").param("k", "50")
                .header(HttpHeaders.AUTHORIZATION, bearer(token)))
            .andExpect(status().isBadRequest());
        mvc.perform(get("/api/search").param("q", "mfa").param("mode", "magic")
                .header(HttpHeaders.AUTHORIZATION, bearer(token)))
            .andExpect(status().isBadRequest());
    }

    private void upload(String token) throws Exception {
        mvc.perform(multipart("/api/documents")
                .file(new MockMultipartFile("file", "policy.md", "text/markdown", "# Policy".getBytes()))
                .header(HttpHeaders.AUTHORIZATION, bearer(token)))
            .andExpect(status().isCreated());
    }

    private ResultActions search(String token, String query) throws Exception {
        return mvc.perform(get("/api/search").param("q", query).header(HttpHeaders.AUTHORIZATION, bearer(token)));
    }
}
