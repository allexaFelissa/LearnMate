package com.learnmate.app.core.readiness;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;

public class ReadinessCalculatorTest {

    private static final double DELTA = 0.001;

    @Test
    public void noQuizzes_notEnoughData() {
        ReadinessCalculator.Input in = new ReadinessCalculator.Input();
        in.totalMaterials = 3;
        in.studySecondsLast7Days = 5000;

        ReadinessCalculator.Result r = ReadinessCalculator.calculate(in);

        assertFalse(r.hasEnoughData);
        assertEquals(0.0, r.score, DELTA);
    }

    @Test
    public void perfectEverything_scores100_ready() {
        ReadinessCalculator.Input in = new ReadinessCalculator.Input();
        in.recentQuizPercentages = Arrays.asList(100.0, 100.0);
        in.topicMastery = 100.0;
        in.quizzedMaterials = 2;
        in.totalMaterials = 2;
        in.studySecondsLast7Days = ReadinessCalculator.WEEKLY_STUDY_TARGET_SECONDS;

        ReadinessCalculator.Result r = ReadinessCalculator.calculate(in);

        assertTrue(r.hasEnoughData);
        assertEquals(100.0, r.score, DELTA);
        assertEquals(ReadinessCalculator.Level.READY, r.level);
    }

    @Test
    public void weightedFormula_matchesHandCalculation() {
        ReadinessCalculator.Input in = new ReadinessCalculator.Input();
        in.recentQuizPercentages = Arrays.asList(80.0, 60.0);       // quiz = 70
        in.topicMastery = 50.0;                                      // mastery = 50
        in.quizzedMaterials = 1;
        in.totalMaterials = 4;                                       // coverage = 25
        in.studySecondsLast7Days = ReadinessCalculator.WEEKLY_STUDY_TARGET_SECONDS / 2; // time = 50
        // progress = 0.5*25 + 0.5*50 = 37.5
        // score = 0.40*70 + 0.35*50 + 0.25*37.5 = 28 + 17.5 + 9.375 = 54.875

        ReadinessCalculator.Result r = ReadinessCalculator.calculate(in);

        assertEquals(70.0, r.quizScore, DELTA);
        assertEquals(37.5, r.progressScore, DELTA);
        assertEquals(54.875, r.score, DELTA);
        assertEquals(ReadinessCalculator.Level.GETTING_THERE, r.level);
    }

    @Test
    public void onlyMostRecentQuizzesCount() {
        ReadinessCalculator.Input in = new ReadinessCalculator.Input();
        // Newest first: five 100s, then an old 0 that should be ignored.
        in.recentQuizPercentages = Arrays.asList(100.0, 100.0, 100.0, 100.0, 100.0, 0.0);
        in.topicMastery = 100.0;

        ReadinessCalculator.Result r = ReadinessCalculator.calculate(in);

        assertEquals(100.0, r.quizScore, DELTA);
    }

    @Test
    public void studyTimeIsCappedAt100() {
        ReadinessCalculator.Input in = new ReadinessCalculator.Input();
        in.recentQuizPercentages = Arrays.asList(50.0);
        in.studySecondsLast7Days = ReadinessCalculator.WEEKLY_STUDY_TARGET_SECONDS * 10;

        ReadinessCalculator.Result r = ReadinessCalculator.calculate(in);

        assertEquals(100.0, r.studyTimeScore, DELTA);
    }

    @Test
    public void missingTopicData_fallsBackToQuizScore() {
        ReadinessCalculator.Input in = new ReadinessCalculator.Input();
        in.recentQuizPercentages = Arrays.asList(40.0);
        in.topicMastery = null;

        ReadinessCalculator.Result r = ReadinessCalculator.calculate(in);

        assertEquals(40.0, r.masteryScore, DELTA);
    }

    @Test
    public void levelThresholds() {
        assertEquals(ReadinessCalculator.Level.NOT_READY, ReadinessCalculator.Level.fromScore(39.9));
        assertEquals(ReadinessCalculator.Level.GETTING_THERE, ReadinessCalculator.Level.fromScore(40));
        assertEquals(ReadinessCalculator.Level.ALMOST_READY, ReadinessCalculator.Level.fromScore(60));
        assertEquals(ReadinessCalculator.Level.READY, ReadinessCalculator.Level.fromScore(80));
    }
}
