package com.learnmate.app.core.db.dao;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.learnmate.app.core.db.DbContract.MaterialsTable;
import com.learnmate.app.core.db.DbContract.SubjectsTable;
import com.learnmate.app.core.db.DbContract.TopicPerformanceTable;
import com.learnmate.app.core.db.LearnMateDbHelper;
import com.learnmate.app.model.TopicPerformance;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class TopicPerformanceDao {
    public static final double WEAK_MASTERY_THRESHOLD = 60.0;
    public static final int WEAK_MIN_QUESTIONS = 2;

    private static final String COL_SUBJECT_ID = "subject_id";
    private static final String COL_SUBJECT_NAME = "subject_name";

    private static final String SUM_CORRECT = "SUM(t." + TopicPerformanceTable.COL_CORRECT_COUNT + ")";
    private static final String SUM_TOTAL = "SUM(t." + TopicPerformanceTable.COL_TOTAL_COUNT + ")";
    private static final String MASTERY = SUM_CORRECT + " * 100.0 / " + SUM_TOTAL;

    private static final String FROM_JOINED =
            "FROM " + TopicPerformanceTable.TABLE_NAME + " t "
                    + "JOIN " + MaterialsTable.TABLE_NAME + " m "
                    + "ON t." + TopicPerformanceTable.COL_MATERIAL_ID + " = m." + MaterialsTable._ID + " "
                    + "LEFT JOIN " + SubjectsTable.TABLE_NAME + " s "
                    + "ON m." + MaterialsTable.COL_SUBJECT_ID + " = s." + SubjectsTable._ID + " ";

    private static final String GROUP_BY_SUBJECT_TOPIC =
            "GROUP BY m." + MaterialsTable.COL_SUBJECT_ID + ", t." + TopicPerformanceTable.COL_TOPIC_NAME + " ";

    private static final String BASE_SELECT =
            "SELECT MIN(t." + TopicPerformanceTable._ID + ") AS " + TopicPerformanceTable._ID + ", "
                    + "m." + MaterialsTable.COL_SUBJECT_ID + " AS " + COL_SUBJECT_ID + ", "
                    + "s." + SubjectsTable.COL_NAME + " AS " + COL_SUBJECT_NAME + ", "
                    + "MIN(t." + TopicPerformanceTable.COL_TOPIC_NAME + ") AS " + TopicPerformanceTable.COL_TOPIC_NAME + ", "
                    + SUM_CORRECT + " AS " + TopicPerformanceTable.COL_CORRECT_COUNT + ", "
                    + SUM_TOTAL + " AS " + TopicPerformanceTable.COL_TOTAL_COUNT + ", "
                    + MASTERY + " AS " + TopicPerformanceTable.COL_MASTERY_SCORE + ", "
                    + "MAX(t." + TopicPerformanceTable.COL_UPDATED_AT + ") AS " + TopicPerformanceTable.COL_UPDATED_AT + " "
                    + FROM_JOINED;

    private final LearnMateDbHelper dbHelper;

    public TopicPerformanceDao(Context context) {
        this.dbHelper = LearnMateDbHelper.getInstance(context);
    }

    public void recordResult(long materialId, String topicName, int correct, int total) {
        recordResults(materialId, Collections.singletonList(new TopicPerformance(topicName, correct, total)));
    }

    public void recordResults(long materialId, List<TopicPerformance> quizResults) {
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
                        TopicPerformanceTable.COL_MATERIAL_ID + " = ? AND " + TopicPerformanceTable.COL_TOPIC_NAME + " = ?",
                        new String[]{String.valueOf(materialId), topic},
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
                    cv.put(TopicPerformanceTable.COL_MATERIAL_ID, materialId);
                    cv.put(TopicPerformanceTable.COL_TOPIC_NAME, topic);
                    db.insert(TopicPerformanceTable.TABLE_NAME, null, cv);
                }
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public List<TopicPerformance> getAllTopics() {
        return queryTopics(BASE_SELECT + GROUP_BY_SUBJECT_TOPIC
                + "ORDER BY " + TopicPerformanceTable.COL_MASTERY_SCORE + " ASC", null);
    }

    public List<TopicPerformance> getTopicsBySubject(long subjectId) {
        return queryTopics(
                BASE_SELECT + "WHERE m." + MaterialsTable.COL_SUBJECT_ID + " = ? "
                        + GROUP_BY_SUBJECT_TOPIC
                        + "ORDER BY " + TopicPerformanceTable.COL_MASTERY_SCORE + " ASC",
                new String[]{String.valueOf(subjectId)}
        );
    }

    public List<TopicPerformance> getWeakTopics(Long subjectId, int limit) {
        return getWeakTopics(subjectId, WEAK_MASTERY_THRESHOLD, WEAK_MIN_QUESTIONS, limit);
    }

    public List<TopicPerformance> getWeakTopics(Long subjectId, double masteryThreshold, int minQuestions, int limit) {
        StringBuilder sql = new StringBuilder(BASE_SELECT);
        List<String> args = new ArrayList<>();
        if (subjectId != null) {
            sql.append("WHERE m.").append(MaterialsTable.COL_SUBJECT_ID).append(" = ? ");
            args.add(String.valueOf(subjectId));
        }
        sql.append(GROUP_BY_SUBJECT_TOPIC)
                .append("HAVING ").append(MASTERY).append(" < ? ")
                .append("AND ").append(SUM_TOTAL).append(" >= ? ")
                .append("ORDER BY ").append(TopicPerformanceTable.COL_MASTERY_SCORE).append(" ASC, ")
                .append(TopicPerformanceTable.COL_TOTAL_COUNT).append(" DESC ")
                .append("LIMIT ?");
        args.add(String.valueOf(masteryThreshold));
        args.add(String.valueOf(minQuestions));
        args.add(String.valueOf(limit));
        return queryTopics(sql.toString(), args.toArray(new String[0]));
    }

    public double getAverageMastery(Long subjectId) {
        String sql = "SELECT " + MASTERY + " " + FROM_JOINED;
        String[] args = null;
        if (subjectId != null) {
            sql += "WHERE m." + MaterialsTable.COL_SUBJECT_ID + " = ?";
            args = new String[]{String.valueOf(subjectId)};
        }
        SQLiteDatabase db = dbHelper.getReadableDatabase();
        try (Cursor c = db.rawQuery(sql, args)) {
            return (c.moveToFirst() && !c.isNull(0)) ? c.getDouble(0) : 0.0;
        }
    }

    public int getTopicCount() {
        SQLiteDatabase db = dbHelper.getReadableDatabase();
        String sql = "SELECT COUNT(*) FROM (SELECT 1 " + FROM_JOINED + GROUP_BY_SUBJECT_TOPIC + ")";
        try (Cursor c = db.rawQuery(sql, null)) {
            return c.moveToFirst() ? c.getInt(0) : 0;
        }
    }

    public int deleteAllForSubject(long subjectId) {
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        return db.delete(TopicPerformanceTable.TABLE_NAME,
                TopicPerformanceTable.COL_MATERIAL_ID + " IN (SELECT " + MaterialsTable._ID
                        + " FROM " + MaterialsTable.TABLE_NAME
                        + " WHERE " + MaterialsTable.COL_SUBJECT_ID + " = ?)",
                new String[]{String.valueOf(subjectId)});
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
                t.setSubjectId(c.getLong(c.getColumnIndexOrThrow(COL_SUBJECT_ID)));
                t.setSubjectName(c.getString(c.getColumnIndexOrThrow(COL_SUBJECT_NAME)));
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
