package com.kboexchange.analytics.event.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.JsonNodeFactory;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 이벤트 사전(docs/api/analytics.md '이벤트 사전')의 속성 검사. */
class EventDictionaryTest {

    private static final ObjectMapper JSON = JsonMapper.builder().build();

    private static EventDefinition client(String name) {
        return EventDictionary.find(name, EventSource.CLIENT).orElseThrow();
    }

    private static RejectReason strict(String name, String propsJson) {
        return client(name).checkStrict(JSON.readTree(propsJson)).reason();
    }

    @Test
    @DisplayName("서버 이벤트와 클라이언트 이벤트는 출처가 다르면 찾지 못한다")
    void sourceMatters() {
        assertThat(EventDictionary.find("team_view", EventSource.SERVER)).isPresent();
        assertThat(EventDictionary.find("team_view", EventSource.CLIENT)).isEmpty();
        assertThat(EventDictionary.find("page_view", EventSource.SERVER)).isEmpty();
        assertThat(EventDictionary.find("push_open", EventSource.CLIENT)).isEmpty(); // 푸시는 뒤로 미뤘다
    }

    @Test
    @DisplayName("page_view: 화면 이름은 목록 안의 값, 없는 화면·모르는 속성은 INVALID_PROPS")
    void pageView() {
        assertThat(strict("page_view", "{\"screen\":\"home\"}")).isNull();
        assertThat(strict("page_view", "{\"screen\":\"market\",\"from_screen\":\"home\"}")).isNull();
        assertThat(strict("page_view", "{\"screen\":\"admin\"}")).isEqualTo(RejectReason.INVALID_PROPS);
        // 가입 전 화면(로그인, 약관 동의)은 기록하지 않는다
        assertThat(strict("page_view", "{\"screen\":\"login\"}")).isEqualTo(RejectReason.INVALID_PROPS);
        // 허용 값보다 길어 TOO_LONG 으로 걸린다(어느 쪽이든 거부)
        assertThat(strict("page_view", "{\"screen\":\"signup_consent\"}")).isEqualTo(RejectReason.TOO_LONG);
        assertThat(strict("page_view", "{}")).isEqualTo(RejectReason.INVALID_PROPS);
        assertThat(strict("page_view", "{\"screen\":\"home\",\"email\":\"x\"}")).isEqualTo(RejectReason.INVALID_PROPS);
    }

    @Test
    @DisplayName("menu_click: menu 마다 target 값이 정해져 있다")
    void menuClick() {
        assertThat(strict("menu_click", "{\"menu\":\"tab\",\"target\":\"market\"}")).isNull();
        assertThat(strict("menu_click", "{\"menu\":\"tab\",\"target\":\"activity\"}")).isEqualTo(RejectReason.INVALID_PROPS);
        assertThat(strict("menu_click", "{\"menu\":\"my_menu\",\"target\":\"withdraw\"}")).isNull();
        // 닉네임 변경 메뉴(MY-01 ⑤). 마이 메뉴에만 있고 탭에는 없다.
        assertThat(strict("menu_click", "{\"menu\":\"my_menu\",\"target\":\"nickname\"}")).isNull();
        assertThat(strict("menu_click", "{\"menu\":\"tab\",\"target\":\"nickname\"}")).isEqualTo(RejectReason.INVALID_PROPS);
        assertThat(strict("menu_click", "{\"menu\":\"my_menu\",\"target\":\"profile\"}")).isEqualTo(RejectReason.INVALID_PROPS);
        assertThat(strict("menu_click", "{\"menu\":\"sort\",\"target\":\"change_pct\"}")).isNull();
        assertThat(strict("menu_click", "{\"menu\":\"sort\",\"target\":\"a b\"}")).isEqualTo(RejectReason.INVALID_PROPS);
    }

    @Test
    @DisplayName("order_submit: client_order_id 는 UUID, side 는 BUY/SELL, 숫자 자리에 문자열이면 거절")
    void orderSubmitAndTypes() {
        assertThat(strict("order_submit",
                "{\"client_order_id\":\"0190a5f8-1c2d-7e3f-8a4b-5c6d7e8f9a0b\",\"side\":\"BUY\",\"team_code\":\"LG\"}")).isNull();
        assertThat(strict("order_submit",
                "{\"client_order_id\":\"x\",\"side\":\"BUY\",\"team_code\":\"LG\"}")).isEqualTo(RejectReason.INVALID_PROPS);
        assertThat(strict("season_share", "{\"method\":\"download\",\"season\":2031,\"mid_season\":false}")).isNull();
        assertThat(strict("season_share", "{\"method\":\"download\",\"season\":\"2031\",\"mid_season\":false}"))
                .isEqualTo(RejectReason.INVALID_PROPS);
    }

    @Test
    @DisplayName("서버 이벤트는 틀린 선택 속성만 빼고, 필수 속성이 틀리면 거절한다")
    void lenientForServer() {
        EventDefinition teamView = EventDictionary.find("team_view", EventSource.SERVER).orElseThrow();
        JsonNodeFactory f = JsonNodeFactory.instance;

        EventDefinition.PropsCheck ok = teamView.checkLenient(Map.<String, JsonNode>of(
                "team_code", f.stringNode("LG"), "from", f.stringNode("nope")));
        assertThat(ok.ok()).isTrue();
        assertThat(ok.props().toString()).isEqualTo("{\"team_code\":\"LG\"}");

        EventDefinition.PropsCheck bad = teamView.checkLenient(Map.<String, JsonNode>of("team_code", f.stringNode("lg")));
        assertThat(bad.reason()).isEqualTo(RejectReason.INVALID_PROPS);
    }
}
