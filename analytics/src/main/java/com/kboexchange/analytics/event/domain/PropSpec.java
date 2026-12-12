package com.kboexchange.analytics.event.domain;

import tools.jackson.databind.JsonNode;

import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 이벤트 속성 하나의 규칙: 이름, 형식, 필수 여부, 최대 길이, 허용 값.
 *
 * @param name      속성 이름(snake_case)
 * @param type      형식
 * @param required  필수면 빠졌을 때 INVALID_PROPS
 * @param maxLength 문자열 최대 길이(넘으면 TOO_LONG). 문자열이 아니면 0
 * @param allowed   허용 값(비어 있으면 제한 없음). 문자열 형식에만 쓴다
 * @param pattern   허용 모양(없으면 null). 문자열 형식에만 쓴다
 * @param min       정수 최솟값
 * @param max       정수 최댓값
 */
public record PropSpec(String name, Type type, boolean required, int maxLength, Set<String> allowed,
                       Pattern pattern, long min, long max) {

    public enum Type {
        STRING, INTEGER, BOOLEAN
    }

    public static PropSpec oneOf(String name, boolean required, Set<String> values) {
        int maxLength = values.stream().mapToInt(String::length).max().orElse(0);
        return new PropSpec(name, Type.STRING, required, maxLength, Set.copyOf(values), null, 0, 0);
    }

    public static PropSpec string(String name, boolean required, int maxLength, String regex) {
        return new PropSpec(name, Type.STRING, required, maxLength, Set.of(),
                regex == null ? null : Pattern.compile(regex), 0, 0);
    }

    public static PropSpec integer(String name, boolean required, long min, long max) {
        return new PropSpec(name, Type.INTEGER, required, 0, Set.of(), null, min, max);
    }

    public static PropSpec bool(String name, boolean required) {
        return new PropSpec(name, Type.BOOLEAN, required, 0, Set.of(), null, 0, 0);
    }

    /** 값 하나를 검사한다. null 이 아닌 값만 넘긴다. 통과하면 빈 값. */
    public Optional<RejectReason> check(JsonNode value) {
        return switch (type) {
            case STRING -> checkString(value);
            case INTEGER -> value.isIntegralNumber() && value.canConvertToLong()
                    && value.longValue() >= min && value.longValue() <= max
                    ? Optional.empty() : Optional.of(RejectReason.INVALID_PROPS);
            case BOOLEAN -> value.isBoolean() ? Optional.empty() : Optional.of(RejectReason.INVALID_PROPS);
        };
    }

    private Optional<RejectReason> checkString(JsonNode value) {
        if (!value.isString()) {
            return Optional.of(RejectReason.INVALID_PROPS);
        }
        String text = value.stringValue();
        if (text.length() > maxLength) {
            return Optional.of(RejectReason.TOO_LONG);
        }
        if (!allowed.isEmpty() && !allowed.contains(text)) {
            return Optional.of(RejectReason.INVALID_PROPS);
        }
        if (pattern != null && !pattern.matcher(text).matches()) {
            return Optional.of(RejectReason.INVALID_PROPS);
        }
        return Optional.empty();
    }
}
