package com.kboexchange.analytics.event.domain;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * 이벤트 사전(docs/api/analytics.md '이벤트 사전'). 이름, 출처, actor, 속성 규칙을 이 한 곳에 둔다.
 * 수집은 여기 없는 이름·속성을 거부하고, 앱이 시작할 때 모든 @TrackUsage 이름이 여기 서버 이벤트인지 검사한다.
 * 사전을 바꾸면 docs/api/analytics.md 와 프런트 트래커를 같이 고친다.
 */
public final class EventDictionary {

    /**
     * 화면 이름(page_view 의 screen, 공통 screen 필드). 가입 전 화면(로그인, 약관 동의)은 기록하지 않는다(가입 전 이탈은
     * 개수 API 로만 센다). USR-03(/my/privacy)과 관리자 화면도 기록하지 않는다.
     */
    public static final Set<String> SCREENS = Set.of(
            "invite", "home", "market", "team_detail",
            "league", "leagues", "my", "my_activity", "season_card");

    public static final Set<String> TEAM_VIEW_FROM = Set.of("list", "ranking", "home");
    public static final Set<String> TAB_TARGETS = Set.of("home", "market", "league", "my");
    /** 마이 메뉴. nickname 은 닉네임 변경 메뉴(MY-01 ⑤)이고, 입력한 닉네임 값은 어디에도 남기지 않는다. */
    public static final Set<String> MY_MENU_TARGETS =
            Set.of("activity", "privacy", "league", "logout", "withdraw", "nickname");

    /** 구단 코드 모양(LG, SSG, KIA 등). 구단 목록은 tb_teams 가 정하므로 여기서는 모양만 본다. */
    private static final String TEAM_CODE_REGEX = "[A-Z]{2,3}";
    private static final String UUID_REGEX = "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}";
    private static final String SORT_KEY_REGEX = "[A-Za-z_]{1,30}";

    private static final Function<ObjectNode, Optional<RejectReason>> NO_CROSS_CHECK = p -> Optional.empty();

    private static final Map<String, EventDefinition> EVENTS = new LinkedHashMap<>();

    static {
        // ---- 서버(@TrackUsage, 응답이 2xx 일 때만) ----
        add(server("team_view",
                PropSpec.string("team_code", true, 3, TEAM_CODE_REGEX),
                PropSpec.oneOf("from", false, TEAM_VIEW_FROM)));
        add(server("ranking_view", PropSpec.oneOf("scope", true, Set.of("league"))));
        add(server("league_view", PropSpec.integer("league_id", true, 1, Long.MAX_VALUE)));
        add(server("my_activity_view"));

        // ---- 브라우저(POST /api/events) ----
        add(client("page_view", NO_CROSS_CHECK,
                PropSpec.oneOf("screen", true, SCREENS),
                PropSpec.oneOf("from_screen", false, SCREENS)));
        add(client("menu_click", EventDictionary::checkMenuTarget,
                PropSpec.oneOf("menu", true, Set.of("tab", "sort", "my_menu")),
                PropSpec.string("target", true, 30, null)));
        add(client("invite_share", NO_CROSS_CHECK,
                PropSpec.integer("league_id", true, 1, Long.MAX_VALUE),
                PropSpec.integer("invite_id", true, 1, Long.MAX_VALUE),
                PropSpec.oneOf("channel", true, Set.of("share_sheet", "copy"))));
        add(client("order_submit", NO_CROSS_CHECK,
                PropSpec.string("client_order_id", true, 36, UUID_REGEX),
                PropSpec.oneOf("side", true, Set.of("BUY", "SELL")),
                PropSpec.string("team_code", true, 3, TEAM_CODE_REGEX)));
        add(client("season_share", NO_CROSS_CHECK,
                PropSpec.oneOf("method", true, Set.of("share_sheet", "download")),
                PropSpec.integer("season", true, 2000, 2100),
                PropSpec.bool("mid_season", true)));
    }

    private EventDictionary() {
    }

    private static void add(EventDefinition definition) {
        EVENTS.put(definition.name(), definition);
    }

    private static EventDefinition server(String name, PropSpec... props) {
        return new EventDefinition(name, EventSource.SERVER, EventDefinition.ACTOR_USER, List.of(props), NO_CROSS_CHECK);
    }

    private static EventDefinition client(String name, Function<ObjectNode, Optional<RejectReason>> crossCheck,
                                          PropSpec... props) {
        return new EventDefinition(name, EventSource.CLIENT, EventDefinition.ACTOR_USER, List.of(props), crossCheck);
    }

    /** menu 가 tab·my_menu 면 target 은 정해진 값만, sort 면 정렬 키 모양만 받는다. */
    private static Optional<RejectReason> checkMenuTarget(ObjectNode props) {
        JsonNode menu = props.get("menu");
        JsonNode target = props.get("target");
        if (menu == null || target == null) {
            return Optional.of(RejectReason.INVALID_PROPS);
        }
        String t = target.stringValue();
        boolean ok = switch (menu.stringValue()) {
            case "tab" -> TAB_TARGETS.contains(t);
            case "my_menu" -> MY_MENU_TARGETS.contains(t);
            case "sort" -> t.matches(SORT_KEY_REGEX);
            default -> false;
        };
        return ok ? Optional.empty() : Optional.of(RejectReason.INVALID_PROPS);
    }

    public static Optional<EventDefinition> find(String name) {
        return Optional.ofNullable(name == null ? null : EVENTS.get(name));
    }

    /** 그 출처의 이벤트일 때만. 브라우저가 서버 이벤트 이름을 보내면 UNKNOWN_EVENT 로 거부하는 데 쓴다. */
    public static Optional<EventDefinition> find(String name, EventSource source) {
        return find(name).filter(d -> d.source() == source);
    }

    public static List<EventDefinition> all() {
        return List.copyOf(EVENTS.values());
    }
}
