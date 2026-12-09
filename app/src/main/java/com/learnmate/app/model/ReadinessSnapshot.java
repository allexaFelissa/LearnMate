package com.learnmate.app.model;

/**
 * A saved Study Readiness calculation (0–100). subjectId == null means overall readiness.
 * This is an estimate, not a prediction of the actual exam score.
 */
public class ReadinessSnapshot {
    private long id;
    private Long subjectId;
    private double readinessScore;
    private String notes;
    private long calculatedAt;

    public ReadinessSnapshot() {}

    public ReadinessSnapshot(Long subjectId, double readinessScore, String notes) {
        this.subjectId = subjectId;
        this.readinessScore = readinessScore;
        this.notes = notes;
        this.calculatedAt = System.currentTimeMillis();
    }

    public long getId() { return id; }
    public void setId(long id) { this.id = id; }

    public Long getSubjectId() { return subjectId; }
    public void setSubjectId(Long subjectId) { this.subjectId = subjectId; }

    public double getReadinessScore() { return readinessScore; }
    public void setReadinessScore(double readinessScore) { this.readinessScore = readinessScore; }

    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }

    public long getCalculatedAt() { return calculatedAt; }
    public void setCalculatedAt(long calculatedAt) { this.calculatedAt = calculatedAt; }
}
