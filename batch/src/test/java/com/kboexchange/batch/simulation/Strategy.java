package com.kboexchange.batch.simulation;

/** 시뮬레이터 전략. 모두 1,000,000P 로 시작하고 1주 단위, 수수료 없음, 그날 경기가 모두 정산된 뒤에만 거래한다. */
enum Strategy {

    CASH("현금만", "아무것도 사지 않는다", false),
    EQUAL_HOLD("10개 균등 보유", "개막 전에 10개 구단을 같은 금액(10주씩) 사서 끝까지 든다", false),
    BEST_ORACLE("가장 강한 구단 몰빵", "실력을 안다고 가정하고 실력이 가장 높은 구단을 100주 사서 끝까지 든다", false),
    RANDOM_ONE("무작위 한 구단 몰빵", "무작위로 고른 한 구단을 100주 사서 끝까지 든다", false),
    MOMENTUM_TOP3("최근 10경기 상위 3구단",
            "첫 7일은 10개 균등, 그 뒤 7일마다 최근 10경기 승률(무승부 0.5승) 상위 3구단으로 같은 금액씩 갈아탄다"
                    + "(동률이면 시즌 승률, 그다음 구단 번호)", false),
    EQUAL_HOLD_REINVEST("10개 균등 + 배당 재투자", "10개 균등 보유에 더해 7일마다 쌓인 배당으로 평가액이 가장 작은 구단부터 1주씩 산다",
            true);

    private final String label;
    private final String description;
    private final boolean reinvestsDividends;

    Strategy(String label, String description, boolean reinvestsDividends) {
        this.label = label;
        this.description = description;
        this.reinvestsDividends = reinvestsDividends;
    }

    String label() {
        return label;
    }

    String description() {
        return description;
    }

    /** 배당을 다시 사는 데 쓰는지. 아니면 배당은 따로 쌓아 두고 쓰지 않는다. */
    boolean reinvestsDividends() {
        return reinvestsDividends;
    }
}
