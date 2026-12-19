package com.trustdesk.api.questionnaire;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import com.trustdesk.api.excel.AnswerCell;
import com.trustdesk.api.excel.ColumnMapping;
import com.trustdesk.api.excel.ExcelQuestionnaireReader;
import com.trustdesk.api.excel.ExcelQuestionnaireWriter;
import com.trustdesk.api.excel.InvalidSpreadsheetException;
import com.trustdesk.api.excel.ParsedQuestion;
import com.trustdesk.api.excel.SheetPreview;
import com.trustdesk.api.library.AnswerLibrary;
import com.trustdesk.api.library.CitationSnapshot;
import com.trustdesk.api.storage.FileStorage;
import com.trustdesk.api.team.Permissions;
import com.trustdesk.api.tenant.TenantContext;

@Service
public class QuestionnaireService {

    private static final int PREVIEW_MAX_ROWS = 50;
    private static final int PREVIEW_MAX_COLUMNS = 26;

    private final QuestionnaireRepository questionnaires;
    private final QuestionRepository questions;
    private final AnswerCitationRepository citations;
    private final AnswerLibrary library;
    private final Permissions permissions;
    private final ExcelQuestionnaireReader reader;
    private final ExcelQuestionnaireWriter writer;
    private final FileStorage storage;

    public QuestionnaireService(QuestionnaireRepository questionnaires, QuestionRepository questions,
                                AnswerCitationRepository citations, AnswerLibrary library, Permissions permissions,
                                ExcelQuestionnaireReader reader, ExcelQuestionnaireWriter writer,
                                FileStorage storage) {
        this.questionnaires = questionnaires;
        this.questions = questions;
        this.citations = citations;
        this.library = library;
        this.permissions = permissions;
        this.reader = reader;
        this.writer = writer;
        this.storage = storage;
    }

    @Transactional
    public QuestionnaireResponse create(CreateQuestionnaireRequest request) {
        return QuestionnaireResponse.from(questionnaires.save(new Questionnaire(request.name().trim())));
    }

    /** Kiểm tra file là .xlsx hợp lệ, lưu bản gốc, tạo questionnaire ở trạng thái UPLOADED. */
    @Transactional
    public QuestionnaireResponse upload(MultipartFile file) {
        String filename = cleanFilename(file.getOriginalFilename());
        if (!filename.toLowerCase().endsWith(".xlsx")) {
            throw new InvalidSpreadsheetException("Only .xlsx files are supported");
        }
        byte[] content = readBytes(file);
        if (content.length == 0) {
            throw new InvalidSpreadsheetException("The file is empty");
        }
        reader.sheetNames(new ByteArrayInputStream(content)); // ném lỗi nếu không mở được bằng Excel

        String key = TenantContext.requireTenantId() + "/" + UUID.randomUUID() + ".xlsx";
        storage.put(key, content);
        try {
            String name = filename.substring(0, filename.length() - ".xlsx".length());
            return QuestionnaireResponse.from(questionnaires.save(Questionnaire.fromUpload(name, filename, key)));
        } catch (RuntimeException e) {
            storage.delete(key); // không để lại file mồ côi khi lưu database thất bại
            throw e;
        }
    }

    @Transactional(readOnly = true)
    public List<QuestionnaireResponse> list() {
        return questionnaires.findAllByOrderByIdDesc().stream().map(QuestionnaireResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public QuestionnaireResponse get(Long id) {
        return QuestionnaireResponse.from(requireVisible(id));
    }

    @Transactional(readOnly = true)
    public SheetPreview preview(Long id, String sheetName, int maxRows) {
        Questionnaire questionnaire = requireFile(requireVisible(id));
        int rows = Math.clamp(maxRows, 1, PREVIEW_MAX_ROWS);
        try (InputStream in = storage.open(questionnaire.getStorageKey())) {
            return reader.preview(in, sheetName, rows, PREVIEW_MAX_COLUMNS);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Tách câu hỏi theo cột người dùng chọn. Gọi lại nhiều lần được: câu hỏi cũ bị thay thế. */
    @Transactional
    public MappingResponse map(Long id, MappingRequest request) {
        Questionnaire questionnaire = requireFile(requireVisible(id));
        ColumnMapping mapping = request.toColumnMapping();

        List<ParsedQuestion> parsed;
        try (InputStream in = storage.open(questionnaire.getStorageKey())) {
            parsed = reader.readQuestions(in, mapping);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (parsed.isEmpty()) {
            throw new InvalidSpreadsheetException("No questions found in column " + mapping.questionColumn()
                + " from row " + mapping.startRow());
        }

        questions.deleteAllByQuestionnaireId(questionnaire.getId());
        questions.saveAll(parsed.stream()
            .map(p -> new Question(questionnaire, mapping.sheetName(), p.rowIndex(), p.text()))
            .toList());
        questionnaire.applyMapping(mapping);
        return new MappingResponse(questionnaire.getId(), parsed.size());
    }

    @Transactional(readOnly = true)
    public List<QuestionResponse> questions(Long id) {
        Questionnaire questionnaire = requireVisible(id);
        Map<Long, List<AnswerCitation>> byQuestion = citations.findAllForQuestionnaire(questionnaire.getId())
            .stream()
            .collect(Collectors.groupingBy(AnswerCitation::getQuestionId));
        return questions.findAllByQuestionnaireIdOrderByRowIndex(questionnaire.getId()).stream()
            .map(q -> QuestionResponse.from(q, questionnaire.getAnswerColumn(),
                byQuestion.getOrDefault(q.getId(), List.of())))
            .toList();
    }

    @Transactional
    public QuestionResponse answer(Long questionnaireId, Long questionId, AnswerRequest request) {
        Questionnaire questionnaire = requireVisible(questionnaireId);
        Question question = questions.findVisible(questionId, questionnaire.getId())
            .filter(q -> q.getTenantId().equals(TenantContext.requireTenantId()))
            .orElseThrow(() -> new QuestionNotFoundException(questionId));
        permissions.requireCanAnswer();
        question.requireVersion(request.version());
        question.updateAnswer(request.answer());
        if (question.getAnswer() == null) {
            citations.deleteAllByQuestionId(question.getId()); // xoá câu trả lời thì bỏ luôn trích dẫn
        }
        return QuestionResponse.from(question, questionnaire.getAnswerColumn(),
            citations.findAllByQuestionIdOrderByPosition(question.getId()));
    }

    /** Duyệt, mở lại hoặc đánh dấu cần xem lại một câu trả lời. */
    @Transactional
    public QuestionResponse changeStatus(Long questionnaireId, Long questionId, StatusRequest request) {
        Questionnaire questionnaire = requireVisible(questionnaireId);
        Question question = questions.findVisible(questionId, questionnaire.getId())
            .filter(q -> q.getTenantId().equals(TenantContext.requireTenantId()))
            .orElseThrow(() -> new QuestionNotFoundException(questionId));
        if (request.status() == QuestionStatus.APPROVED) {
            permissions.requireCanReview();
        } else {
            permissions.requireCanAnswer();
        }
        question.requireVersion(request.version());
        question.changeStatus(request.status());
        List<AnswerCitation> cited = citations.findAllByQuestionIdOrderByPosition(question.getId());
        if (request.status() == QuestionStatus.APPROVED) {
            // Câu đã duyệt vào kho: lần sau gặp lại câu hỏi này (ở bảng hỏi khác) thì dùng lại, không gọi LLM
            library.remember(question.getId(), question.getText(), question.getAnswer(), question.getAnswerType(),
                cited.stream()
                    .map(c -> new CitationSnapshot(c.getChunkId(), c.getDocumentTitle(), c.getHeading(), c.getQuote(),
                        c.getPageStart(), c.getPageEnd()))
                    .toList());
        }
        return QuestionResponse.from(question, questionnaire.getAnswerColumn(), cited);
    }

    /** Trả về file gốc của khách, đã điền câu trả lời vào cột trả lời. */
    @Transactional(readOnly = true)
    public ExportedFile export(Long id) {
        Questionnaire questionnaire = requireFile(requireVisible(id));
        if (questionnaire.getStatus() != QuestionnaireStatus.MAPPED) {
            throw new InvalidSpreadsheetException("Choose the question and answer columns before exporting");
        }
        List<AnswerCell> answers = questions.findAllByQuestionnaireIdOrderByRowIndex(questionnaire.getId()).stream()
            .map(q -> new AnswerCell(q.getRowIndex(), q.getAnswer()))
            .toList();

        byte[] content;
        try (InputStream in = storage.open(questionnaire.getStorageKey())) {
            content = writer.writeAnswers(in, questionnaire.getSheetName(), questionnaire.getAnswerColumn(), answers);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        String original = questionnaire.getOriginalFilename();
        String base = original.toLowerCase().endsWith(".xlsx") ? original.substring(0, original.length() - 5) : original;
        return new ExportedFile(base + "-answered.xlsx", content);
    }

    private Questionnaire requireVisible(Long id) {
        return questionnaires.findVisibleById(id)
            // Lớp bảo vệ thứ hai: kể cả khi filter bị tắt nhầm, vẫn không trả dữ liệu tenant khác
            .filter(q -> q.getTenantId().equals(TenantContext.requireTenantId()))
            // 404 thay vì 403: không tiết lộ rằng id này có tồn tại ở tenant khác
            .orElseThrow(() -> new QuestionnaireNotFoundException(id));
    }

    private static Questionnaire requireFile(Questionnaire questionnaire) {
        if (!questionnaire.hasFile()) {
            throw new InvalidSpreadsheetException("This questionnaire has no uploaded file");
        }
        return questionnaire;
    }

    /** Một số trình duyệt gửi cả đường dẫn đầy đủ: chỉ giữ tên file. */
    private static String cleanFilename(String original) {
        if (original == null || original.isBlank()) {
            return "questionnaire.xlsx";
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
