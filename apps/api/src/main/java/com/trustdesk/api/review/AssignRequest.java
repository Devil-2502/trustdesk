package com.trustdesk.api.review;

/** @param userId null để bỏ giao; version như AnswerRequest để phát hiện thao tác chồng nhau */
public record AssignRequest(Long userId, Long version) {
}
