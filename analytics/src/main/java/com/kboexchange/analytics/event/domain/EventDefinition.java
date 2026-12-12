package com.kboexchange.analytics.event.domain;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/**
 * 사전의 이벤트 하나. 모든 항목의 actor 는 user 다(시스템이 한 일은 업무 테이블에서 읽는다).
 *
 * @param name       이벤트 이름(대상_동작)
 * @param source     출처. 서버 이벤트는 브라우저가 보낼 수 없다
 * @param actor      누가 한 일인지. 활성 사용자는 actor = user 만 센다
 * @param props      속성 규칙
 * @param crossCheck 속성 사이의 규칙(예: menu_click 의 menu 에 따라 target 허용 값이 다름). 없으면 항상 통과
 */
public record EventDefinition(String name, EventSource source, String actor, List<PropSpec> props,
                              Function<ObjectNode, Optional<RejectReason>> crossCheck) {

    public static final String ACTOR_USER = "user";

    public EventDefinition {
        props = List.copyOf(props);
    }

    public Optional<PropSpec> prop(String propName) {
        return props.stream().filter(p -> p.name().equals(propName)).findFirst();
    }

    /** 검사 결과. 통과하면 reason 이 null 이고 props 는 사전에 있는 속성만 담는다. */
    public record PropsCheck(RejectReason reason, ObjectNode props) {
        public boolean ok() {
            return reason == null;
        }
    }

    /**
     * 브라우저가 보낸 속성을 엄격하게 검사한다. 사전에 없는 속성, 빠진 필수 속성, 형식·허용 값 오류면 거부한다.
     * null 값인 선택 속성은 없는 것으로 본다.
     */
    public PropsCheck checkStrict(JsonNode raw) {
        ObjectNode out = JsonNodeFactory.instance.objectNode();
        if (raw != null && !raw.isNull() && !raw.isMissingNode()) {
            if (!raw.isObject()) {
                return new PropsCheck(RejectReason.INVALID_FORMAT, null);
            }
            for (Map.Entry<String, JsonNode> e : raw.properties()) {
                if (prop(e.getKey()).isEmpty()) {
                    return new PropsCheck(RejectReason.INVALID_PROPS, null);
                }
            }
        }
        for (PropSpec spec : props) {
            JsonNode value = raw == null ? null : raw.get(spec.name());
            if (value == null || value.isNull()) {
                if (spec.required()) {
                    return new PropsCheck(RejectReason.INVALID_PROPS, null);
                }
                continue;
            }
            Optional<RejectReason> problem = spec.check(value);
            if (problem.isPresent()) {
                return new PropsCheck(problem.get(), null);
            }
            out.set(spec.name(), value);
        }
        Optional<RejectReason> cross = crossCheck.apply(out);
        return cross.map(r -> new PropsCheck(r, null)).orElseGet(() -> new PropsCheck(null, out));
    }

    /**
     * 서버(@TrackUsage)가 만든 속성을 검사한다. 틀린 선택 속성은 빼고(예: team_view 의 모르는 from),
     * 필수 속성이 없거나 틀리면 거부한다.
     */
    public PropsCheck checkLenient(Map<String, JsonNode> raw) {
        ObjectNode out = JsonNodeFactory.instance.objectNode();
        Map<String, JsonNode> values = new LinkedHashMap<>(raw);
        for (PropSpec spec : props) {
            JsonNode value = values.get(spec.name());
            boolean valid = value != null && !value.isNull() && spec.check(value).isEmpty();
            if (valid) {
                out.set(spec.name(), value);
            } else if (spec.required()) {
                return new PropsCheck(RejectReason.INVALID_PROPS, null);
            }
        }
        Optional<RejectReason> cross = crossCheck.apply(out);
        return cross.map(r -> new PropsCheck(r, null)).orElseGet(() -> new PropsCheck(null, out));
    }
}
