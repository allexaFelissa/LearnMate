package com.learnmate.app.core.db.dao;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.learnmate.app.core.db.DbContract.MaterialsTable;
import com.learnmate.app.core.db.DbContract.QuizAttemptsTable;
import com.learnmate.app.core.db.LearnMateDbHelper;
import com.learnmate.app.model.QuizAttempt;

import java.util.ArrayList;
import java.util.List;

/**
 * Saves and reads quiz attempts. Percentages are on a 0–100 scale.
 * Subject filters go through materials.subject_id because quiz_attempts only stores material_id.
 */
public class QuizAttemptDao {
    private final LearnMateDbHelper dbHelper;

    private static final String BASE_SELECT =
            "SELECT q." + QuizAttemptsTable._ID + ", "
                    + "q." + QuizAttemptsTable.COL_MATERIAL_ID + ", "
                    + "m." + MaterialsTable.COL_TITLE + " AS material_title, "
                    + "m." + MaterialsTable.COL_SUBJECT_ID + " AS subject_id, "
                    + "q." + QuizAttemptsTable.COL_SCORE + ", "
                    + "q." + QuizAttemptsTable.COL_TOTAL_QUESTIONS + ", "
                    + "q." + QuizAttemptsTable.COL_PERCENTAGE + ", "
                    + "q." + QuizAttemptsTable.COL_TAKEN_AT + " "
                    + "FROM " + QuizAttemptsTable.TABLE_NAME + " q "
                    + "LEFT JOIN " + MaterialsTable.TABLE_NAME + " m "
                    + "ON q." + QuizAttemptsTable.COL_MATERIAL_ID + " = m." + MaterialsTable._ID + " ";

    public QuizAttemptDao(Context context) {
        this.dbHelper = LearnMateDbHelper.getInstance(context);
    }

    public long insertAttempt(QuizAttempt attempt) {
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put(QuizAttemptsTable.COL_MATERIAL_ID, attempt.getMaterialId());
        cv.put(QuizAttemptsTable.COL_SCORE, attempt.getScore());
        cv.put(QuizAttemptsTable.COL_TOTAL_QUESTIONS, attempt.getTotalQuestions());
        cv.put(QuizAttemptsTable.COL_PERCENTAGE, attempt.getPercentage());
        cv.put(QuizAttemptsTable.COL_TAKEN_AT, attempt.getTakenAt() > 0 ? attempt.getTakenAt() : System.currentTimeMillis());
        long id = db.insert(QuizAttemptsTable.TABLE_NAME, null, cv);
        attempt.setId(id);
        return id;
    }

    /** All attempts, newest first. */
    public List<QuizAttempt> getAllAttempts() {
        return queryAttempts(BASE_SELECT + "ORDER BY q." + QuizAttemptsTable.COL_TAKEN_AT + " DESC", null);
    }

    public List<QuizAttempt> getRecentAttempts(int limit) {
        return queryAttempts(
                BASE_SELECT + "ORDER BY q." + QuizAttemptsTable.COL_TAKEN_AT + " DESC LIMIT ?",
                new String[]{String.valueOf(limit)}
        );
    }

    public List<QuizAttempt> getAttemptsByMaterial(long materialId) {
        return queryAttempts(
                BASE_SELECT + "WHERE q." + QuizAttemptsTable.COL_MATERIAL_ID + " = ? "
                        + "ORDER BY q." + QuizAttemptsTable.COL_TAKEN_AT + " DESC",
                new String[]{String.valueOf(materialId)}
        );
    }

    public List<QuizAttempt> getAttemptsBySubject(long subjectId) {
        return queryAttempts(
                BASE_SELECT + "WHERE m." + MaterialsTable.COL_SUBJECT_ID + " = ? "
                        + "ORDER BY q." + QuizAttemptsTable.COL_TAKEN_AT + " DESC",
                new String[]{String.valueOf(subjectId)}
        );
    }

    public int getAttemptCount() {
        SQLiteDatabase db = dbHelper.getReadableDatabase();
        try (Cursor c = db.rawQuery("SELECT COUNT(*) FROM " + QuizAttemptsTable.TABLE_NAME, null)) {
            return c.moveToFirst() ? c.getInt(0) : 0;
        }
    }

    /**
     * Average quiz percentage (0–100). Pass null for all subjects.
     * Returns 0 when there are no attempts yet.
     */
    public double getAveragePercentage(Long subjectId) {
        String sql = "SELECT AVG(q." + QuizAttemptsTable.COL_PERCENTAGE + ") "
                + "FROM " + QuizAttemptsTable.TABLE_NAME + " q "
                + "LEFT JOIN " + MaterialsTable.TABLE_NAME + " m "
                + "ON q." + QuizAttemptsTable.COL_MATERIAL_ID + " = m." + MaterialsTable._ID;
        String[] args = null;
        if (subjectId != null) {
            sql += " WHERE m." + MaterialsTable.COL_SUBJECT_ID + " = ?";
            args = new String[]{String.valueOf(subjectId)};
        }
        return queryDouble(sql, args);
    }

    /** Best percentage ever reached on a material (0–100), or 0 if never quizzed. */
    public double getBestPercentageForMaterial(long materialId) {
        return queryDouble(
                "SELECT MAX(" + QuizAttemptsTable.COL_PERCENTAGE + ") FROM " + QuizAttemptsTable.TABLE_NAME
                        + " WHERE " + QuizAttemptsTable.COL_MATERIAL_ID + " = ?",
                new String[]{String.valueOf(materialId)}
        );
    }

    /**
     * Number of distinct materials that have at least one quiz attempt. Pass null for all subjects.
     * Useful for the "study progress" part of the readiness score.
     */
    public int getQuizzedMaterialCount(Long subjectId) {
        String sql = "SELECT COUNT(DISTINCT q." + QuizAttemptsTable.COL_MATERIAL_ID + ") "
                + "FROM " + QuizAttemptsTable.TABLE_NAME + " q "
                + "LEFT JOIN " + MaterialsTable.TABLE_NAME + " m "
                + "ON q." + QuizAttemptsTable.COL_MATERIAL_ID + " = m." + MaterialsTable._ID;
        String[] args = null;
        if (subjectId != null) {
            sql += " WHERE m." + MaterialsTable.COL_SUBJECT_ID + " = ?";
            args = new String[]{String.valueOf(subjectId)};
        }
        SQLiteDatabase db = dbHelper.getReadableDatabase();
        try (Cursor c = db.rawQuery(sql, args)) {
            return c.moveToFirst() ? c.getInt(0) : 0;
        }
    }

    public int deleteAttempt(long attemptId) {
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        return db.delete(QuizAttemptsTable.TABLE_NAME, QuizAttemptsTable._ID + " = ?", new String[]{String.valueOf(attemptId)});
    }

    private double queryDouble(String sql, String[] args) {
        SQLiteDatabase db = dbHelper.getReadableDatabase();
        try (Cursor c = db.rawQuery(sql, args)) {
            return (c.moveToFirst() && !c.isNull(0)) ? c.getDouble(0) : 0.0;
        }
    }

    private List<QuizAttempt> queryAttempts(String sql, String[] args) {
        List<QuizAttempt> list = new ArrayList<>();
        SQLiteDatabase db = dbHelper.getReadableDatabase();
        try (Cursor c = db.rawQuery(sql, args)) {
            while (c.moveToNext()) {
                QuizAttempt a = new QuizAttempt();
                a.setId(c.getLong(c.getColumnIndexOrThrow(QuizAttemptsTable._ID)));
                a.setMaterialId(c.getLong(c.getColumnIndexOrThrow(QuizAttemptsTable.COL_MATERIAL_ID)));
                a.setMaterialTitle(c.getString(c.getColumnIndexOrThrow("material_title")));
                int subjectIdx = c.getColumnIndexOrThrow("subject_id");
                a.setSubjectId(c.isNull(subjectIdx) ? 0 : c.getLong(subjectIdx));
                a.setScore(c.getInt(c.getColumnIndexOrThrow(QuizAttemptsTable.COL_SCORE)));
                a.setTotalQuestions(c.getInt(c.getColumnIndexOrThrow(QuizAttemptsTable.COL_TOTAL_QUESTIONS)));
                a.setPercentage(c.getDouble(c.getColumnIndexOrThrow(QuizAttemptsTable.COL_PERCENTAGE)));
                a.setTakenAt(c.getLong(c.getColumnIndexOrThrow(QuizAttemptsTable.COL_TAKEN_AT)));
                list.add(a);
            }
        }
        return list;
    }
}
