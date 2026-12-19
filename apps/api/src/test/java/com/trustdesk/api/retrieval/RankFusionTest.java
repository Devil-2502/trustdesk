package com.trustdesk.api.retrieval;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class RankFusionTest {

    @Test
    void itemsFoundByBothMethodsBeatItemsFoundByOne() {
        // 3 đứng thứ 2 ở cả hai danh sách; 1 và 5 chỉ đứng đầu một danh sách
        List<RankFusion.Fused> fused = RankFusion.fuse(List.of(List.of(1L, 3L, 4L), List.of(5L, 3L)), 60, 10);

        assertThat(fused.get(0).id()).isEqualTo(3L);
        assertThat(fused.get(0).score()).isEqualTo(2.0 / 62);
        assertThat(fused.get(0).rank(0)).isEqualTo(2);
        assertThat(fused.get(0).rank(1)).isEqualTo(2);
    }

    @Test
    void tiesAreBrokenByIdSoResultsAreStable() {
        List<RankFusion.Fused> fused = RankFusion.fuse(List.of(List.of(9L), List.of(2L)), 60, 10);

        assertThat(fused).extracting(RankFusion.Fused::id).containsExactly(2L, 9L);
        assertThat(fused.get(0).rank(0)).isZero();
    }

    @Test
    void limitAndEmptyListsAreHandled() {
        assertThat(RankFusion.fuse(List.of(List.of(1L, 2L, 3L), List.of()), 60, 2))
            .extracting(RankFusion.Fused::id).containsExactly(1L, 2L);
        assertThat(RankFusion.fuse(List.of(List.of(), List.of()), 60, 6)).isEmpty();
    }

    @Test
    void sanitizeRemovesFullTextOperators() {
        assertThat(RetrievalService.sanitize("+MFA -\"admin\" (TLS*) @1.2?")).isEqualTo("MFA admin TLS 1 2");
        assertThat(RetrievalService.sanitize("Mã hoá dữ liệu?")).isEqualTo("Mã hoá dữ liệu");
    }
}
