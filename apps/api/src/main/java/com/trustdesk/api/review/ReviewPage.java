package com.trustdesk.api.review;

import java.util.List;

public record ReviewPage(List<ReviewItem> items, long total, int page, int size) {
}
