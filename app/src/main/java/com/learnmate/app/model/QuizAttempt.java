package com.learnmate.app.model;

/**
 * One finished quiz run for a material. Percentage is stored on a 0–100 scale.
 */
public class QuizAttempt {
    private long id;
    private long materialId;
    private String materialTitle; // Populated via JOIN for display convenience
    private long subjectId;       // Populated via JOIN (materials.subject_id)
    private int score;
    private int totalQuestions;
    private double percentage;
    private long takenAt;

    public QuizAttempt() {}

    public QuizAttempt(long materialId, int score, int totalQuestions) {
        this.materialId = materialId;
        this.score = score;
        this.totalQuestions = totalQuestions;
        this.percentage = totalQuestions > 0 ? (score * 100.0) / totalQuestions : 0.0;
        this.takenAt = System.currentTimeMillis();
    }

    public long getId() { return id; }
    public void setId(long id) { this.id = id; }

    public long getMaterialId() { return materialId; }
    public void setMaterialId(long materialId) { this.materialId = materialId; }

    public String getMaterialTitle() { return materialTitle; }
    public void setMaterialTitle(String materialTitle) { this.materialTitle = materialTitle; }

    public long getSubjectId() { return subjectId; }
    public void setSubjectId(long subjectId) { this.subjectId = subjectId; }

    public int getScore() { return score; }
    public void setScore(int score) { this.score = score; }

    public int getTotalQuestions() { return totalQuestions; }
    public void setTotalQuestions(int totalQuestions) { this.totalQuestions = totalQuestions; }

    public double getPercentage() { return percentage; }
    public void setPercentage(double percentage) { this.percentage = percentage; }

    public long getTakenAt() { return takenAt; }
    public void setTakenAt(long takenAt) { this.takenAt = takenAt; }
}
