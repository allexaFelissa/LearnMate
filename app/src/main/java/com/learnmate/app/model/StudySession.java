package com.learnmate.app.model;

/**
 * One completed study-timer session. Material and subject are optional (null = general study).
 */
public class StudySession {
    private long id;
    private Long materialId;
    private String materialTitle; // Populated via JOIN for display convenience
    private Long subjectId;
    private long durationSeconds;
    private long completedAt;

    public StudySession() {}

    public StudySession(Long materialId, Long subjectId, long durationSeconds) {
        this.materialId = materialId;
        this.subjectId = subjectId;
        this.durationSeconds = durationSeconds;
        this.completedAt = System.currentTimeMillis();
    }

    public long getId() { return id; }
    public void setId(long id) { this.id = id; }

    public Long getMaterialId() { return materialId; }
    public void setMaterialId(Long materialId) { this.materialId = materialId; }

    public String getMaterialTitle() { return materialTitle; }
    public void setMaterialTitle(String materialTitle) { this.materialTitle = materialTitle; }

    public Long getSubjectId() { return subjectId; }
    public void setSubjectId(Long subjectId) { this.subjectId = subjectId; }

    public long getDurationSeconds() { return durationSeconds; }
    public void setDurationSeconds(long durationSeconds) { this.durationSeconds = durationSeconds; }

    public long getCompletedAt() { return completedAt; }
    public void setCompletedAt(long completedAt) { this.completedAt = completedAt; }
}
