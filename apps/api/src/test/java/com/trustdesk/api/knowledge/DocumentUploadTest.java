package com.trustdesk.api.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.ResultActions;

import com.trustdesk.api.docservice.DocServiceClient;
import com.trustdesk.api.docservice.DocumentParseException;
import com.trustdesk.api.docservice.EmbeddingUnavailableException;
import com.trustdesk.api.docservice.Embeddings;
import com.trustdesk.api.docservice.ParsedChunk;
import com.trustdesk.api.docservice.ParsedDocument;
import com.trustdesk.api.docservice.VectorCodec;
import com.trustdesk.api.support.AbstractIntegrationTest;

/** Nạp tài liệu vào kho kiến thức, với doc-service giả (không cần FastAPI hay Gemini thật). */
class DocumentUploadTest extends AbstractIntegrationTest {

    private static final byte[] POLICY = "# Access Control Policy\n\nMFA is required.".getBytes(StandardCharsets.UTF_8);

    private static final ParsedDocument PARSED = new ParsedDocument("markdown", List.of(
        new ParsedChunk(0, "Access Control Policy", "Owner: Security team.", 6, null, null),
        new ParsedChunk(1, "Access Control Policy > 3. Authentication", "MFA is required for all admins.", 9,
            null, null)));

    @MockitoBean
    private DocServiceClient docService;

    @Autowired
    private DocumentChunkRepository chunkRepository;

    @BeforeEach
    void setUp() {
        reset(docService);
        when(docService.parse(anyString(), any())).thenReturn(PARSED);
        when(docService.embed(anyList(), eq("document"), anyList())).thenAnswer(call -> {
            List<String> texts = call.getArgument(0);
            List<float[]> vectors = texts.stream().map(t -> new float[] {0.6f, 0.8f}).toList();
            return new Embeddings("gemini-embedding-001", 2, vectors);
        });
    }

    @Test
    void uploadStoresChunksWithEmbeddings() throws Exception {
        String token = register("Docs Corp");

        upload(token, "access-control.md", POLICY)
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.title").value("Access Control Policy"))
            .andExpect(jsonPath("$.format").value("markdown"))
            .andExpect(jsonPath("$.chunkCount").value(2))
            .andExpect(jsonPath("$.embedded").value(true))
            .andExpect(jsonPath("$.embeddingModel").value("gemini-embedding-001"));

        long id = onlyDocumentId(token);
        mvc.perform(get("/api/documents/{id}/chunks", id).header(HttpHeaders.AUTHORIZATION, bearer(token)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(2))
            .andExpect(jsonPath("$[1].heading").value("Access Control Policy > 3. Authentication"))
            .andExpect(jsonPath("$[1].text").value("MFA is required for all admins."))
            .andExpect(jsonPath("$[1].embedded").value(true));

        // Vector được lưu đúng byte và đọc lại được
        DocumentChunk saved = chunkRepository.findAll().stream()
            .filter(c -> c.getDocumentId().equals(id) && c.getChunkIndex() == 1)
            .findFirst().orElseThrow();
        assertThat(VectorCodec.fromBytes(saved.getEmbedding())).containsExactly(0.6f, 0.8f);

        // Heading được ghép vào text gửi đi embed, tiêu đề tài liệu được gửi kèm
        verify(docService).embed(
            List.of("Access Control Policy\n\nOwner: Security team.",
                "Access Control Policy > 3. Authentication\n\nMFA is required for all admins."),
            "document",
            List.of("Access Control Policy", "Access Control Policy"));
    }

    @Test
    void documentIsStillSavedWhenEmbeddingIsUnavailable() throws Exception {
        when(docService.embed(anyList(), anyString(), anyList()))
            .thenThrow(new EmbeddingUnavailableException("Embedding failed (503): set GEMINI_API_KEY"));
        String token = register("No Key Corp");

        upload(token, "policy.md", POLICY)
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.chunkCount").value(2))
            .andExpect(jsonPath("$.embedded").value(false))
            .andExpect(jsonPath("$.embeddingError").value("Embedding failed (503): set GEMINI_API_KEY"));
    }

    @Test
    void unreadableDocumentsAreRejectedAndNothingIsSaved() throws Exception {
        when(docService.parse(anyString(), any())).thenThrow(new DocumentParseException("Not a valid PDF file"));
        String token = register("Broken Corp");

        upload(token, "broken.pdf", new byte[] {1, 2, 3})
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.detail").value("Not a valid PDF file"));

        mvc.perform(get("/api/documents").header(HttpHeaders.AUTHORIZATION, bearer(token)))
            .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void unsupportedFileTypesAreRejectedWithoutCallingTheDocService() throws Exception {
        String token = register("Excel Corp");

        upload(token, "sheet.xlsx", new byte[] {1}).andExpect(status().isBadRequest());

        verify(docService, never()).parse(anyString(), any());
    }

    @Test
    void otherTenantsCannotSeeOrDeleteTheDocument() throws Exception {
        String owner = register("Owner Docs Corp");
        String other = register("Other Docs Corp");
        upload(owner, "policy.md", POLICY).andExpect(status().isCreated());
        long id = onlyDocumentId(owner);

        mvc.perform(get("/api/documents").header(HttpHeaders.AUTHORIZATION, bearer(other)))
            .andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/documents/{id}/chunks", id).header(HttpHeaders.AUTHORIZATION, bearer(other)))
            .andExpect(status().isNotFound());
        mvc.perform(delete("/api/documents/{id}", id).header(HttpHeaders.AUTHORIZATION, bearer(other)))
            .andExpect(status().isNotFound());

        mvc.perform(get("/api/documents/{id}", id).header(HttpHeaders.AUTHORIZATION, bearer(owner)))
            .andExpect(status().isOk());
    }

    @Test
    void aSingleChunkCanBeOpenedByItsOwnerOnly() throws Exception {
        String owner = register("Chunk Owner Corp");
        String other = register("Chunk Other Corp");
        upload(owner, "policy.md", POLICY).andExpect(status().isCreated());
        long id = onlyDocumentId(owner);
        String chunks = mvc.perform(get("/api/documents/{id}/chunks", id).header(HttpHeaders.AUTHORIZATION, bearer(owner)))
            .andReturn().getResponse().getContentAsString();
        long chunkId = json.readTree(chunks).get(1).get("id").asLong();

        mvc.perform(get("/api/documents/chunks/{chunkId}", chunkId).header(HttpHeaders.AUTHORIZATION, bearer(owner)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.documentId").value(id))
            .andExpect(jsonPath("$.documentTitle").value("Access Control Policy"))
            .andExpect(jsonPath("$.text").value("MFA is required for all admins."));
        mvc.perform(get("/api/documents/chunks/{chunkId}", chunkId).header(HttpHeaders.AUTHORIZATION, bearer(other)))
            .andExpect(status().isNotFound());
    }

    @Test
    void deletingADocumentRemovesItsChunks() throws Exception {
        String token = register("Delete Corp");
        upload(token, "policy.md", POLICY).andExpect(status().isCreated());
        long id = onlyDocumentId(token);

        mvc.perform(delete("/api/documents/{id}", id).header(HttpHeaders.AUTHORIZATION, bearer(token)))
            .andExpect(status().isNoContent());

        mvc.perform(get("/api/documents/{id}", id).header(HttpHeaders.AUTHORIZATION, bearer(token)))
            .andExpect(status().isNotFound());
        assertThat(chunkRepository.findAll()).noneMatch(c -> c.getDocumentId().equals(id));
    }

    private ResultActions upload(String token, String filename, byte[] content) throws Exception {
        return mvc.perform(multipart("/api/documents")
            .file(new MockMultipartFile("file", filename, "application/octet-stream", content))
            .header(HttpHeaders.AUTHORIZATION, bearer(token)));
    }

    private long onlyDocumentId(String token) throws Exception {
        String response = mvc.perform(get("/api/documents").header(HttpHeaders.AUTHORIZATION, bearer(token)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(1))
            .andReturn().getResponse().getContentAsString();
        return json.readTree(response).get(0).get("id").asLong();
    }
}
