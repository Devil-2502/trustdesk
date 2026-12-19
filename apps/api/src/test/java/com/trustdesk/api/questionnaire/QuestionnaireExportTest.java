package com.trustdesk.api.questionnaire;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayInputStream;
import java.util.Map;

import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;

import com.trustdesk.api.support.AbstractIntegrationTest;
import com.trustdesk.api.support.TestWorkbooks;

/** Luồng xuất file: sửa câu trả lời -> tải file gốc đã điền. */
class QuestionnaireExportTest extends AbstractIntegrationTest {

    private static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    @Test
    void answeredQuestionsAreWrittenIntoTheOriginalFile() throws Exception {
        String token = register("Export Corp");
        long id = uploadAndMap(token);
        long first = questionId(token, id, 0);

        answer(token, id, first, "Yes")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.answer").value("Yes"))
            .andExpect(jsonPath("$.status").value("DRAFT"));

        byte[] file = mvc.perform(get("/api/questionnaires/{id}/export", id)
                .header(HttpHeaders.AUTHORIZATION, bearer(token)))
            .andExpect(status().isOk())
            .andExpect(header().string(HttpHeaders.CONTENT_TYPE, XLSX))
            .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                org.hamcrest.Matchers.containsString("security-answered.xlsx")))
            .andReturn().getResponse().getContentAsByteArray();

        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(file))) {
            Sheet sheet = workbook.getSheet(TestWorkbooks.SHEET);
            assertThat(sheet.getRow(3).getCell(2).getStringCellValue()).isEqualTo("Yes");
            assertThat(sheet.getRow(4).getCell(2)).isNull();
            assertThat(sheet.getDataValidations()).hasSize(1);
        }
    }

    @Test
    void blankAnswerClearsTheQuestion() throws Exception {
        String token = register("Clear Corp");
        long id = uploadAndMap(token);
        long first = questionId(token, id, 0);

        answer(token, id, first, "Yes").andExpect(status().isOk());
        answer(token, id, first, "   ")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.answer").value(org.hamcrest.Matchers.nullValue()))
            .andExpect(jsonPath("$.status").value("EMPTY"));
    }

    @Test
    void cannotExportBeforeChoosingColumns() throws Exception {
        String token = register("Unmapped Corp");
        long id = upload(token);

        mvc.perform(get("/api/questionnaires/{id}/export", id).header(HttpHeaders.AUTHORIZATION, bearer(token)))
            .andExpect(status().isBadRequest());
    }

    @Test
    void otherTenantsCannotAnswerOrExport() throws Exception {
        String owner = register("Owner Export Corp");
        String other = register("Other Export Corp");
        long id = uploadAndMap(owner);
        long first = questionId(owner, id, 0);

        answer(other, id, first, "Hacked").andExpect(status().isNotFound());
        mvc.perform(get("/api/questionnaires/{id}/export", id).header(HttpHeaders.AUTHORIZATION, bearer(other)))
            .andExpect(status().isNotFound());

        // Câu hỏi không thuộc bảng hỏi trong URL cũng là 404
        long otherQuestionnaire = uploadAndMap(owner);
        answer(owner, otherQuestionnaire, first, "Wrong place").andExpect(status().isNotFound());
    }

    private long upload(String token) throws Exception {
        String response = mvc.perform(multipart("/api/questionnaires/upload")
                .file(new MockMultipartFile("file", "security.xlsx", XLSX, TestWorkbooks.securityQuestionnaire()))
                .header(HttpHeaders.AUTHORIZATION, bearer(token)))
            .andExpect(status().isCreated())
            .andReturn().getResponse().getContentAsString();
        return json.readTree(response).get("id").asLong();
    }

    private long uploadAndMap(String token) throws Exception {
        long id = upload(token);
        var body = Map.of("sheetName", TestWorkbooks.SHEET, "questionColumn", "B", "answerColumn", "C", "startRow", 3);
        mvc.perform(put("/api/questionnaires/{id}/mapping", id)
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body)))
            .andExpect(status().isOk());
        return id;
    }

    private long questionId(String token, long id, int index) throws Exception {
        String response = mvc.perform(get("/api/questionnaires/{id}/questions", id)
                .header(HttpHeaders.AUTHORIZATION, bearer(token)))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        return json.readTree(response).get(index).get("id").asLong();
    }

    private ResultActions answer(String token, long id, long questionId, String text) throws Exception {
        return mvc.perform(put("/api/questionnaires/{id}/questions/{questionId}/answer", id, questionId)
            .header(HttpHeaders.AUTHORIZATION, bearer(token))
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("answer", text))));
    }
}
