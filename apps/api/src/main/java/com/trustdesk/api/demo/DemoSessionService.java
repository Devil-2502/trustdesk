package com.trustdesk.api.demo;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.trustdesk.api.auth.TokenResponse;
import com.trustdesk.api.security.AuthPrincipal;
import com.trustdesk.api.security.JwtService;
import com.trustdesk.api.storage.FileStorage;
import com.trustdesk.api.user.Role;

/**
 * Tạo một phiên demo: một tenant riêng, sao chép từ tenant mẫu, cùng một người dùng không có mật khẩu.
 *
 * Sao chép hoàn toàn bằng SQL (INSERT ... SELECT), kể cả embedding của từng đoạn policy, nên không tốn lượt gọi
 * LLM nào và mất dưới một giây. Id mới khác id cũ, nên trích dẫn, kho câu trả lời và đoạn nguồn đều được đánh lại
 * id để trỏ vào bản sao của chính tenant này, không bao giờ trỏ sang tenant mẫu.
 */
@Service
public class DemoSessionService {

    static final String DEMO_EMAIL_DOMAIN = "@demo.trustdesk.invalid";

    private final DemoTemplate template;
    private final DemoLimits limits;
    private final JdbcTemplate jdbc;
    private final FileStorage storage;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final ObjectMapper json;
    private final TransactionTemplate transaction;
    private final Duration sessionTtl;

    public DemoSessionService(DemoTemplate template, DemoLimits limits, JdbcTemplate jdbc, FileStorage storage,
                              PasswordEncoder passwordEncoder, JwtService jwtService, ObjectMapper json,
                              PlatformTransactionManager transactionManager,
                              @Value("${trustdesk.demo.session-ttl:PT24H}") Duration sessionTtl) {
        this.template = template;
        this.limits = limits;
        this.jdbc = jdbc;
        this.storage = storage;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.json = json;
        this.transaction = new TransactionTemplate(transactionManager);
        this.sessionTtl = sessionTtl;
    }

    public TokenResponse create(String clientIp) {
        long templateId = template.readyTenantId();
        limits.beforeNewSession(clientIp);
        String suffix = UUID.randomUUID().toString().replace("-", "");
        // Mật khẩu ngẫu nhiên không ai biết: chỉ vào được bằng token trả về ở đây
        String passwordHash = passwordEncoder.encode(UUID.randomUUID().toString());
        Instant expiresAt = Instant.now().plus(sessionTtl);
        long[] ids = transaction.execute(status -> copy(templateId, suffix, passwordHash, expiresAt));
        return TokenResponse.bearer(jwtService.issue(new AuthPrincipal(ids[1], ids[0], Role.OWNER)),
            jwtService.ttl().toSeconds());
    }

    private long[] copy(long from, String suffix, String passwordHash, Instant expiresAt) {
        long tenantId = DemoSql.insertTenant(jdbc, "Acme Software (demo)", DemoTemplate.KIND_DEMO, expiresAt);
        long userId = DemoSql.insertUser(jdbc, "demo-" + suffix + DEMO_EMAIL_DOMAIN, passwordHash);
        jdbc.update("INSERT INTO memberships (user_id, tenant_id, role) VALUES (?, ?, 'OWNER')", userId, tenantId);

        Map<Long, Long> chunks = copyDocuments(from, tenantId);
        jdbc.update("""
            INSERT INTO claims (tenant_id, framework, held, valid_until, evidence)
            SELECT ?, framework, held, valid_until, evidence FROM claims WHERE tenant_id = ?
            """, tenantId, from);
        Map<Long, Long> questions = copyQuestionnaires(from, tenantId);
        copyCitations(from, tenantId, questions, chunks);
        copyLibrary(from, tenantId, questions, chunks);
        return new long[] {tenantId, userId};
    }

    /** Tài liệu, file gốc và các đoạn kèm embedding. Trả về bảng đổi id đoạn cũ -> id đoạn mới. */
    private Map<Long, Long> copyDocuments(long from, long tenantId) {
        Map<Long, Long> chunks = new HashMap<>();
        List<Map<String, Object>> documents = jdbc.queryForList("""
            SELECT id, title, original_filename, format, storage_key, chunk_count, embedding_model, embedding_error
            FROM documents WHERE tenant_id = ? ORDER BY id
            """, from);
        for (Map<String, Object> doc : documents) {
            long oldId = ((Number) doc.get("id")).longValue();
            String oldKey = (String) doc.get("storage_key");
            String newKey = tenantId + "/documents/" + UUID.randomUUID() + extension(oldKey);
            copyFile(oldKey, newKey);
            long newId = DemoSql.insertReturningId(jdbc, """
                INSERT INTO documents (tenant_id, title, original_filename, format, storage_key, chunk_count,
                                       embedding_model, embedding_error)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, tenantId, doc.get("title"), doc.get("original_filename"), doc.get("format"), newKey,
                doc.get("chunk_count"), doc.get("embedding_model"), doc.get("embedding_error"));
            jdbc.update("""
                INSERT INTO document_chunks (tenant_id, document_id, chunk_index, heading, content, token_count,
                                             page_start, page_end, embedding)
                SELECT ?, ?, chunk_index, heading, content, token_count, page_start, page_end, embedding
                FROM document_chunks WHERE document_id = ?
                """, tenantId, newId, oldId);
            jdbc.query("""
                SELECT o.id, n.id FROM document_chunks o
                JOIN document_chunks n ON n.document_id = ? AND n.chunk_index = o.chunk_index
                WHERE o.document_id = ?
                """, (RowCallbackHandler) rs -> chunks.put(rs.getLong(1), rs.getLong(2)), newId, oldId);
        }
        return chunks;
    }

    /** Bảng hỏi, file Excel gốc (để xuất file vẫn giữ định dạng) và câu hỏi kèm câu trả lời. */
    private Map<Long, Long> copyQuestionnaires(long from, long tenantId) {
        Map<Long, Long> questions = new HashMap<>();
        List<Map<String, Object>> questionnaires = jdbc.queryForList("""
            SELECT id, name, status, original_filename, storage_key, sheet_name, question_column, answer_column,
                   start_row
            FROM questionnaires WHERE tenant_id = ? ORDER BY id
            """, from);
        for (Map<String, Object> q : questionnaires) {
            long oldId = ((Number) q.get("id")).longValue();
            String oldKey = (String) q.get("storage_key");
            String newKey = null;
            if (oldKey != null) {
                newKey = tenantId + "/" + UUID.randomUUID() + ".xlsx";
                copyFile(oldKey, newKey);
            }
            long newId = DemoSql.insertReturningId(jdbc, """
                INSERT INTO questionnaires (tenant_id, name, status, original_filename, storage_key, sheet_name,
                                            question_column, answer_column, start_row)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, tenantId, q.get("name"), q.get("status"), q.get("original_filename"), newKey,
                q.get("sheet_name"), q.get("question_column"), q.get("answer_column"), q.get("start_row"));
            jdbc.update("""
                INSERT INTO questions (tenant_id, questionnaire_id, sheet_name, row_index, text, answer, answer_type,
                                       confidence, answered_by, answered_at, warnings, status)
                SELECT ?, ?, sheet_name, row_index, text, answer, answer_type, confidence, answered_by, answered_at,
                       warnings, status
                FROM questions WHERE questionnaire_id = ?
                """, tenantId, newId, oldId);
            jdbc.query("""
                SELECT o.id, n.id FROM questions o
                JOIN questions n ON n.questionnaire_id = ? AND n.sheet_name = o.sheet_name AND n.row_index = o.row_index
                WHERE o.questionnaire_id = ?
                """, (RowCallbackHandler) rs -> questions.put(rs.getLong(1), rs.getLong(2)), newId, oldId);
        }
        return questions;
    }

    private void copyCitations(long from, long tenantId, Map<Long, Long> questions, Map<Long, Long> chunks) {
        List<Object[]> rows = new ArrayList<>();
        jdbc.query("""
            SELECT question_id, position, chunk_id, document_title, heading, quote, page_start, page_end
            FROM answer_citations WHERE tenant_id = ?
            """, (RowCallbackHandler) rs -> {
                Long question = questions.get(rs.getLong("question_id"));
                if (question == null) {
                    return;
                }
                long chunkId = rs.getLong("chunk_id");
                Long chunk = rs.wasNull() ? null : chunks.get(chunkId);
                rows.add(new Object[] {tenantId, question, rs.getInt("position"), chunk, rs.getString("document_title"),
                    rs.getString("heading"), rs.getString("quote"), rs.getObject("page_start"), rs.getObject("page_end")});
            }, from);
        jdbc.batchUpdate("""
            INSERT INTO answer_citations (tenant_id, question_id, position, chunk_id, document_title, heading, quote,
                                          page_start, page_end)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
            """, rows);
    }

    /** Kho câu trả lời đã duyệt; bản chụp trích dẫn (JSON) cũng được đổi sang id đoạn mới. */
    private void copyLibrary(long from, long tenantId, Map<Long, Long> questions, Map<Long, Long> chunks) {
        List<Object[]> rows = new ArrayList<>();
        jdbc.query("""
            SELECT question_hash, question_text, answer, answer_type, citations_json, source_question_id, approved_at
            FROM approved_answers WHERE tenant_id = ?
            """, (RowCallbackHandler) rs -> {
                long sourceId = rs.getLong("source_question_id");
                Long source = rs.wasNull() ? null : questions.get(sourceId);
                Timestamp approvedAt = rs.getTimestamp("approved_at");
                rows.add(new Object[] {tenantId, rs.getString("question_hash"), rs.getString("question_text"),
                    rs.getString("answer"), rs.getString("answer_type"),
                    remapCitations(rs.getString("citations_json"), chunks), source, approvedAt});
            }, from);
        jdbc.batchUpdate("""
            INSERT INTO approved_answers (tenant_id, question_hash, question_text, answer, answer_type, citations_json,
                                          source_question_id, approved_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            """, rows);
    }

    String remapCitations(String citationsJson, Map<Long, Long> chunks) {
        if (citationsJson == null || citationsJson.isBlank()) {
            return citationsJson;
        }
        try {
            JsonNode root = json.readTree(citationsJson);
            if (root.isArray()) {
                for (JsonNode node : root) {
                    if (node instanceof ObjectNode citation && citation.hasNonNull("chunkId")) {
                        Long mapped = chunks.get(citation.get("chunkId").asLong());
                        if (mapped == null) {
                            citation.putNull("chunkId");
                        } else {
                            citation.put("chunkId", mapped);
                        }
                    }
                }
            }
            return json.writeValueAsString(root);
        } catch (JsonProcessingException e) {
            return null; // bản chụp hỏng: bỏ trích dẫn còn hơn trỏ nhầm
        }
    }

    private void copyFile(String from, String to) {
        try (InputStream in = storage.open(from)) {
            storage.put(to, in.readAllBytes());
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot copy demo file " + from, e);
        }
    }

    private static String extension(String key) {
        int dot = key.lastIndexOf('.');
        int slash = key.lastIndexOf('/');
        return dot > slash ? key.substring(dot) : "";
    }
}
