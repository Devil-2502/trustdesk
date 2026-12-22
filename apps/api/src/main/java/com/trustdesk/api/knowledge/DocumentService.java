package com.trustdesk.api.knowledge;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import com.trustdesk.api.demo.DemoLimits;
import com.trustdesk.api.docservice.DocServiceClient;
import com.trustdesk.api.docservice.EmbeddingUnavailableException;
import com.trustdesk.api.docservice.Embeddings;
import com.trustdesk.api.docservice.ParsedChunk;
import com.trustdesk.api.docservice.ParsedDocument;
import com.trustdesk.api.docservice.VectorCodec;
import com.trustdesk.api.storage.FileStorage;
import com.trustdesk.api.tenant.TenantContext;

/**
 * Nạp tài liệu vào kho kiến thức: lưu file gốc, cắt chunk (doc-service), tạo embedding (Gemini), lưu MySQL.
 *
 * Gọi doc-service và Gemini xong rồi mới mở transaction để ghi database: không giữ kết nối DB
 * trong lúc chờ mạng (có thể mất vài chục giây).
 */
@Service
public class DocumentService {

    private static final Logger log = LoggerFactory.getLogger(DocumentService.class);

    /** Đuôi file -> định dạng. Phải khớp với những gì doc-service đọc được. */
    private static final Map<String, String> EXTENSIONS = Map.of(
        ".pdf", "pdf", ".docx", "docx", ".md", "markdown", ".markdown", "markdown", ".txt", "text");

    private final KnowledgeDocumentRepository documents;
    private final DocumentChunkRepository chunks;
    private final DocServiceClient docService;
    private final FileStorage storage;
    private final DemoLimits demoLimits;
    private final TransactionTemplate transaction;

    public DocumentService(KnowledgeDocumentRepository documents, DocumentChunkRepository chunks,
                           DocServiceClient docService, FileStorage storage, DemoLimits demoLimits,
                           PlatformTransactionManager transactionManager) {
        this.documents = documents;
        this.chunks = chunks;
        this.docService = docService;
        this.storage = storage;
        this.demoLimits = demoLimits;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    public DocumentResponse upload(MultipartFile file) {
        String filename = cleanFilename(file.getOriginalFilename());
        String extension = extension(filename);
        if (!EXTENSIONS.containsKey(extension)) {
            throw new UnsupportedDocumentException("Supported files: .pdf, .docx, .md, .txt");
        }
        byte[] content = readBytes(file);
        if (content.length == 0) {
            throw new UnsupportedDocumentException("The file is empty");
        }
        Long tenantId = TenantContext.requireTenantId();
        demoLimits.beforeUpload(tenantId); // bản demo: giới hạn số file mỗi ngày (mỗi file tốn lượt tạo embedding)

        // 1. Cắt chunk. File hỏng hoặc không có chữ thì dừng ở đây, chưa lưu gì.
        ParsedDocument parsed = docService.parse(filename, content);
        List<ParsedChunk> parsedChunks = parsed.chunks();
        String title = titleOf(filename, extension, parsedChunks);

        // 2. Tạo embedding. Lỗi (chưa có key, hết quota...) không chặn việc lưu tài liệu.
        List<float[]> vectors = null;
        String embeddingModel = null;
        String embeddingError = null;
        try {
            Embeddings embeddings = docService.embed(
                parsedChunks.stream().map(DocumentService::textForEmbedding).toList(),
                "document",
                parsedChunks.stream().map(c -> title).toList());
            if (embeddings.vectors().size() != parsedChunks.size()) {
                throw new EmbeddingUnavailableException("Expected " + parsedChunks.size() + " vectors, got "
                    + embeddings.vectors().size());
            }
            vectors = embeddings.vectors();
            embeddingModel = embeddings.model();
        } catch (EmbeddingUnavailableException e) {
            log.warn("Saving document without embeddings: {}", e.getMessage());
            embeddingError = e.getMessage();
        }

        // 3. Lưu file gốc rồi ghi database trong một transaction
        String key = tenantId + "/documents/" + UUID.randomUUID() + extension;
        storage.put(key, content);
        try {
            final List<float[]> finalVectors = vectors;
            final String finalModel = embeddingModel;
            final String finalError = embeddingError;
            KnowledgeDocument saved = transaction.execute(status -> {
                KnowledgeDocument document = new KnowledgeDocument(
                    title, filename, parsed.format(), key, parsedChunks.size());
                if (finalModel != null) {
                    document.markEmbedded(finalModel);
                } else {
                    document.markEmbeddingFailed(finalError);
                }
                documents.save(document);

                List<DocumentChunk> rows = new ArrayList<>(parsedChunks.size());
                for (int i = 0; i < parsedChunks.size(); i++) {
                    ParsedChunk c = parsedChunks.get(i);
                    byte[] embedding = finalVectors == null ? null : VectorCodec.toBytes(finalVectors.get(i));
                    rows.add(new DocumentChunk(document.getId(), i, c.heading(), c.text(), c.tokens(),
                        c.pageStart(), c.pageEnd(), embedding));
                }
                chunks.saveAll(rows);
                return document;
            });
            return DocumentResponse.from(saved);
        } catch (RuntimeException e) {
            storage.delete(key); // không để lại file mồ côi
            throw e;
        }
    }

    @Transactional(readOnly = true)
    public List<DocumentResponse> list() {
        return documents.findAllByOrderByIdDesc().stream().map(DocumentResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public DocumentResponse get(Long id) {
        return DocumentResponse.from(requireVisible(id));
    }

    @Transactional(readOnly = true)
    public List<ChunkResponse> chunks(Long id) {
        KnowledgeDocument document = requireVisible(id);
        return chunks.findAllByDocumentIdOrderByChunkIndex(document.getId()).stream()
            .map(ChunkResponse::from)
            .toList();
    }

    @Transactional(readOnly = true)
    public SourceChunkResponse chunk(Long chunkId) {
        Long tenantId = TenantContext.requireTenantId();
        DocumentChunk chunk = chunks.findVisibleById(chunkId)
            .filter(c -> c.getTenantId().equals(tenantId))
            .orElseThrow(() -> new ChunkNotFoundException(chunkId));
        KnowledgeDocument document = requireVisible(chunk.getDocumentId());
        return new SourceChunkResponse(chunk.getId(), document.getId(), document.getTitle(), chunk.getHeading(),
            chunk.getContent(), chunk.getPageStart(), chunk.getPageEnd());
    }

    public void delete(Long id) {
        String key = transaction.execute(status -> {
            KnowledgeDocument document = requireVisible(id);
            documents.delete(document); // chunk bị xoá theo nhờ ON DELETE CASCADE
            return document.getStorageKey();
        });
        try {
            storage.delete(key);
        } catch (RuntimeException e) {
            log.warn("Could not delete stored file {}", key, e);
        }
    }

    private KnowledgeDocument requireVisible(Long id) {
        return documents.findVisibleById(id)
            .filter(d -> d.getTenantId().equals(TenantContext.requireTenantId()))
            .orElseThrow(() -> new DocumentNotFoundException(id));
    }

    /** Ghép heading vào trước nội dung: "MFA is required" nằm dưới "Access Control Policy > 3. Authentication"
     *  sẽ được embed cùng ngữ cảnh đó. */
    private static String textForEmbedding(ParsedChunk chunk) {
        return chunk.heading() == null || chunk.heading().isBlank()
            ? chunk.text()
            : chunk.heading() + "\n\n" + chunk.text();
    }

    /** Markdown/DOCX: lấy heading cấp cao nhất của chunk đầu (thường là tên policy); còn lại lấy tên file. */
    private static String titleOf(String filename, String extension, List<ParsedChunk> parsedChunks) {
        if (!parsedChunks.isEmpty()) {
            String heading = parsedChunks.get(0).heading();
            if (heading != null && !heading.isBlank()) {
                String top = heading.split(" > ")[0].trim();
                if (!top.isEmpty()) {
                    return top.length() > 255 ? top.substring(0, 255) : top;
                }
            }
        }
        return filename.substring(0, filename.length() - extension.length());
    }

    private static String extension(String filename) {
        int dot = filename.lastIndexOf('.');
        return dot < 0 ? "" : filename.substring(dot).toLowerCase(Locale.ROOT);
    }

    private static String cleanFilename(String original) {
        if (original == null || original.isBlank()) {
            return "document";
        }
        String name = original.replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1).trim();
        return name.length() > 255 ? name.substring(name.length() - 255) : name;
    }

    private static byte[] readBytes(MultipartFile file) {
        try {
            return file.getBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
