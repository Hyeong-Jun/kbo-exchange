package com.kboexchange.analytics.support;

import com.kboexchange.analytics.usage.domain.TrackUsage;
import org.springframework.stereotype.Component;

/** @TrackUsage 를 붙인 테스트 빈. 컨트롤러 대신 프록시 동작만 본다. */
@Component
public class TrackedProbe {

    public record Team(String code) {
    }

    public record Detail(Team team) {
    }

    @TrackUsage(value = "team_view", props = {
            @TrackUsage.Prop(name = "team_code", value = "#result.team().code()"),
            @TrackUsage.Prop(name = "from", value = "#from")})
    public Detail teamDetail(String code, String from) {
        return new Detail(new Team(code));
    }

    @TrackUsage(value = "league_view", props = @TrackUsage.Prop(name = "league_id", value = "#leagueId"))
    public String league(Long leagueId) {
        if (leagueId < 0) {
            throw new IllegalArgumentException("없는 리그");
        }
        return "ok";
    }

    /** 같은 클래스 안에서 부르면 프록시를 거치지 않아 기록되지 않는다. */
    public String leagueViaSelf(Long leagueId) {
        return league(leagueId);
    }
}
