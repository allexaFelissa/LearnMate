package com.learnmate.app.core.readiness;

import java.util.ArrayList;
import java.util.List;

public final class ReadinessCalculator {
    private ReadinessCalculator() {}

    public static final double WEIGHT_QUIZ = 0.40;
    public static final double WEIGHT_MASTERY = 0.35;
    public static final double WEIGHT_PROGRESS = 0.25;

    public static final int RECENT_QUIZ_COUNT = 5;
    public static final long WEEKLY_STUDY_TARGET_SECONDS = 3 * 60 * 60;

    public enum Level {
        NOT_READY("Not ready yet"),
        GETTING_THERE("Getting there"),
        ALMOST_READY("Almost ready"),
        READY("Ready");

        private final String label;

        Level(String label) { this.label = label; }

        public String getLabel() { return label; }

        public static Level fromScore(double score) {
            if (score < 40) return NOT_READY;
            if (score < 60) return GETTING_THERE;
            if (score < 80) return ALMOST_READY;
            return READY;
        }
    }

    public static class Input {
        public List<Double> recentQuizPercentages = new ArrayList<>();
        public Double topicMastery;
        public int quizzedMaterials;
        public int totalMaterials;
        public long studySecondsLast7Days;
    }

    public static class Result {
        public boolean hasEnoughData;
        public double score;
        public double quizScore;
        public double masteryScore;
        public double progressScore;
        public double coverageScore;
        public double studyTimeScore;
        public Level level = Level.NOT_READY;
    }

    public static Result calculate(Input in) {
        Result r = new Result();
        int quizCount = Math.min(in.recentQuizPercentages.size(), RECENT_QUIZ_COUNT);
        if (quizCount == 0) {
            r.hasEnoughData = false;
            return r;
        }
        r.hasEnoughData = true;

        double sum = 0;
        for (int i = 0; i < quizCount; i++) sum += clamp(in.recentQuizPercentages.get(i));
        r.quizScore = sum / quizCount;

        r.masteryScore = in.topicMastery != null ? clamp(in.topicMastery) : r.quizScore;

        r.coverageScore = in.totalMaterials > 0
                ? clamp(in.quizzedMaterials * 100.0 / in.totalMaterials)
                : 0.0;
        r.studyTimeScore = clamp(in.studySecondsLast7Days * 100.0 / WEEKLY_STUDY_TARGET_SECONDS);
        r.progressScore = 0.5 * r.coverageScore + 0.5 * r.studyTimeScore;

        r.score = clamp(WEIGHT_QUIZ * r.quizScore
                + WEIGHT_MASTERY * r.masteryScore
                + WEIGHT_PROGRESS * r.progressScore);
        r.level = Level.fromScore(r.score);
        return r;
    }

    private static double clamp(double v) {
        return Math.max(0.0, Math.min(100.0, v));
    }
}
