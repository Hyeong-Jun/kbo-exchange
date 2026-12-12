package com.kboexchange.analytics.event.repository;

import com.kboexchange.analytics.event.domain.EventSource;
import com.kboexchange.analytics.event.domain.RejectReason;
import com.kboexchange.analytics.event.dto.IngestDailyRow;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDate;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** tb_analytics_ingest_daily(수집 상태 일간 개수) 접근. 개수만 있고 사람을 가리키는 값은 없다. */
@Repository
public class IngestDailyRepository {

    private static final TypeReference<TreeMap<String, Long>> REJECTED_TYPE = new TypeReference<>() {
    };

    private final JdbcClient jdbc;
    private final ObjectMapper objectMapper;

    public IngestDailyRepository(JdbcClient jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    /**
     * 그날·출처 행에 개수를 더한다. 거부 이유별 개수는 JSON 안의 같은 키에 더한다.
     * 키는 {@link RejectReason} 상수 이름이라 SQL 에 그대로 넣어도 안전하다.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void add(LocalDate kstDay, EventSource source, long received, long late, long dropped,
                    Map<RejectReason, Long> rejected) {
        Map<String, Long> initial = new TreeMap<>();
        StringBuilder merge = new StringBuilder("rejected");
        EnumMap<RejectReason, Long> nonZero = new EnumMap<>(RejectReason.class);
        rejected.forEach((reason, count) -> {
            if (count != null && count > 0) {
                nonZero.put(reason, count);
            }
        });
        for (Map.Entry<RejectReason, Long> e : nonZero.entrySet()) {
            String key = e.getKey().name();
            initial.put(key, e.getValue());
            merge.insert(0, "JSON_SET(")
                    .append(", '$.").append(key).append("', CAST(COALESCE(JSON_VALUE(rejected, '$.").append(key)
                    .append("'), 0) AS SIGNED) + ").append(e.getValue()).append(')');
        }
        jdbc.sql("""
                        INSERT INTO tb_analytics_ingest_daily (kst_day, source, received, rejected, late, dropped)
                        VALUES (:kstDay, :source, :received, :rejected, :late, :dropped)
                        ON DUPLICATE KEY UPDATE received = received + VALUES(received),
                                                late = late + VALUES(late),
                                                dropped = dropped + VALUES(dropped),
                                                rejected = %s
                        """.formatted(merge))
                .param("kstDay", kstDay)
                .param("source", source.code())
                .param("received", received)
                .param("rejected", objectMapper.writeValueAsString(initial))
                .param("late", late)
                .param("dropped", dropped)
                .update();
    }

    public List<IngestDailyRow> findByDay(LocalDate kstDay) {
        return jdbc.sql("SELECT kst_day, source, received, rejected, late, dropped FROM tb_analytics_ingest_daily WHERE kst_day = :kstDay")
                .param("kstDay", kstDay)
                .query((rs, n) -> new IngestDailyRow(
                        rs.getObject("kst_day", LocalDate.class),
                        EventSource.fromCode(rs.getString("source")),
                        rs.getLong("received"),
                        objectMapper.readValue(rs.getString("rejected"), REJECTED_TYPE),
                        rs.getLong("late"),
                        rs.getLong("dropped")))
                .list();
    }

    /** 보관 기간(1년)이 지난 개수를 지운다. */
    public int deleteBefore(LocalDate kstDay) {
        return jdbc.sql("DELETE FROM tb_analytics_ingest_daily WHERE kst_day < :kstDay").param("kstDay", kstDay).update();
    }
}
