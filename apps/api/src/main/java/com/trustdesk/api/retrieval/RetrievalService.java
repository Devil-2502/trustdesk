package com.trustdesk.api.retrieval;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import com.trustdesk.api.docservice.DocServiceClient;
import com.trustdesk.api.docservice.EmbeddingUnavailableException;
import com.trustdesk.api.docservice.Embeddings;
import com.trustdesk.api.docservice.VectorCodec;
import com.trustdesk.api.tenant.TenantContext;

/**
 * Hybrid retrieval: tìm chunk liên quan tới một câu hỏi bằng hai cách rồi gộp lại.
 *
 * - Full-text (MySQL FULLTEXT): giỏi bắt đúng từ khoá, mã hiệu, con số ("SOC 2", "TLS 1.2", "RPO").
 * - Vector (embedding Gemini): giỏi bắt cùng ý nhưng khác chữ ("2FA" và "multi-factor authentication").
 * Mỗi cách lấy top 20, gộp bằng Reciprocal Rank Fusion, trả về top 6.
 *
 * LƯU Ý BẢO MẬT: đây là SQL thuần (native), Hibernate tenant filter KHÔNG áp dụng.
 * Mọi câu SQL ở đây phải tự có "tenant_id = :tenantId".
 */
@Service
public class RetrievalService {

    public static final int CANDIDATES_PER_METHOD = 20;
    public static final int DEFAULT_LIMIT = 6;

    private static final Logger log = LoggerFactory.getLogger(RetrievalService.class);

    private final NamedParameterJdbcTemplate jdbc;
    private final DocServiceClient docService;

    public RetrievalService(NamedParameterJdbcTemplate jdbc, DocServiceClient docService) {
        this.jdbc = jdbc;
        this.docService = docService;
    }

    public SearchResponse search(String query, int limit) {
        return search(query, limit, SearchMode.HYBRID);
    }

    public SearchResponse search(String query, int limit, SearchMode mode) {
        Long tenantId = TenantContext.requireTenantId();

        List<Long> fullText = mode.usesFullText() ? fullTextSearch(tenantId, query) : List.of();

        List<Long> vector = List.of();
        boolean vectorSearch = false;
        String vectorError = null;
        try {
            if (mode.usesVector()) {
                vector = vectorSearch(tenantId, query);
                vectorSearch = true;
            }
        } catch (EmbeddingUnavailableException e) {
            // Không có embedding cho câu hỏi: vẫn trả kết quả full-text thay vì báo lỗi
            log.warn("Vector search skipped: {}", e.getMessage());
            vectorError = e.getMessage();
        }

        List<RankFusion.Fused> fused = RankFusion.fuse(List.of(fullText, vector), RankFusion.DEFAULT_K, limit);
        Map<Long, ChunkRow> rows = loadChunks(tenantId, fused.stream().map(RankFusion.Fused::id).toList());

        List<RetrievedChunk> results = new ArrayList<>();
        for (RankFusion.Fused f : fused) {
            ChunkRow row = rows.get(f.id());
            if (row == null) {
                continue; // chunk vừa bị xoá giữa hai câu truy vấn
            }
            results.add(new RetrievedChunk(row.id(), row.documentId(), row.documentTitle(), row.heading(),
                row.content(), row.pageStart(), row.pageEnd(), f.score(),
                f.rank(0) == 0 ? null : f.rank(0), f.rank(1) == 0 ? null : f.rank(1)));
        }
        return new SearchResponse(query, vectorSearch, vectorError, results);
    }

    /** MATCH ... AGAINST ở natural language mode: MySQL tự bỏ stopword ("do", "you", "is"...) và xếp theo độ liên quan. */
    List<Long> fullTextSearch(Long tenantId, String query) {
        String terms = sanitize(query);
        if (terms.isBlank()) {
            return List.of();
        }
        return jdbc.queryForList("""
            SELECT id FROM document_chunks
            WHERE tenant_id = :tenantId
              AND MATCH(heading, content) AGAINST (:terms IN NATURAL LANGUAGE MODE)
            ORDER BY MATCH(heading, content) AGAINST (:terms IN NATURAL LANGUAGE MODE) DESC, id
            LIMIT :limit
            """,
            new MapSqlParameterSource()
                .addValue("tenantId", tenantId)
                .addValue("terms", terms)
                .addValue("limit", CANDIDATES_PER_METHOD),
            Long.class);
    }

    /**
     * So câu hỏi với mọi chunk của tenant bằng tích vô hướng (vector đã chuẩn hoá nên chính là cosine).
     *
     * Quét toàn bộ trong Java là đủ nhanh cho kho vài nghìn chunk (vài mili giây). Khi lớn hơn
     * có thể chuyển sang chỉ mục vector chuyên dụng mà không đổi phần còn lại.
     */
    List<Long> vectorSearch(Long tenantId, String query) {
        Embeddings embeddings = docService.embed(List.of(query), "query", null);
        if (embeddings.vectors().size() != 1) {
            throw new EmbeddingUnavailableException("Expected 1 query vector");
        }
        float[] q = embeddings.vectors().get(0);

        record Scored(long id, double score) {
        }
        List<Scored> scored = new ArrayList<>();
        jdbc.query("""
            SELECT id, embedding FROM document_chunks
            WHERE tenant_id = :tenantId AND embedding IS NOT NULL
            """,
            new MapSqlParameterSource("tenantId", tenantId),
            rs -> {
                float[] v = VectorCodec.fromBytes(rs.getBytes("embedding"));
                if (v.length == q.length) { // bỏ qua chunk embed bằng model/số chiều khác
                    scored.add(new Scored(rs.getLong("id"), dot(q, v)));
                }
            });
        return scored.stream()
            .sorted(Comparator.comparingDouble((Scored s) -> -s.score()).thenComparingLong(Scored::id))
            .limit(CANDIDATES_PER_METHOD)
            .map(Scored::id)
            .toList();
    }

    private Map<Long, ChunkRow> loadChunks(Long tenantId, List<Long> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        List<ChunkRow> rows = jdbc.query("""
            SELECT c.id, c.document_id, d.title, c.heading, c.content, c.page_start, c.page_end
            FROM document_chunks c
            JOIN documents d ON d.id = c.document_id AND d.tenant_id = c.tenant_id
            WHERE c.tenant_id = :tenantId AND c.id IN (:ids)
            """,
            new MapSqlParameterSource().addValue("tenantId", tenantId).addValue("ids", ids),
            (rs, i) -> new ChunkRow(rs.getLong("id"), rs.getLong("document_id"), rs.getString("title"),
                rs.getString("heading"), rs.getString("content"),
                rs.getObject("page_start", Integer.class),
                rs.getObject("page_end", Integer.class)));
        return rows.stream().collect(Collectors.toMap(ChunkRow::id, Function.identity()));
    }

    static double dot(float[] a, float[] b) {
        double sum = 0;
        for (int i = 0; i < a.length; i++) {
            sum += a[i] * b[i];
        }
        return sum;
    }

    /** Bỏ ký tự đặc biệt để người dùng không vô tình (hay cố ý) chèn toán tử full-text. */
    static String sanitize(String query) {
        return query == null ? "" : query.replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
    }

    private record ChunkRow(Long id, Long documentId, String documentTitle, String heading, String content,
                            Integer pageStart, Integer pageEnd) {
    }
}
