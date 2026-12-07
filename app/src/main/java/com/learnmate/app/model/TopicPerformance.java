package com.learnmate.app.model;

/**
 * Running correct/total tally for one topic within a subject. Mastery is on a 0–100 scale.
 */
public class TopicPerformance {
    private long id;
    private long subjectId;
    private String subjectName; // Populated via JOIN for display convenience
    private String topicName;
    private int correctCount;
    private int totalCount;
    private double masteryScore;
    private long updatedAt;

    public TopicPerformance() {}

    /** Convenience constructor for a per-quiz result to pass into TopicPerformanceDao.recordResults(). */
    public TopicPerformance(String topicName, int correctCount, int totalCount) {
        this.topicName = topicName;
        this.correctCount = correctCount;
        this.totalCount = totalCount;
    }

    public long getId() { return id; }
    public void setId(long id) { this.id = id; }

    public long getSubjectId() { return subjectId; }
    public void setSubjectId(long subjectId) { this.subjectId = subjectId; }

    public String getSubjectName() { return subjectName; }
    public void setSubjectName(String subjectName) { this.subjectName = subjectName; }

    public String getTopicName() { return topicName; }
    public void setTopicName(String topicName) { this.topicName = topicName; }

    public int getCorrectCount() { return correctCount; }
    public void setCorrectCount(int correctCount) { this.correctCount = correctCount; }

    public int getTotalCount() { return totalCount; }
    public void setTotalCount(int totalCount) { this.totalCount = totalCount; }

    public double getMasteryScore() { return masteryScore; }
    public void setMasteryScore(double masteryScore) { this.masteryScore = masteryScore; }

    public long getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(long updatedAt) { this.updatedAt = updatedAt; }
}
