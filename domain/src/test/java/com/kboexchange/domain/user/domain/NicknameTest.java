package com.kboexchange.domain.user.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 닉네임 규칙(docs/api/auth.md '닉네임 규칙'): 앞뒤 공백을 자른 뒤 {@code ^[가-힣A-Za-z0-9]{2,10}$}. 스프링·DB 없이 돈다.
 */
class NicknameTest {

    @ParameterizedTest(name = "[{index}] \"{0}\" → 받는다")
    @ValueSource(strings = {
            "야구",              // 2자(최소)
            "ab",
            "12",
            "가나다라마바사아자차",   // 10자(최대)
            "abcdefghij",
            "1234567890",
            "Lg2024",            // 영문·숫자 섞임
            "두산Bears1",          // 한글·영문·숫자 섞임
            "야구광"
    })
    @DisplayName("한글(완성형)·영문·숫자 2~10자는 받는다")
    void accepts(String raw) {
        assertThat(Nickname.of(raw).value()).isEqualTo(raw);
    }

    @ParameterizedTest(name = "[{index}] \"{0}\" → 거부")
    @ValueSource(strings = {
            "야",                 // 1자
            "a",
            "가나다라마바사아자차카",  // 11자
            "abcdefghijk",
            "야구 광",             // 가운데 공백
            "야구광!",             // 특수문자
            "야구_광",
            "야구-광",
            "a.b",
            "@야구",
            "야구⚾",              // 이모지(BMP 기호)
            "야구😀",              // 이모지(서로게이트 쌍)
            "ㅋㅋ",                // 자음만
            "ㅏㅏ",                // 모음만
            "야구ㅋ",              // 완성형과 자음 섞임
            "野球",                // 한자
            "Café",              // 영문 밖 라틴 문자
            "１２",                // 전각 숫자
            "   ",               // 공백만(자르면 0자)
            " 야 "                // 자르면 1자
    })
    @DisplayName("1자·11자, 가운데 공백, 특수문자, 이모지, 자음·모음만, 그 밖의 문자는 거부한다")
    void rejects(String raw) {
        assertThatThrownBy(() -> Nickname.of(raw)).isInstanceOf(InvalidNicknameException.class);
    }

    @ParameterizedTest(name = "[{index}] 값 없음 → 거부")
    @NullAndEmptySource
    @DisplayName("null 과 빈 문자열은 거부한다")
    void rejectsMissing(String raw) {
        assertThatThrownBy(() -> Nickname.of(raw)).isInstanceOf(InvalidNicknameException.class);
    }

    @Test
    @DisplayName("앞뒤 공백(탭·줄바꿈·전각 공백 포함)을 자른 뒤 길이를 센다")
    void strips() {
        assertThat(Nickname.of("  야구광  ").value()).isEqualTo("야구광");
        assertThat(Nickname.of("\t야구광\n").value()).isEqualTo("야구광");
        assertThat(Nickname.of("　야구광　").value()).as("전각 공백(한글 입력기)").isEqualTo("야구광");
        assertThat(Nickname.of("  가나다라마바사아자차  ").value()).as("자른 뒤 10자").isEqualTo("가나다라마바사아자차");
        assertThat(Nickname.of(" ab ").value()).as("자른 뒤 2자").isEqualTo("ab");
        assertThatThrownBy(() -> Nickname.of("  가나다라마바사아자차카  ")).as("자른 뒤 11자")
                .isInstanceOf(InvalidNicknameException.class);
    }

    @Test
    @DisplayName("자르기 전 값을 바로 넣으면 공백 때문에 거부한다(자르기는 of 가 한다)")
    void constructorDoesNotStrip() {
        assertThatThrownBy(() -> new Nickname(" 야구광 ")).isInstanceOf(InvalidNicknameException.class);
        assertThat(new Nickname("야구광")).isEqualTo(Nickname.of(" 야구광 "));
    }

    @Test
    @DisplayName("거부할 때 메시지에 사용자가 적은 값을 넣지 않는다")
    void exceptionMessageHasNoInput() {
        assertThatThrownBy(() -> Nickname.of("비밀값!"))
                .isInstanceOf(InvalidNicknameException.class)
                .hasMessageNotContaining("비밀값");
    }

    @Test
    @DisplayName("가입할 때 받은 닉네임을 저장하고, 바꾸면 새 값이 된다")
    void userKeepsNickname() {
        User user = User.signUp("test-kakao", Nickname.of(" 야구광 "), Instant.parse("2026-12-12T00:00:00Z"));
        assertThat(user.getNickname()).isEqualTo("야구광");

        user.changeNickname(Nickname.of("Tigers7"));
        assertThat(user.getNickname()).isEqualTo("Tigers7");

        assertThat(User.signUp("test-kakao-2", Instant.parse("2026-12-12T00:00:00Z")).getNickname())
                .as("규칙 전 계정과 같은 상태").isNull();
    }
}
