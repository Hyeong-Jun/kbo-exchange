package com.kboexchange.batch.simulation;

import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

/**
 * 한 시즌의 경기 결과를 만든다. 구단 실력, 일정, 점수. 가정은 보고서 '가정' 절에 그대로 옮긴다.
 *
 * <ul>
 *   <li>구단 실력(평균 상대로 이길 확률): 평균 .500, 표준편차 .06 정규분포. 평균을 .500 에 맞추고 .300~.700 으로 자른다.</li>
 *   <li>경기 승률: log5. 홈 이점은 두지 않는다.</li>
 *   <li>무승부 {@value #DRAW_RATE}(실력과 무관).</li>
 *   <li>점수 차: 1점 28%, 2점 18%, 3점 14%, 4점 11%, 5점 8%, 6점 이상 21%(6~10점으로 나눔). 진 팀 점수는 0~5 균등.</li>
 *   <li>일정: 원형 라운드로빈 9라운드 × 16번 = 144일. 하루 5경기, 구단은 하루 1경기, 상대마다 16경기(홈 8·원정 8).
 *       사이클마다 라운드 순서를 섞는다.</li>
 * </ul>
 */
final class SeasonModel {

    static final int TEAMS = 10;
    static final int ROUNDS = TEAMS - 1;
    static final int CYCLES = 16;
    static final int DAYS = ROUNDS * CYCLES;
    static final int GAMES_PER_DAY = TEAMS / 2;
    static final double SKILL_MEAN = 0.5;
    static final double SKILL_SD = 0.06;
    static final double SKILL_MIN = 0.3;
    static final double SKILL_MAX = 0.7;
    static final double DRAW_RATE = 0.015;
    static final int[] MARGINS = {1, 2, 3, 4, 5, 6, 7, 8, 9, 10};
    static final double[] MARGIN_WEIGHTS = {0.28, 0.18, 0.14, 0.11, 0.08, 0.07, 0.05, 0.035, 0.025, 0.03};
    static final int MAX_LOSER_SCORE = 5;
    static final int MAX_DRAW_SCORE = 6;

    /** 경기 하나. 구단은 0~9 번호. */
    record Game(int home, int away, int homeScore, int awayScore) {
    }

    /**
     * 시즌 하나.
     *
     * @param skills     구단 실력(평균 상대 승률)
     * @param days       날마다 그날 경기(5개)
     * @param randomPick 무작위 한 구단 전략이 고른 구단. 배당률을 바꿔도 같은 구단을 쓰려고 시즌에 둔다
     */
    record Season(double[] skills, List<List<Game>> days, int randomPick) {

        int strongest() {
            int best = 0;
            for (int t = 1; t < skills.length; t++) {
                if (skills[t] > skills[best]) {
                    best = t;
                }
            }
            return best;
        }
    }

    private SeasonModel() {
    }

    static Season generate(SplittableRandom rng) {
        double[] skills = skills(rng);
        List<int[][]> rounds = rounds();
        List<List<Game>> days = new ArrayList<>(DAYS);
        for (int cycle = 0; cycle < CYCLES; cycle++) {
            List<int[][]> order = new ArrayList<>(rounds);
            shuffle(order, rng);
            boolean swap = cycle % 2 == 1; // 사이클마다 홈·원정을 바꿔 상대마다 홈 8·원정 8
            for (int[][] round : order) {
                List<Game> day = new ArrayList<>(GAMES_PER_DAY);
                for (int[] pair : round) {
                    int home = swap ? pair[1] : pair[0];
                    int away = swap ? pair[0] : pair[1];
                    day.add(play(home, away, skills, rng));
                }
                days.add(List.copyOf(day));
            }
        }
        int randomPick = rng.nextInt(TEAMS);
        return new Season(skills, List.copyOf(days), randomPick);
    }

    static double[] skills(SplittableRandom rng) {
        double[] skills = new double[TEAMS];
        double sum = 0;
        for (int t = 0; t < TEAMS; t++) {
            skills[t] = SKILL_MEAN + SKILL_SD * rng.nextGaussian();
            sum += skills[t];
        }
        double shift = SKILL_MEAN - sum / TEAMS;
        for (int t = 0; t < TEAMS; t++) {
            skills[t] = Math.clamp(skills[t] + shift, SKILL_MIN, SKILL_MAX);
        }
        return skills;
    }

    /** log5: 실력 a 인 구단이 실력 b 인 구단을 이길 확률. */
    static double log5(double a, double b) {
        double num = a * (1 - b);
        return num / (num + b * (1 - a));
    }

    /** 원형 방식 라운드로빈. 9라운드, 라운드마다 5쌍([홈, 원정])이고 모든 구단이 한 번씩 나온다. */
    static List<int[][]> rounds() {
        int[] ring = new int[TEAMS - 1];
        for (int i = 0; i < ring.length; i++) {
            ring[i] = i;
        }
        int fixed = TEAMS - 1;
        List<int[][]> rounds = new ArrayList<>(ROUNDS);
        for (int r = 0; r < ROUNDS; r++) {
            int[][] pairs = new int[GAMES_PER_DAY][];
            int first = ring[r % ring.length];
            pairs[0] = r % 2 == 0 ? new int[]{first, fixed} : new int[]{fixed, first};
            for (int i = 1; i < GAMES_PER_DAY; i++) {
                int a = ring[(r + i) % ring.length];
                int b = ring[(r + ring.length - i) % ring.length];
                pairs[i] = i % 2 == 0 ? new int[]{a, b} : new int[]{b, a};
            }
            rounds.add(pairs);
        }
        return rounds;
    }

    private static Game play(int home, int away, double[] skills, SplittableRandom rng) {
        if (rng.nextDouble() < DRAW_RATE) {
            int score = rng.nextInt(MAX_DRAW_SCORE + 1);
            return new Game(home, away, score, score);
        }
        boolean homeWins = rng.nextDouble() < log5(skills[home], skills[away]);
        int margin = margin(rng);
        int loser = rng.nextInt(MAX_LOSER_SCORE + 1);
        int winner = loser + margin;
        return homeWins ? new Game(home, away, winner, loser) : new Game(home, away, loser, winner);
    }

    static int margin(SplittableRandom rng) {
        double u = rng.nextDouble();
        double acc = 0;
        for (int i = 0; i < MARGINS.length; i++) {
            acc += MARGIN_WEIGHTS[i];
            if (u < acc) {
                return MARGINS[i];
            }
        }
        return MARGINS[MARGINS.length - 1];
    }

    private static <T> void shuffle(List<T> list, SplittableRandom rng) {
        for (int i = list.size() - 1; i > 0; i--) {
            int j = rng.nextInt(i + 1);
            T tmp = list.get(i);
            list.set(i, list.get(j));
            list.set(j, tmp);
        }
    }
}
