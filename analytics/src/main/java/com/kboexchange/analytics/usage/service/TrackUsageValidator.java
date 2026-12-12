package com.kboexchange.analytics.usage.service;

import com.kboexchange.analytics.event.domain.EventDefinition;
import com.kboexchange.analytics.event.domain.EventDictionary;
import com.kboexchange.analytics.event.domain.EventSource;
import com.kboexchange.analytics.usage.domain.TrackUsage;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.BeanInitializationException;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.expression.ParseException;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.stereotype.Component;
import org.springframework.util.ReflectionUtils;

/**
 * 앱이 시작할 때 모든 {@link TrackUsage}의 이름이 사전의 서버 이벤트인지, 속성 이름이 그 이벤트의 속성인지,
 * 속성 식이 SpEL 로 읽히는지 검사한다. 틀리면 앱이 뜨지 않는다(docs/api/analytics.md '이벤트 사전').
 */
@Component
public class TrackUsageValidator implements BeanPostProcessor {

    private static final SpelExpressionParser PARSER = new SpelExpressionParser();

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) {
        Class<?> type = AopUtils.getTargetClass(bean);
        ReflectionUtils.doWithMethods(type, method -> {
            TrackUsage track = method.getAnnotation(TrackUsage.class);
            if (track != null) {
                validate(track, type.getName() + "#" + method.getName());
            }
        });
        return bean;
    }

    /** 하나를 검사한다. 틀리면 BeanInitializationException. */
    public static void validate(TrackUsage track, String where) {
        EventDefinition definition = EventDictionary.find(track.value(), EventSource.SERVER)
                .orElseThrow(() -> new BeanInitializationException(
                        "@TrackUsage(\"" + track.value() + "\")가 이벤트 사전의 서버 이벤트가 아니다: " + where));
        for (TrackUsage.Prop prop : track.props()) {
            if (definition.prop(prop.name()).isEmpty()) {
                throw new BeanInitializationException(
                        "@TrackUsage(\"" + track.value() + "\")의 속성 " + prop.name() + "이 사전에 없다: " + where);
            }
            try {
                PARSER.parseExpression(prop.value());
            } catch (ParseException e) {
                throw new BeanInitializationException(
                        "@TrackUsage(\"" + track.value() + "\")의 속성 식을 읽지 못했다(" + prop.value() + "): " + where, e);
            }
        }
    }
}
