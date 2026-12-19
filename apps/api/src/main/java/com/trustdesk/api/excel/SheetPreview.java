package com.trustdesk.api.excel;

import java.util.List;

/**
 * Vài dòng đầu của một sheet, để người dùng nhìn và chọn cột câu hỏi, cột trả lời.
 *
 * @param sheets  tên mọi sheet trong file
 * @param sheet   sheet đang xem
 * @param columns tên cột kiểu Excel: A, B, C...
 * @param rows    mỗi dòng gồm số dòng Excel (tính từ 1) và giá trị từng ô theo thứ tự columns
 */
public record SheetPreview(List<String> sheets, String sheet, List<String> columns, List<Row> rows) {

    public record Row(int rowNumber, List<String> cells) {
    }
}
