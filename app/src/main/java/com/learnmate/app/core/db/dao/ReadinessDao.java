package com.learnmate.app.core.db.dao;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.learnmate.app.core.db.DbContract.ReadinessSnapshotsTable;
import com.learnmate.app.core.db.LearnMateDbHelper;
import com.learnmate.app.model.ReadinessSnapshot;

import java.util.ArrayList;
import java.util.List;

/**
 * Stores Study Readiness snapshots (0–100) so the app can show the latest score and its history.
 * subjectId == null means the overall (all subjects) readiness.
 */
public class ReadinessDao {
    private final LearnMateDbHelper dbHelper;

    public ReadinessDao(Context context) {
        this.dbHelper = LearnMateDbHelper.getInstance(context);
    }

    public long insertSnapshot(ReadinessSnapshot snapshot) {
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        ContentValues cv = new ContentValues();
        if (snapshot.getSubjectId() != null) {
            cv.put(ReadinessSnapshotsTable.COL_SUBJECT_ID, snapshot.getSubjectId());
        } else {
            cv.putNull(ReadinessSnapshotsTable.COL_SUBJECT_ID);
        }
        cv.put(ReadinessSnapshotsTable.COL_READINESS_SCORE, snapshot.getReadinessScore());
        cv.put(ReadinessSnapshotsTable.COL_NOTES, snapshot.getNotes());
        cv.put(ReadinessSnapshotsTable.COL_CALCULATED_AT,
                snapshot.getCalculatedAt() > 0 ? snapshot.getCalculatedAt() : System.currentTimeMillis());
        long id = db.insert(ReadinessSnapshotsTable.TABLE_NAME, null, cv);
        snapshot.setId(id);
        return id;
    }

    /** Most recent snapshot for a subject (or overall when subjectId is null), or null if none yet. */
    public ReadinessSnapshot getLatestSnapshot(Long subjectId) {
        List<ReadinessSnapshot> list = getHistory(subjectId, 1);
        return list.isEmpty() ? null : list.get(0);
    }

    /** Snapshots for a subject (or overall when subjectId is null), newest first. */
    public List<ReadinessSnapshot> getHistory(Long subjectId, int limit) {
        String selection;
        String[] args;
        if (subjectId != null) {
            selection = ReadinessSnapshotsTable.COL_SUBJECT_ID + " = ?";
            args = new String[]{String.valueOf(subjectId)};
        } else {
            selection = ReadinessSnapshotsTable.COL_SUBJECT_ID + " IS NULL";
            args = null;
        }

        List<ReadinessSnapshot> list = new ArrayList<>();
        SQLiteDatabase db = dbHelper.getReadableDatabase();
        try (Cursor c = db.query(
                ReadinessSnapshotsTable.TABLE_NAME,
                null,
                selection,
                args,
                null,
                null,
                ReadinessSnapshotsTable.COL_CALCULATED_AT + " DESC",
                String.valueOf(limit))) {
            while (c.moveToNext()) {
                list.add(fromCursor(c));
            }
        }
        return list;
    }

    public int deleteAll() {
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        return db.delete(ReadinessSnapshotsTable.TABLE_NAME, null, null);
    }

    private ReadinessSnapshot fromCursor(Cursor c) {
        ReadinessSnapshot r = new ReadinessSnapshot();
        r.setId(c.getLong(c.getColumnIndexOrThrow(ReadinessSnapshotsTable._ID)));
        int subjectIdx = c.getColumnIndexOrThrow(ReadinessSnapshotsTable.COL_SUBJECT_ID);
        r.setSubjectId(c.isNull(subjectIdx) ? null : c.getLong(subjectIdx));
        r.setReadinessScore(c.getDouble(c.getColumnIndexOrThrow(ReadinessSnapshotsTable.COL_READINESS_SCORE)));
        r.setNotes(c.getString(c.getColumnIndexOrThrow(ReadinessSnapshotsTable.COL_NOTES)));
        r.setCalculatedAt(c.getLong(c.getColumnIndexOrThrow(ReadinessSnapshotsTable.COL_CALCULATED_AT)));
        return r;
    }
}
