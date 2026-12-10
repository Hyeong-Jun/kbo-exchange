package com.kboexchange.domain.market.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * 구단. 테이블 tb_teams(논리 이름 teams)의 한 행. KBO 10개 구단이 Flyway V4 로 들어가 있고 코드가 만들지 않는다.
 */
@Entity
@Table(name = "tb_teams")
public class Team {

    @Id
    private Long id;

    /** 구단 코드(LG, OB, SSG, KT, SS, NC, LT, HH, KIA, WO). */
    @Column(name = "code", nullable = false, unique = true, length = 3)
    private String code;

    @Column(name = "name", nullable = false, length = 20)
    private String name;

    /** 화면에 짧게 쓰는 이름. */
    @Column(name = "short_name", nullable = false, length = 10)
    private String shortName;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    /** JPA 전용. */
    protected Team() {
    }

    public Long getId() {
        return id;
    }

    public String getCode() {
        return code;
    }

    public String getName() {
        return name;
    }

    public String getShortName() {
        return shortName;
    }

    public int getSortOrder() {
        return sortOrder;
    }
}
