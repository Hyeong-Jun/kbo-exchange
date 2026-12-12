package com.kboexchange.analytics.usage.service;

import com.kboexchange.analytics.event.domain.RejectReason;
import com.kboexchange.analytics.usage.domain.TrackUsage;
import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.annotation.AfterReturning;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.expression.MethodBasedEvaluationContext;
import org.springframework.core.DefaultParameterNameDiscoverer;
import org.springframework.core.ParameterNameDiscoverer;
import org.springframework.expression.Expression;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.stereotype.Component;

import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * {@link TrackUsage}를 붙인 메서드가 정상으로 끝난 뒤 서버 사용 기록을 버퍼에 넣는다. 예외면 넣지 않는다.
 * 응답 본문(DTO)을 바로 돌려주는 메서드에 붙인다. 정상 반환 = 2xx 이고, 오류는 예외로 나가 기록되지 않는다
 * (analytics 는 웹 계층을 모르므로 ResponseEntity 상태는 보지 않는다).
 * 기록은 보조라서 여기서 나는 어떤 오류도 응답에 번지지 않게 삼킨다(분석 실패가 조회를 막지 않는다).
 */
@Aspect
@Component
public class TrackUsageAspect {

    private static final Logger log = LoggerFactory.getLogger(TrackUsageAspect.class);

    private final UsageRecorder recorder;
    private final SpelExpressionParser parser = new SpelExpressionParser();
    private final ParameterNameDiscoverer parameterNames = new DefaultParameterNameDiscoverer();
    private final Map<String, Expression> expressions = new ConcurrentHashMap<>();

    public TrackUsageAspect(UsageRecorder recorder) {
        this.recorder = recorder;
    }

    @AfterReturning(pointcut = "@annotation(trackUsage)", returning = "result")
    public void afterReturning(JoinPoint joinPoint, TrackUsage trackUsage, Object result) {
        try {
            Map<String, Object> props = evaluate(joinPoint, trackUsage, result);
            if (props == null) {
                recorder.countRejected(RejectReason.INVALID_PROPS);
                return;
            }
            recorder.record(trackUsage.value(), props);
        } catch (RuntimeException e) {
            log.debug("서버 사용 기록을 남기지 못했다(응답은 그대로): event={}, 원인={}", trackUsage.value(), e.toString());
        }
    }

    /** 속성 SpEL 을 푼다. 식이 틀려 예외가 나면 null. */
    private Map<String, Object> evaluate(JoinPoint joinPoint, TrackUsage trackUsage, Object result) {
        Map<String, Object> props = new LinkedHashMap<>();
        if (trackUsage.props().length == 0) {
            return props;
        }
        Method method = ((MethodSignature) joinPoint.getSignature()).getMethod();
        MethodBasedEvaluationContext context =
                new MethodBasedEvaluationContext(null, method, joinPoint.getArgs(), parameterNames);
        context.setVariable("result", result);
        try {
            for (TrackUsage.Prop prop : trackUsage.props()) {
                Expression expression = expressions.computeIfAbsent(prop.value(), parser::parseExpression);
                props.put(prop.name(), expression.getValue(context));
            }
        } catch (RuntimeException e) {
            log.debug("@TrackUsage 속성 식을 풀지 못했다: {}", e.toString());
            return null;
        }
        return props;
    }
}
