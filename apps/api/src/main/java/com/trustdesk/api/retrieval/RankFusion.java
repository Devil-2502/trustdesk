package com.trustdesk.api.retrieval;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Reciprocal Rank Fusion: gộp nhiều danh sách xếp hạng thành một.
 *
 * Mỗi kết quả được cộng 1 / (k + hạng) từ mọi danh sách có nó. Chỉ dùng thứ hạng, không dùng điểm gốc,
 * nên gộp được điểm full-text (không giới hạn) với điểm cosine (-1..1) mà không cần chuẩn hoá.
 * k = 60 là giá trị trong bài báo gốc (Cormack et al., 2009) và được dùng rộng rãi.
 */
public final class RankFusion {

    public static final int DEFAULT_K = 60;

    private RankFusion() {
    }

    /** @param rankings mỗi danh sách là id đã xếp từ tốt nhất tới kém nhất */
    public static List<Fused> fuse(List<List<Long>> rankings, int k, int limit) {
        Map<Long, Fused> scores = new HashMap<>();
        for (int list = 0; list < rankings.size(); list++) {
            List<Long> ranking = rankings.get(list);
            for (int i = 0; i < ranking.size(); i++) {
                int rank = i + 1;
                Fused fused = scores.computeIfAbsent(ranking.get(i), id -> new Fused(id, rankings.size()));
                fused.score += 1.0 / (k + rank);
                fused.ranks[list] = rank;
            }
        }
        List<Fused> result = new ArrayList<>(scores.values());
        // Hoà điểm thì ưu tiên id nhỏ hơn, để kết quả luôn ổn định giữa các lần chạy
        result.sort(Comparator.comparingDouble((Fused f) -> -f.score).thenComparingLong(f -> f.id));
        return result.size() > limit ? result.subList(0, limit) : result;
    }

    public static final class Fused {
        private final long id;
        private double score;
        /** Hạng trong từng danh sách đầu vào (1 là tốt nhất), 0 nếu không xuất hiện. */
        private final int[] ranks;

        Fused(long id, int lists) {
            this.id = id;
            this.ranks = new int[lists];
        }

        public long id() {
            return id;
        }

        public double score() {
            return score;
        }

        public int rank(int list) {
            return ranks[list];
        }
    }
}
