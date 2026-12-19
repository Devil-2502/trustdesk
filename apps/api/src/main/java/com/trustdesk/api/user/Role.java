package com.trustdesk.api.user;

/** Vai trò của một user trong một tenant. Phải khớp CHECK constraint trong V1__init_tenancy.sql. */
public enum Role {
    /** Toàn quyền, quản lý thành viên. */
    OWNER,
    /** Được giao câu hỏi để trả lời. */
    ANSWERER,
    /** Duyệt câu trả lời trước khi xuất file. */
    REVIEWER,
    /** Chỉ xem. */
    VIEWER
}
