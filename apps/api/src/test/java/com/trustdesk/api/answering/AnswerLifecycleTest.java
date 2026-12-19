package com.trustdesk.api.answering;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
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
import com.trustdesk.api.docservice.Embeddings;
import com.trustdesk.api.docservice.ParsedChunk;
import com.trustdesk.api.docservice.ParsedDocument;
import com.trustdesk.api.support.AbstractIntegrationTest;

/** Câu trả lời của AI được lưu, xuất ra Excel, duyệt, và bị chặn bởi bảng claims khi cần. */
class AnswerLifecycleTest extends AbstractIntegrationTest {

    private static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private static final String SOC2_TEXT =
        "Acme Software has completed a SOC 2 Type II examination covering the Security criteria.";

    @MockitoBean
    private DocServiceClient docService;

    @BeforeEach
    void setUp() {
        reset(docService);
        when(docService.parse(anyString(), any())).thenReturn(new ParsedDocument("markdown", List.of(
            new ParsedChunk(0, "Vendor Policy > Certifications and audits", SOC2_TEXT, 20, null, null))));
        when(docService.embed(anyList(), anyString(), any())).thenAnswer(call -> {
            List<String> texts = call.getArgument(0);
            return new Embeddings("fake", 2, texts.stream().map(t -> new float[] {1f, 0f}).toList());
        });
        // LLM giả: trả lời Yes và trích nguyên văn đoạn đầu tiên
        when(docService.draft(anyString(), anyList())).thenAnswer(call -> {
            List<DraftSource> sources = call.getArgument(1);
            return new DraftResult("fake-llm", "Yes. We have a SOC 2 Type II report.", "YES",
                List.of(new DraftCitation(sources.get(0).id(), sources.get(0).text())));
        });
    }

    @Test
    void draftIsSavedWithCitationsAndExported() throws Exception {
        String token = register("Lifecycle Corp");
        uploadPolicy(token);
        validSoc2Claim(token);
        long[] ids = soc2Questionnaire(token);

        draft(token, ids).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DRAFT"));

        mvc.perform(get("/api/questionnaires/{id}/questions", ids[0]).header(HttpHeaders.AUTHORIZATION, bearer(token)))
            .andExpect(jsonPath("$[0].answer").value("Yes. We have a SOC 2 Type II report."))
            .andExpect(jsonPath("$[0].status").value("DRAFT"))
            .andExpect(jsonPath("$[0].answerType").value("YES"))
            .andExpect(jsonPath("$[0].confidence").value("HIGH"))
            .andExpect(jsonPath("$[0].answeredBy").value("AI"))
            .andExpect(jsonPath("$[0].citations[0].documentTitle").value("Vendor Policy"))
            .andExpect(jsonPath("$[0].citations[0].quote").value(SOC2_TEXT));

        byte[] file = mvc.perform(get("/api/questionnaires/{id}/export", ids[0])
                .header(HttpHeaders.AUTHORIZATION, bearer(token)))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsByteArray();
        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(file))) {
            assertThat(workbook.getSheet("Q").getRow(1).getCell(2).getStringCellValue())
                .isEqualTo("Yes. We have a SOC 2 Type II report.");
        }
    }

    @Test
    void expiredCertificationClaimForcesReview() throws Exception {
        String token = register("Expired Corp");
        uploadPolicy(token);
        putClaim(token, Map.of("held", true, "validUntil", LocalDate.now().minusMonths(6).toString(),
            "evidence", "Report Jan-Jun 2025"))
            .andExpect(jsonPath("$.valid").value(false));
        long[] ids = soc2Questionnaire(token);

        draft(token, ids)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.answerType").value("YES"))
            .andExpect(jsonPath("$.confidence").value("LOW"))
            .andExpect(jsonPath("$.status").value("NEEDS_REVIEW"))
            .andExpect(jsonPath("$.warnings[0]").value(org.hamcrest.Matchers.startsWith("SOC 2 evidence expired on")));

        mvc.perform(get("/api/questionnaires/{id}/questions", ids[0]).header(HttpHeaders.AUTHORIZATION, bearer(token)))
            .andExpect(jsonPath("$[0].status").value("NEEDS_REVIEW"))
            .andExpect(jsonPath("$[0].warnings[0]").value(org.hamcrest.Matchers.startsWith("SOC 2 evidence expired")));
    }

    @Test
    void missingClaimForcesReview() throws Exception {
        String token = register("No Claim Corp");
        uploadPolicy(token);
        long[] ids = soc2Questionnaire(token);

        draft(token, ids)
            .andExpect(jsonPath("$.status").value("NEEDS_REVIEW"))
            .andExpect(jsonPath("$.warnings[0]").value(org.hamcrest.Matchers.containsString("No SOC 2 claim on file")));
    }

    @Test
    void approvedAnswersCannotBeOverwrittenByTheAi() throws Exception {
        String token = register("Approve Corp");
        uploadPolicy(token);
        validSoc2Claim(token);
        long[] ids = soc2Questionnaire(token);
        draft(token, ids).andExpect(status().isOk());

        setStatus(token, ids, "APPROVED").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APPROVED"));
        draft(token, ids).andExpect(status().isConflict());

        setStatus(token, ids, "DRAFT").andExpect(status().isOk());
        draft(token, ids).andExpect(status().isOk());
    }

    @Test
    void humanEditsReplaceAiMetadataAndClearingRemovesCitations() throws Exception {
        String token = register("Human Corp");
        uploadPolicy(token);
        validSoc2Claim(token);
        long[] ids = soc2Questionnaire(token);
        draft(token, ids).andExpect(status().isOk());

        answer(token, ids, "Yes, see our trust page.")
            .andExpect(jsonPath("$.answeredBy").value("HUMAN"))
            .andExpect(jsonPath("$.confidence").value(org.hamcrest.Matchers.nullValue()))
            .andExpect(jsonPath("$.citations.length()").value(1));

        answer(token, ids, "")
            .andExpect(jsonPath("$.status").value("EMPTY"))
            .andExpect(jsonPath("$.citations.length()").value(0));
    }

    @Test
    void approvingAQuestionWithoutAnAnswerIsRejected() throws Exception {
        String token = register("Empty Approve Corp");
        long[] ids = soc2Questionnaire(token);

        setStatus(token, ids, "APPROVED").andExpect(status().isConflict());
        setStatus(token, ids, "EMPTY").andExpect(status().isConflict());
    }

    @Test
    void claimsAreManagedPerTenant() throws Exception {
        String owner = register("Claims Owner Corp");
        String other = register("Claims Other Corp");
        validSoc2Claim(owner);

        mvc.perform(get("/api/claims").header(HttpHeaders.AUTHORIZATION, bearer(owner)))
            .andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].framework").value("SOC2"))
            .andExpect(jsonPath("$[0].name").value("SOC 2"))
            .andExpect(jsonPath("$[0].valid").value(true));
        mvc.perform(get("/api/claims").header(HttpHeaders.AUTHORIZATION, bearer(other)))
            .andExpect(jsonPath("$.length()").value(0));

        // Khai lại thì cập nhật, không tạo bản ghi thứ hai
        putClaim(owner, Map.of("held", false)).andExpect(jsonPath("$.valid").value(false));
        mvc.perform(get("/api/claims").header(HttpHeaders.AUTHORIZATION, bearer(owner)))
            .andExpect(jsonPath("$.length()").value(1));

        mvc.perform(delete("/api/claims/SOC2").header(HttpHeaders.AUTHORIZATION, bearer(owner)))
            .andExpect(status().isNoContent());
        mvc.perform(put("/api/claims/NOT_A_FRAMEWORK").header(HttpHeaders.AUTHORIZATION, bearer(owner))
                .contentType(MediaType.APPLICATION_JSON).content("{\"held\":true}"))
            .andExpect(status().isBadRequest());
    }

    private void validSoc2Claim(String token) throws Exception {
        putClaim(token, Map.of("held", true, "validUntil", LocalDate.now().plusMonths(6).toString()))
            .andExpect(status().isOk());
    }

    private ResultActions putClaim(String token, Map<String, Object> body) throws Exception {
        return mvc.perform(put("/api/claims/SOC2").header(HttpHeaders.AUTHORIZATION, bearer(token))
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private void uploadPolicy(String token) throws Exception {
        mvc.perform(multipart("/api/documents")
                .file(new MockMultipartFile("file", "vendor.md", "text/markdown", "# Vendor".getBytes()))
                .header(HttpHeaders.AUTHORIZATION, bearer(token)))
            .andExpect(status().isCreated());
    }

    /** Bảng hỏi một câu: sheet "Q", câu hỏi ở B2, trả lời vào C2. Trả về {questionnaireId, questionId}. */
    private long[] soc2Questionnaire(String token) throws Exception {
        byte[] content;
        try (XSSFWorkbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = workbook.createSheet("Q");
            Row header = sheet.createRow(0);
            header.createCell(1).setCellValue("Question");
            header.createCell(2).setCellValue("Answer");
            sheet.createRow(1).createCell(1).setCellValue("Do you have a SOC 2 Type II report?");
            workbook.write(out);
            content = out.toByteArray();
        }
        String created = mvc.perform(multipart("/api/questionnaires/upload")
                .file(new MockMultipartFile("file", "soc2.xlsx", XLSX, content))
                .header(HttpHeaders.AUTHORIZATION, bearer(token)))
            .andExpect(status().isCreated())
            .andReturn().getResponse().getContentAsString();
        long id = json.readTree(created).get("id").asLong();
        var mapping = Map.of("sheetName", "Q", "questionColumn", "B", "answerColumn", "C", "startRow", 2);
        mvc.perform(put("/api/questionnaires/{id}/mapping", id).header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(mapping)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.questionCount").value(1));
        String questions = mvc.perform(get("/api/questionnaires/{id}/questions", id)
                .header(HttpHeaders.AUTHORIZATION, bearer(token)))
            .andReturn().getResponse().getContentAsString();
        return new long[] {id, json.readTree(questions).get(0).get("id").asLong()};
    }

    private ResultActions draft(String token, long[] ids) throws Exception {
        return mvc.perform(post("/api/questionnaires/{id}/questions/{qid}/draft", ids[0], ids[1])
            .header(HttpHeaders.AUTHORIZATION, bearer(token)));
    }

    private ResultActions setStatus(String token, long[] ids, String status) throws Exception {
        return mvc.perform(put("/api/questionnaires/{id}/questions/{qid}/status", ids[0], ids[1])
            .header(HttpHeaders.AUTHORIZATION, bearer(token))
            .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"" + status + "\"}"));
    }

    private ResultActions answer(String token, long[] ids, String text) throws Exception {
        return mvc.perform(put("/api/questionnaires/{id}/questions/{qid}/answer", ids[0], ids[1])
            .header(HttpHeaders.AUTHORIZATION, bearer(token))
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("answer", text))));
    }
}
