package com.learnmate.app.core.db.dao;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.learnmate.app.core.db.DbContract.SubjectsTable;
import com.learnmate.app.core.db.DbContract.TopicPerformanceTable;
import com.learnmate.app.core.db.LearnMateDbHelper;
import com.learnmate.app.model.TopicPerformance;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Per-topic correct/total tallies used by the Weak Topics tracker and the readiness score.
 * Mastery = correct / total * 100. Topic names are matched case-insensitively per subject.
 */
public class TopicPerformanceDao {
    /** A topic is "weak" when mastery is below this (0–100)... */
    public static final double WEAK_MASTERY_THRESHOLD = 60.0;
    /** ...and at least this many questions on it have been answered. */
    public static final int WEAK_MIN_QUESTIONS = 2;

    private final LearnMateDbHelper dbHelper;

    private static final String BASE_SELECT =
            "SELECT t." + TopicPerformanceTable._ID + ", "
                    + "t." + TopicPerformanceTable.COL_SUBJECT_ID + ", "
                    + "s." + SubjectsTable.COL_NAME + " AS subject_name, "
                    + "t." + TopicPerformanceTable.COL_TOPIC_NAME + ", "
                    + "t." + TopicPerformanceTable.COL_CORRECT_COUNT + ", "
                    + "t." + TopicPerformanceTable.COL_TOTAL_COUNT + ", "
                    + "t." + TopicPerformanceTable.COL_MASTERY_SCORE + ", "
                    + "t." + TopicPerformanceTable.COL_UPDATED_AT + " "
                    + "FROM " + TopicPerformanceTable.TABLE_NAME + " t "
                    + "LEFT JOIN " + SubjectsTable.TABLE_NAME + " s "
                    + "ON t." + TopicPerformanceTable.COL_SUBJECT_ID + " = s." + SubjectsTable._ID + " ";

    public TopicPerformanceDao(Context context) {
        this.dbHelper = LearnMateDbHelper.getInstance(context);
    }

    /** Adds one topic's result from a finished quiz to the running tally. */
    public void recordResult(long subjectId, String topicName, int correct, int total) {
        recordResults(subjectId, Collections.singletonList(new TopicPerformance(topicName, correct, total)));
    }

    /**
     * Adds every topic's result from one finished quiz in a single transaction.
     * Each item only needs topicName, correctCount and totalCount set (use the 3-arg constructor).
     */
    public void recordResults(long subjectId, List<TopicPerformance> quizResults) {
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        long now = System.currentTimeMillis();
        db.beginTransaction();
        try {
            for (TopicPerformance result : quizResults) {
                if (result == null || result.getTotalCount() <= 0) continue;
                String topic = normalizeTopic(result.getTopicName());

                long existingId = -1L;
                int correct = 0;
                int total = 0;
                try (Cursor c = db.query(
                        TopicPerformanceTable.TABLE_NAME,
                        new String[]{TopicPerformanceTable._ID, TopicPerformanceTable.COL_CORRECT_COUNT, TopicPerformanceTable.COL_TOTAL_COUNT},
                        TopicPerformanceTable.COL_SUBJECT_ID + " = ? AND " + TopicPerformanceTable.COL_TOPIC_NAME + " = ? COLLATE NOCASE",
                        new String[]{String.valueOf(subjectId), topic},
                        null, null, null, "1")) {
                    if (c.moveToFirst()) {
                        existingId = c.getLong(0);
                        correct = c.getInt(1);
                        total = c.getInt(2);
                    }
                }

                correct += Math.max(0, Math.min(result.getCorrectCount(), result.getTotalCount()));
                total += result.getTotalCount();
                double mastery = total > 0 ? (correct * 100.0) / total : 0.0;

                ContentValues cv = new ContentValues();
                cv.put(TopicPerformanceTable.COL_CORRECT_COUNT, correct);
                cv.put(TopicPerformanceTable.COL_TOTAL_COUNT, total);
                cv.put(TopicPerformanceTable.COL_MASTERY_SCORE, mastery);
                cv.put(TopicPerformanceTable.COL_UPDATED_AT, now);

                if (existingId != -1L) {
                    db.update(TopicPerformanceTable.TABLE_NAME, cv,
                            TopicPerformanceTable._ID + " = ?", new String[]{String.valueOf(existingId)});
                } else {
                    cv.put(TopicPerformanceTable.COL_SUBJECT_ID, subjectId);
                    cv.put(TopicPerformanceTable.COL_TOPIC_NAME, topic);
                    db.insert(TopicPerformanceTable.TABLE_NAME, null, cv);
                }
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    /** All topics, weakest first. */
    public List<TopicPerformance> getAllTopics() {
        return queryTopics(BASE_SELECT + "ORDER BY t." + TopicPerformanceTable.COL_MASTERY_SCORE + " ASC", null);
    }

    /** Topics for one subject, weakest first. */
    public List<TopicPerformance> getTopicsBySubject(long subjectId) {
        return queryTopics(
                BASE_SELECT + "WHERE t." + TopicPerformanceTable.COL_SUBJECT_ID + " = ? "
                        + "ORDER BY t." + TopicPerformanceTable.COL_MASTERY_SCORE + " ASC",
                new String[]{String.valueOf(subjectId)}
        );
    }

    /** Weak topics using the app-wide thresholds above. subjectId null = all subjects. */
    public List<TopicPerformance> getWeakTopics(Long subjectId, int limit) {
        return getWeakTopics(subjectId, WEAK_MASTERY_THRESHOLD, WEAK_MIN_QUESTIONS, limit);
    }

    /**
     * Weak topics: mastery below {@code masteryThreshold} (0–100) with at least {@code minQuestions}
     * answered, so one unlucky question doesn't flag a topic. Weakest first.
     *
     * @param subjectId null for all subjects
     */
    public List<TopicPerformance> getWeakTopics(Long subjectId, double masteryThreshold, int minQuestions, int limit) {
        StringBuilder sql = new StringBuilder(BASE_SELECT)
                .append("WHERE t.").append(TopicPerformanceTable.COL_MASTERY_SCORE).append(" < ? ")
                .append("AND t.").append(TopicPerformanceTable.COL_TOTAL_COUNT).append(" >= ? ");
        List<String> args = new ArrayList<>();
        args.add(String.valueOf(masteryThreshold));
        args.add(String.valueOf(minQuestions));
        if (subjectId != null) {
            sql.append("AND t.").append(TopicPerformanceTable.COL_SUBJECT_ID).append(" = ? ");
            args.add(String.valueOf(subjectId));
        }
        sql.append("ORDER BY t.").append(TopicPerformanceTable.COL_MASTERY_SCORE).append(" ASC, ")
                .append("t.").append(TopicPerformanceTable.COL_TOTAL_COUNT).append(" DESC ")
                .append("LIMIT ?");
        args.add(String.valueOf(limit));
        return queryTopics(sql.toString(), args.toArray(new String[0]));
    }

    /**
     * Average mastery across topics (0–100), weighted by questions answered so topics with
     * more evidence count more. Pass null for all subjects. Returns 0 if no topics yet.
     */
    public double getAverageMastery(Long subjectId) {
        String sql = "SELECT SUM(" + TopicPerformanceTable.COL_CORRECT_COUNT + ") * 100.0 / SUM("
                + TopicPerformanceTable.COL_TOTAL_COUNT + ") FROM " + TopicPerformanceTable.TABLE_NAME;
        String[] args = null;
        if (subjectId != null) {
            sql += " WHERE " + TopicPerformanceTable.COL_SUBJECT_ID + " = ?";
            args = new String[]{String.valueOf(subjectId)};
        }
        SQLiteDatabase db = dbHelper.getReadableDatabase();
        try (Cursor c = db.rawQuery(sql, args)) {
            return (c.moveToFirst() && !c.isNull(0)) ? c.getDouble(0) : 0.0;
        }
    }

    public int getTopicCount() {
        SQLiteDatabase db = dbHelper.getReadableDatabase();
        try (Cursor c = db.rawQuery("SELECT COUNT(*) FROM " + TopicPerformanceTable.TABLE_NAME, null)) {
            return c.moveToFirst() ? c.getInt(0) : 0;
        }
    }

    public int deleteAllForSubject(long subjectId) {
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        return db.delete(TopicPerformanceTable.TABLE_NAME,
                TopicPerformanceTable.COL_SUBJECT_ID + " = ?", new String[]{String.valueOf(subjectId)});
    }

    private String normalizeTopic(String topic) {
        if (topic == null || topic.trim().isEmpty()) return "General";
        return topic.trim();
    }

    private List<TopicPerformance> queryTopics(String sql, String[] args) {
        List<TopicPerformance> list = new ArrayList<>();
        SQLiteDatabase db = dbHelper.getReadableDatabase();
        try (Cursor c = db.rawQuery(sql, args)) {
            while (c.moveToNext()) {
                TopicPerformance t = new TopicPerformance();
                t.setId(c.getLong(c.getColumnIndexOrThrow(TopicPerformanceTable._ID)));
                t.setSubjectId(c.getLong(c.getColumnIndexOrThrow(TopicPerformanceTable.COL_SUBJECT_ID)));
                t.setSubjectName(c.getString(c.getColumnIndexOrThrow("subject_name")));
                t.setTopicName(c.getString(c.getColumnIndexOrThrow(TopicPerformanceTable.COL_TOPIC_NAME)));
                t.setCorrectCount(c.getInt(c.getColumnIndexOrThrow(TopicPerformanceTable.COL_CORRECT_COUNT)));
                t.setTotalCount(c.getInt(c.getColumnIndexOrThrow(TopicPerformanceTable.COL_TOTAL_COUNT)));
                t.setMasteryScore(c.getDouble(c.getColumnIndexOrThrow(TopicPerformanceTable.COL_MASTERY_SCORE)));
                t.setUpdatedAt(c.getLong(c.getColumnIndexOrThrow(TopicPerformanceTable.COL_UPDATED_AT)));
                list.add(t);
            }
        }
        return list;
    }
}
