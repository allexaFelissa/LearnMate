package com.learnmate.app.core.db.dao;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.learnmate.app.core.db.DbContract.MaterialsTable;
import com.learnmate.app.core.db.DbContract.StudySessionsTable;
import com.learnmate.app.core.db.LearnMateDbHelper;
import com.learnmate.app.model.StudySession;

import java.util.ArrayList;
import java.util.List;

/**
 * Saves and reads study-timer sessions. Durations are in seconds.
 */
public class StudySessionDao {
    private final LearnMateDbHelper dbHelper;

    private static final String BASE_SELECT =
            "SELECT s." + StudySessionsTable._ID + ", "
                    + "s." + StudySessionsTable.COL_MATERIAL_ID + ", "
                    + "m." + MaterialsTable.COL_TITLE + " AS material_title, "
                    + "s." + StudySessionsTable.COL_SUBJECT_ID + ", "
                    + "s." + StudySessionsTable.COL_DURATION_SECONDS + ", "
                    + "s." + StudySessionsTable.COL_COMPLETED_AT + " "
                    + "FROM " + StudySessionsTable.TABLE_NAME + " s "
                    + "LEFT JOIN " + MaterialsTable.TABLE_NAME + " m "
                    + "ON s." + StudySessionsTable.COL_MATERIAL_ID + " = m." + MaterialsTable._ID + " ";

    public StudySessionDao(Context context) {
        this.dbHelper = LearnMateDbHelper.getInstance(context);
    }

    public long insertSession(StudySession session) {
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        ContentValues cv = new ContentValues();
        if (session.getMaterialId() != null) {
            cv.put(StudySessionsTable.COL_MATERIAL_ID, session.getMaterialId());
        } else {
            cv.putNull(StudySessionsTable.COL_MATERIAL_ID);
        }
        if (session.getSubjectId() != null) {
            cv.put(StudySessionsTable.COL_SUBJECT_ID, session.getSubjectId());
        } else {
            cv.putNull(StudySessionsTable.COL_SUBJECT_ID);
        }
        cv.put(StudySessionsTable.COL_DURATION_SECONDS, session.getDurationSeconds());
        cv.put(StudySessionsTable.COL_COMPLETED_AT,
                session.getCompletedAt() > 0 ? session.getCompletedAt() : System.currentTimeMillis());
        long id = db.insert(StudySessionsTable.TABLE_NAME, null, cv);
        session.setId(id);
        return id;
    }

    /** All sessions, newest first. */
    public List<StudySession> getAllSessions() {
        return querySessions(BASE_SELECT + "ORDER BY s." + StudySessionsTable.COL_COMPLETED_AT + " DESC", null);
    }

    public List<StudySession> getRecentSessions(int limit) {
        return querySessions(
                BASE_SELECT + "ORDER BY s." + StudySessionsTable.COL_COMPLETED_AT + " DESC LIMIT ?",
                new String[]{String.valueOf(limit)}
        );
    }

    public int getSessionCount() {
        SQLiteDatabase db = dbHelper.getReadableDatabase();
        try (Cursor c = db.rawQuery("SELECT COUNT(*) FROM " + StudySessionsTable.TABLE_NAME, null)) {
            return c.moveToFirst() ? c.getInt(0) : 0;
        }
    }

    /** Total seconds studied across all sessions. */
    public long getTotalStudySeconds() {
        return queryLong("SELECT SUM(" + StudySessionsTable.COL_DURATION_SECONDS + ") FROM "
                + StudySessionsTable.TABLE_NAME, null);
    }

    /** Total seconds studied since a timestamp (e.g. start of today or of this week), in epoch millis. */
    public long getTotalStudySecondsSince(long sinceMillis) {
        return queryLong(
                "SELECT SUM(" + StudySessionsTable.COL_DURATION_SECONDS + ") FROM " + StudySessionsTable.TABLE_NAME
                        + " WHERE " + StudySessionsTable.COL_COMPLETED_AT + " >= ?",
                new String[]{String.valueOf(sinceMillis)}
        );
    }

    /**
     * Total seconds studied since a timestamp (epoch millis; 0 = all time), optionally for one subject.
     *
     * @param subjectId null for all subjects
     */
    public long getTotalStudySeconds(Long subjectId, long sinceMillis) {
        String sql = "SELECT SUM(" + StudySessionsTable.COL_DURATION_SECONDS + ") FROM " + StudySessionsTable.TABLE_NAME
                + " WHERE " + StudySessionsTable.COL_COMPLETED_AT + " >= ?";
        if (subjectId != null) {
            sql += " AND " + StudySessionsTable.COL_SUBJECT_ID + " = ?";
            return queryLong(sql, new String[]{String.valueOf(sinceMillis), String.valueOf(subjectId)});
        }
        return queryLong(sql, new String[]{String.valueOf(sinceMillis)});
    }

    /** Total seconds studied for one subject. */
    public long getTotalStudySecondsForSubject(long subjectId) {
        return queryLong(
                "SELECT SUM(" + StudySessionsTable.COL_DURATION_SECONDS + ") FROM " + StudySessionsTable.TABLE_NAME
                        + " WHERE " + StudySessionsTable.COL_SUBJECT_ID + " = ?",
                new String[]{String.valueOf(subjectId)}
        );
    }

    /** Total seconds studied for one material. */
    public long getTotalStudySecondsForMaterial(long materialId) {
        return queryLong(
                "SELECT SUM(" + StudySessionsTable.COL_DURATION_SECONDS + ") FROM " + StudySessionsTable.TABLE_NAME
                        + " WHERE " + StudySessionsTable.COL_MATERIAL_ID + " = ?",
                new String[]{String.valueOf(materialId)}
        );
    }

    public int deleteSession(long sessionId) {
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        return db.delete(StudySessionsTable.TABLE_NAME, StudySessionsTable._ID + " = ?", new String[]{String.valueOf(sessionId)});
    }

    private long queryLong(String sql, String[] args) {
        SQLiteDatabase db = dbHelper.getReadableDatabase();
        try (Cursor c = db.rawQuery(sql, args)) {
            return (c.moveToFirst() && !c.isNull(0)) ? c.getLong(0) : 0L;
        }
    }

    private List<StudySession> querySessions(String sql, String[] args) {
        List<StudySession> list = new ArrayList<>();
        SQLiteDatabase db = dbHelper.getReadableDatabase();
        try (Cursor c = db.rawQuery(sql, args)) {
            while (c.moveToNext()) {
                StudySession s = new StudySession();
                s.setId(c.getLong(c.getColumnIndexOrThrow(StudySessionsTable._ID)));
                int materialIdx = c.getColumnIndexOrThrow(StudySessionsTable.COL_MATERIAL_ID);
                s.setMaterialId(c.isNull(materialIdx) ? null : c.getLong(materialIdx));
                s.setMaterialTitle(c.getString(c.getColumnIndexOrThrow("material_title")));
                int subjectIdx = c.getColumnIndexOrThrow(StudySessionsTable.COL_SUBJECT_ID);
                s.setSubjectId(c.isNull(subjectIdx) ? null : c.getLong(subjectIdx));
                s.setDurationSeconds(c.getLong(c.getColumnIndexOrThrow(StudySessionsTable.COL_DURATION_SECONDS)));
                s.setCompletedAt(c.getLong(c.getColumnIndexOrThrow(StudySessionsTable.COL_COMPLETED_AT)));
                list.add(s);
            }
        }
        return list;
    }
}
