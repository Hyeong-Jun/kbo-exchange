package com.kboexchange.domain.league.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** 초대 코드 규칙(docs/api/league.md): 대문자·숫자 8자, 혼동 글자 0 O 1 I 없음. */
class InviteCodeGeneratorTest {

    private final InviteCodeGenerator generator = new InviteCodeGenerator();

    @Test
    @DisplayName("코드는 8자이고 0 O 1 I 를 쓰지 않으며 대문자·숫자만 쓴다")
    void codesUseOnlySafeAlphabet() {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 2000; i++) {
            String code = generator.next();
            assertThat(code).hasSize(LeagueInvite.CODE_LENGTH);
            assertThat(code).matches("[A-HJ-NP-Z2-9]{8}");
            assertThat(code).doesNotContain("0", "O", "1", "I");
            seen.add(code);
        }
        // 2000개 중 겹치는 코드가 거의 없어야 한다(32^8 가지).
        assertThat(seen.size()).isGreaterThan(1990);
    }

    @Test
    @DisplayName("코드 모양 검사: 소문자는 허용(대문자로 보고), 길이나 글자가 다르면 거절")
    void looksLikeCode() {
        assertThat(InviteCodeGenerator.looksLikeCode("A7K3PQ9D")).isTrue();
        assertThat(InviteCodeGenerator.looksLikeCode("a7k3pq9d")).isTrue();
        assertThat(InviteCodeGenerator.looksLikeCode("A7K3PQ9")).isFalse();
        assertThat(InviteCodeGenerator.looksLikeCode("A7K3PQ9D1")).isFalse();
        assertThat(InviteCodeGenerator.looksLikeCode("A7K3PQ0D")).isFalse();
        assertThat(InviteCodeGenerator.looksLikeCode("A7K3PQID")).isFalse();
        assertThat(InviteCodeGenerator.looksLikeCode("A7K3-Q9D")).isFalse();
        assertThat(InviteCodeGenerator.looksLikeCode(null)).isFalse();
    }
}
