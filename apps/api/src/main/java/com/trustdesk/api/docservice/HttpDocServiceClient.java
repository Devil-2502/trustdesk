package com.trustdesk.api.docservice;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

@Component
public class HttpDocServiceClient implements DocServiceClient {

    private final RestClient http;
    private final ObjectMapper json = new ObjectMapper();

    @Autowired
    public HttpDocServiceClient(RestClient.Builder builder, @Value("${trustdesk.doc-service.url}") String baseUrl) {
        this(builder.baseUrl(baseUrl).requestFactory(timeouts()));
    }

    /** Dùng trong test: builder đã được gắn MockRestServiceServer. */
    HttpDocServiceClient(RestClient.Builder builder) {
        this.http = builder.build();
    }

    private static SimpleClientHttpRequestFactory timeouts() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        // Embed vài trăm chunk có thể mất vài chục giây
        factory.setReadTimeout(Duration.ofSeconds(120));
        return factory;
    }

    @Override
    public ParsedDocument parse(String filename, byte[] content) {
        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("file", new ByteArrayResource(content) {
            @Override
            public String getFilename() {
                return filename;
            }
        });
        try {
            return http.post()
                .uri("/parse")
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(form)
                .retrieve()
                .body(ParsedDocument.class);
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().is4xxClientError()) {
                throw new DocumentParseException(detail(e));
            }
            throw new DocServiceUnavailableException("Document service failed: " + e.getStatusCode(), e);
        } catch (ResourceAccessException e) {
            throw new DocServiceUnavailableException("Document service is not reachable", e);
        }
    }

    @Override
    public Embeddings embed(List<String> texts, String task, List<String> titles) {
        Map<String, Object> body = titles == null
            ? Map.of("texts", texts, "task", task)
            : Map.of("texts", texts, "task", task, "titles", titles);
        try {
            return http.post()
                .uri("/embed")
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(Embeddings.class);
        } catch (RestClientResponseException e) {
            HttpStatusCode status = e.getStatusCode();
            throw new EmbeddingUnavailableException("Embedding failed (" + status.value() + "): " + detail(e));
        } catch (ResourceAccessException e) {
            throw new EmbeddingUnavailableException("Document service is not reachable");
        }
    }

    @Override
    public DraftResult draft(String question, List<DraftSource> sources) {
        Map<String, Object> body = Map.of("question", question, "sources", sources);
        try {
            return http.post()
                .uri("/draft")
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(DraftResult.class);
        } catch (RestClientResponseException e) {
            throw new DraftUnavailableException(
                "Drafting failed (" + e.getStatusCode().value() + "): " + detail(e), e.getStatusCode().value());
        } catch (ResourceAccessException e) {
            throw new DraftUnavailableException("Document service is not reachable", DraftUnavailableException.NO_RESPONSE);
        }
    }

    /** Lấy trường "detail" mà FastAPI trả về khi lỗi, để người dùng biết vì sao. */
    private String detail(RestClientResponseException e) {
        try {
            JsonNode node = json.readTree(e.getResponseBodyAsString()).path("detail");
            if (node.isTextual()) {
                return node.asText();
            }
        } catch (Exception ignored) {
            // Body không phải JSON
        }
        return "Document service returned " + e.getStatusCode().value();
    }
}
