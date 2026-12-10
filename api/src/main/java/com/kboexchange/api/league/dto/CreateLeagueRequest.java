package com.kboexchange.api.league.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** POST /api/leagues 요청 본문. 이름은 앞뒤 공백을 떼고 2~20자(도메인이 다시 확인한다). */
public record CreateLeagueRequest(@NotBlank @Size(max = 40) String name) {
}
