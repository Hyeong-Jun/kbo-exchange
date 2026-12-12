package com.kboexchange.analytics.usage.domain;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 서버 사용 기록(docs/api/analytics.md '@TrackUsage'). 조회 컨트롤러의 요청 진입 메서드에만 붙인다.
 *
 * <p>메서드가 예외 없이 끝나면 Aspect 가 이벤트를 메모리 버퍼에 넣고, 1초마다 묶어 tb_event_raw 에 저장한다.
 * 로그인하지 않았거나 사용 통계가 ON 이 아니면 건너뛴다. 같은 클래스 안에서 부르면 프록시를 거치지 않아 기록되지 않는다.
 * 이름과 속성 이름은 이벤트 사전의 서버 이벤트여야 하고, 앱이 시작할 때 검사한다.
 *
 * <pre>{@code
 * @TrackUsage(value = "team_view", props = {
 *         @TrackUsage.Prop(name = "team_code", value = "#result.team().code()"),
 *         @TrackUsage.Prop(name = "from", value = "#from")})
 * }</pre>
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface TrackUsage {

    /** 이벤트 이름(사전의 서버 이벤트). */
    String value();

    /** 속성. 값은 SpEL 이고 메서드 인자(#인자이름)와 반환값(#result)을 쓸 수 있다. 결과가 null 이면 속성을 뺀다. */
    Prop[] props() default {};

    @Target({})
    @Retention(RetentionPolicy.RUNTIME)
    @interface Prop {
        String name();

        String value();
    }
}
