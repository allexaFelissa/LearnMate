package com.learnmate.app.core.readiness;

import android.content.Context;

import com.learnmate.app.core.db.dao.MaterialDao;
import com.learnmate.app.core.db.dao.QuizAttemptDao;
import com.learnmate.app.core.db.dao.ReadinessDao;
import com.learnmate.app.core.db.dao.StudySessionDao;
import com.learnmate.app.core.db.dao.TopicPerformanceDao;
import com.learnmate.app.model.QuizAttempt;
import com.learnmate.app.model.ReadinessSnapshot;
import com.learnmate.app.model.TopicPerformance;

import java.util.List;
import java.util.Locale;

public class ReadinessService {

    private static final long SEVEN_DAYS_MS = 7L * 24 * 60 * 60 * 1000;
    private static final long ONE_DAY_MS = 24L * 60 * 60 * 1000;
    private static final int WEAK_TOPICS_LIMIT = 3;
    private static final int TREND_HISTORY_LIMIT = 30;

    public static class Report {
        public ReadinessCalculator.Result result;
        public List<TopicPerformance> weakTopics;
        public int quizzedMaterials;
        public int totalMaterials;
        public long studySecondsLast7Days;
        public ReadinessSnapshot previous;
        public boolean firstCheck;
    }

    private final QuizAttemptDao quizAttemptDao;
    private final TopicPerformanceDao topicPerformanceDao;
    private final StudySessionDao studySessionDao;
    private final MaterialDao materialDao;
    private final ReadinessDao readinessDao;

    public ReadinessService(Context context) {
        Context app = context.getApplicationContext();
        quizAttemptDao = new QuizAttemptDao(app);
        topicPerformanceDao = new TopicPerformanceDao(app);
        studySessionDao = new StudySessionDao(app);
        materialDao = new MaterialDao(app);
        readinessDao = new ReadinessDao(app);
    }

    public Report buildReport(Long subjectId) {
        List<QuizAttempt> attempts = subjectId == null
                ? quizAttemptDao.getRecentAttempts(ReadinessCalculator.RECENT_QUIZ_COUNT)
                : quizAttemptDao.getAttemptsBySubject(subjectId);

        ReadinessCalculator.Input in = new ReadinessCalculator.Input();
        for (int i = 0; i < attempts.size() && i < ReadinessCalculator.RECENT_QUIZ_COUNT; i++) {
            in.recentQuizPercentages.add(attempts.get(i).getPercentage());
        }
        boolean hasTopics = subjectId == null
                ? topicPerformanceDao.getTopicCount() > 0
                : !topicPerformanceDao.getTopicsBySubject(subjectId).isEmpty();
        in.topicMastery = hasTopics ? topicPerformanceDao.getAverageMastery(subjectId) : null;
        in.quizzedMaterials = quizAttemptDao.getQuizzedMaterialCount(subjectId);
        in.totalMaterials = materialDao.getMaterialCount(subjectId);
        in.studySecondsLast7Days = studySessionDao.getTotalStudySeconds(
                subjectId, System.currentTimeMillis() - SEVEN_DAYS_MS);

        Report report = new Report();
        report.result = ReadinessCalculator.calculate(in);
        report.weakTopics = topicPerformanceDao.getWeakTopics(subjectId, WEAK_TOPICS_LIMIT);
        report.quizzedMaterials = in.quizzedMaterials;
        report.totalMaterials = in.totalMaterials;
        report.studySecondsLast7Days = in.studySecondsLast7Days;
        return report;
    }

    public Report buildReportAndSaveSnapshot(Long subjectId) {
        Report report = buildReport(subjectId);
        if (!report.result.hasEnoughData) return report;

        double score = report.result.score;
        List<ReadinessSnapshot> history = readinessDao.getHistory(subjectId, TREND_HISTORY_LIMIT);
        report.firstCheck = history.isEmpty();
        for (ReadinessSnapshot s : history) {
            if (Math.abs(s.getReadinessScore() - score) >= 1.0) {
                report.previous = s;
                break;
            }
        }

        ReadinessSnapshot latest = history.isEmpty() ? null : history.get(0);
        boolean changed = latest == null || Math.abs(latest.getReadinessScore() - score) >= 1.0;
        boolean stale = latest != null && System.currentTimeMillis() - latest.getCalculatedAt() > ONE_DAY_MS;
        if (changed || stale) {
            ReadinessCalculator.Result r = report.result;
            String notes = String.format(Locale.US, "%s | quiz=%.0f mastery=%.0f progress=%.0f",
                    r.level.getLabel(), r.quizScore, r.masteryScore, r.progressScore);
            readinessDao.insertSnapshot(new ReadinessSnapshot(subjectId, score, notes));
        }
        return report;
    }
}
