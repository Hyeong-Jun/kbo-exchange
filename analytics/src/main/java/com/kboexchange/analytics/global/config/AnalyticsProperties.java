package com.kboexchange.analytics.global.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * 분석 모듈 설정(app.analytics.*). 기본값은 docs/api/analytics.md 의 수치다.
 * 게임 규칙 수치(가격·배당)가 아니라 수집 운영값이라 설정 테이블이 아니라 여기 둔다.
 *
 * @param bufferCapacity          서버 사용 기록 메모리 큐 크기. 가득 차면 버리고 dropped 로 센다
 * @param flushInterval           큐와 수집 카운터를 DB 에 쓰는 간격
 * @param autoFlush               false 면 주기 저장을 돌리지 않는다(테스트가 flushNow 로 직접 부른다)
 * @param dedupWindow             같은 사용자의 같은 이벤트(이름 + 속성)를 한 번으로 세는 시간
 * @param maxBatchEvents          POST /api/events 한 번에 받는 최대 이벤트 수
 * @param maxBatchBytes           POST /api/events 본문 최대 크기(바이트)
 * @param lateAfter               받은 시각과 발생 시각 차이가 이보다 크면 late
 * @param ingestRequestsPerMinute POST /api/events 사용자당 1분 요청 한도
 * @param signupRequestsPerMinute POST /api/events/signup IP 당 1분 요청 한도
 * @param metricsCacheTtl         관리자 지표 캐시 시간
 * @param rawRetention            tb_event_raw 보관 기간(received_at 기준)
 * @param countRetentionYears     가입 전 이탈·수집 상태 개수 보관 연수
 * @param deleteChunkSize         원본을 지울 때 한 번에 지우는 행 수
 * @param summaryLockTime         일간 요약 잠금 시간(최장 실행 시간보다 길게)
 */
@ConfigurationProperties("app.analytics")
public record AnalyticsProperties(
        @DefaultValue("10000") int bufferCapacity,
        @DefaultValue("1s") Duration flushInterval,
        @DefaultValue("true") boolean autoFlush,
        @DefaultValue("10s") Duration dedupWindow,
        @DefaultValue("50") int maxBatchEvents,
        @DefaultValue("65536") int maxBatchBytes,
        @DefaultValue("3d") Duration lateAfter,
        @DefaultValue("30") int ingestRequestsPerMinute,
        @DefaultValue("10") int signupRequestsPerMinute,
        @DefaultValue("5m") Duration metricsCacheTtl,
        @DefaultValue("90d") Duration rawRetention,
        @DefaultValue("1") int countRetentionYears,
        @DefaultValue("1000") int deleteChunkSize,
        @DefaultValue("30m") Duration summaryLockTime) {
}
