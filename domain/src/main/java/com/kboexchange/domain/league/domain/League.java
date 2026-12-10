package com.kboexchange.domain.league.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;

/**
 * 리그. 테이블 tb_leagues(논리 이름 leagues)의 한 행.
 * 친구끼리 2~20명이 들어와 리그 안에서만 자금과 순위를 나눈다.
 */
@Entity
@Table(name = "tb_leagues")
public class League {

    public static final int NAME_MIN_LENGTH = 2;
    public static final int NAME_MAX_LENGTH = 20;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 리그 이름. 앞뒤 공백을 뺀 2~20자. */
    @Column(name = "name", nullable = false, length = NAME_MAX_LENGTH)
    private String name;

    /** 리그장 사용자 ID. */
    @Column(name = "owner_user_id", nullable = false)
    private Long ownerUserId;

    /** 정원. 만들 때의 설정값을 복사해 둔다. 이 수에 닿으면 참여를 거절한다. */
    @Column(name = "max_members", nullable = false)
    private int maxMembers;

    /** 만든 시각(UTC). */
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /** JPA 전용. */
    protected League() {
    }

    private League(String name, Long ownerUserId, int maxMembers, Instant createdAt) {
        this.name = name;
        this.ownerUserId = Objects.requireNonNull(ownerUserId, "ownerUserId");
        this.maxMembers = maxMembers;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
    }

    /**
     * 리그를 만든다. 이름은 앞뒤 공백을 떼고 길이를 확인한다.
     *
     * @throws InvalidLeagueNameException 이름이 비었거나 2~20자가 아닐 때
     */
    public static League create(String rawName, Long ownerUserId, int maxMembers, Instant now) {
        String name = rawName == null ? "" : rawName.strip();
        if (name.length() < NAME_MIN_LENGTH || name.length() > NAME_MAX_LENGTH) {
            throw new InvalidLeagueNameException(name);
        }
        if (maxMembers < 2) {
            throw new IllegalArgumentException("리그 정원은 2명 이상이어야 합니다: " + maxMembers);
        }
        return new League(name, ownerUserId, maxMembers, now);
    }

    /** 현재 멤버 수가 정원에 닿았는지. */
    public boolean isFull(long memberCount) {
        return memberCount >= maxMembers;
    }

    /** 리그장을 넘긴다. 리그장이 탈퇴하면 가장 오래된 멤버가 받는다(MY-01 ④). */
    public void transferOwnershipTo(Long newOwnerUserId) {
        this.ownerUserId = Objects.requireNonNull(newOwnerUserId, "newOwnerUserId");
    }

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public Long getOwnerUserId() {
        return ownerUserId;
    }

    public int getMaxMembers() {
        return maxMembers;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
