package com.trustdesk.api.docservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/** Kiểm tra cách gọi doc-service và cách đọc kết quả/lỗi, với một server HTTP giả. */
class HttpDocServiceClientTest {

    private MockRestServiceServer server;
    private HttpDocServiceClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://doc-service");
        server = MockRestServiceServer.bindTo(builder).build();
        client = new HttpDocServiceClient(builder);
    }

    @Test
    void parseSendsTheFileAndReadsSnakeCaseFields() {
        server.expect(requestTo("http://doc-service/parse"))
            .andExpect(method(HttpMethod.POST))
            .andExpect(content().contentTypeCompatibleWith(MediaType.MULTIPART_FORM_DATA))
            .andRespond(withSuccess("""
                {"filename":"p.pdf","format":"pdf","chunk_count":1,"chunks":[
                  {"index":0,"heading":"","text":"Backups are encrypted.","tokens":6,"page_start":2,"page_end":3}
                ]}""", MediaType.APPLICATION_JSON));

        ParsedDocument parsed = client.parse("p.pdf", "%PDF".getBytes(StandardCharsets.UTF_8));

        assertThat(parsed.format()).isEqualTo("pdf");
        ParsedChunk chunk = parsed.chunks().get(0);
        assertThat(chunk.text()).isEqualTo("Backups are encrypted.");
        assertThat(chunk.pageStart()).isEqualTo(2);
        assertThat(chunk.pageEnd()).isEqualTo(3);
        server.verify();
    }

    @Test
    void parseClientErrorsBecomeDocumentParseExceptionWithTheDetail() {
        server.expect(requestTo("http://doc-service/parse"))
            .andRespond(withStatus(HttpStatus.UNPROCESSABLE_ENTITY)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"detail\":\"No text found in the document\"}"));

        assertThatThrownBy(() -> client.parse("scan.pdf", new byte[] {1}))
            .isInstanceOf(DocumentParseException.class)
            .hasMessage("No text found in the document");
    }

    @Test
    void parseServerErrorsMeanTheServiceIsUnavailable() {
        server.expect(requestTo("http://doc-service/parse")).andRespond(withStatus(HttpStatus.BAD_GATEWAY));

        assertThatThrownBy(() -> client.parse("a.md", new byte[] {1}))
            .isInstanceOf(DocServiceUnavailableException.class);
    }

    @Test
    void embedSendsJsonAndReadsVectors() {
        server.expect(requestTo("http://doc-service/embed"))
            .andExpect(method(HttpMethod.POST))
            .andExpect(content().json("""
                {"texts":["a","b"],"task":"document","titles":["T","T"]}"""))
            .andRespond(withSuccess("""
                {"model":"gemini-embedding-001","dimensions":2,"vectors":[[0.6,0.8],[1.0,0.0]]}""",
                MediaType.APPLICATION_JSON));

        Embeddings embeddings = client.embed(List.of("a", "b"), "document", List.of("T", "T"));

        assertThat(embeddings.model()).isEqualTo("gemini-embedding-001");
        assertThat(embeddings.vectors()).hasSize(2);
        assertThat(embeddings.vectors().get(0)).containsExactly(0.6f, 0.8f);
    }

    @Test
    void anyEmbedErrorBecomesEmbeddingUnavailable() {
        server.expect(requestTo("http://doc-service/embed"))
            .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"detail\":\"Embeddings are not configured: set GEMINI_API_KEY\"}"));

        assertThatThrownBy(() -> client.embed(List.of("a"), "query", null))
            .isInstanceOf(EmbeddingUnavailableException.class)
            .hasMessageContaining("503")
            .hasMessageContaining("GEMINI_API_KEY");
    }

    @Test
    void draftSendsQuestionAndSourcesAndReadsSnakeCaseFields() {
        server.expect(requestTo("http://doc-service/draft"))
            .andExpect(method(HttpMethod.POST))
            .andExpect(content().json("""
                {"question":"Is MFA required?","sources":[{"id":7,"heading":"Auth","text":"MFA is required."}]}"""))
            .andRespond(withSuccess("""
                {"model":"gemini","answer":"Yes.","answer_type":"YES",
                 "citations":[{"source_id":7,"quote":"MFA is required."}]}""", MediaType.APPLICATION_JSON));

        DraftResult draft = client.draft("Is MFA required?", List.of(new DraftSource(7, "Auth", "MFA is required.")));

        assertThat(draft.answerType()).isEqualTo("YES");
        assertThat(draft.citations()).containsExactly(new DraftCitation(7, "MFA is required."));
    }

    @Test
    void draftErrorsBecomeDraftUnavailableWithTheDetail() {
        server.expect(requestTo("http://doc-service/draft"))
            .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"detail\":\"quota exceeded\"}"));

        assertThatThrownBy(() -> client.draft("q", List.of()))
            .isInstanceOf(DraftUnavailableException.class)
            .hasMessage("Drafting failed (429): quota exceeded");
    }
}
