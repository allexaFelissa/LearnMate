package com.learnmate.app.core.ai;

import android.content.Context;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.google.gson.annotations.SerializedName;
import com.google.gson.reflect.TypeToken;
import com.learnmate.app.core.db.dao.TopicPerformanceDao;
import com.learnmate.app.core.utils.AppExecutors;
import com.learnmate.app.model.Material;
import com.learnmate.app.model.QuizQuestion;
import com.learnmate.app.model.TopicPerformance;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Generates multiple-choice quiz questions from a Material using GeminiClient.
 * Questions are returned to the caller (not saved); QuizActivity saves the score and topic results.
 */
public class QuizAiService {

    private static final int MAX_PROMPT_CHARS = 10_000;
    private static final int MAX_EXISTING_TOPICS = 15;
    private static final int MIN_OPTIONS = 2;
    private static final int MAX_OPTIONS = 4;
    private static final Type PAYLOAD_LIST = new TypeToken<List<QuestionPayload>>() {}.getType();

    private final TopicPerformanceDao topicPerformanceDao;
    private final Gson gson = new Gson();

    public QuizAiService(Context context) {
        this.topicPerformanceDao = new TopicPerformanceDao(context.getApplicationContext());
    }

    /**
     * Calls Gemini to generate {@code count} multiple-choice questions. The callback runs on the main thread.
     */
    public void generateQuiz(Material material, int count, AiCallback<List<QuizQuestion>> callback) {
        if (material == null) {
            callback.onError("Material not found.");
            return;
        }
        String text = material.getExtractedText();
        if (text == null || text.trim().isEmpty()) {
            callback.onError("This material has no extracted text for quiz generation.");
            return;
        }

        int safeCount = Math.max(3, Math.min(count, 20));

        AppExecutors.getInstance().diskIO().execute(() -> {
            // Existing topic names for this subject, so Gemini reuses them and Weak Topics stays consistent.
            List<String> existingTopics = new ArrayList<>();
            for (TopicPerformance t : topicPerformanceDao.getTopicsBySubject(material.getSubjectId())) {
                if (existingTopics.size() >= MAX_EXISTING_TOPICS) break;
                existingTopics.add(t.getTopicName());
            }

            String prompt = buildPrompt(material.getTitle(), safeCount, existingTopics, truncateForPrompt(text));

            GeminiClient.getInstance().generateContent(prompt, true, new AiCallback<String>() {
                @Override
                public void onSuccess(String jsonResponse) {
                    try {
                        List<QuizQuestion> questions = parseQuestions(jsonResponse);
                        if (questions.isEmpty()) {
                            callback.onError("AI did not return any usable questions. Please try again.");
                        } else {
                            callback.onSuccess(questions);
                        }
                    } catch (Exception e) {
                        callback.onError("Failed to read quiz from AI: " + e.getMessage());
                    }
                }

                @Override
                public void onError(String errorMessage) {
                    callback.onError(errorMessage);
                }
            });
        });
    }

    private List<QuizQuestion> parseQuestions(String json) {
        // Accept either a bare array or an object like {"questions": [...]}.
        JsonElement root = JsonParser.parseString(json);
        if (root.isJsonObject() && root.getAsJsonObject().has("questions")) {
            root = root.getAsJsonObject().get("questions");
        }
        List<QuestionPayload> payloads = gson.fromJson(root, PAYLOAD_LIST);

        List<QuizQuestion> result = new ArrayList<>();
        if (payloads == null) return result;

        for (QuestionPayload p : payloads) {
            if (p == null || isBlank(p.question) || p.options == null) continue;
            if (p.options.size() < MIN_OPTIONS || p.options.size() > MAX_OPTIONS) continue;
            if (p.correctIndex == null || p.correctIndex < 0 || p.correctIndex >= p.options.size()) continue;

            boolean hasBlankOption = false;
            for (String opt : p.options) {
                if (isBlank(opt)) {
                    hasBlankOption = true;
                    break;
                }
            }
            if (hasBlankOption) continue;

            // Shuffle options so the correct answer isn't always in the same position.
            List<Integer> order = new ArrayList<>();
            for (int i = 0; i < p.options.size(); i++) order.add(i);
            Collections.shuffle(order);

            List<String> shuffled = new ArrayList<>();
            int newCorrectIndex = 0;
            for (int i = 0; i < order.size(); i++) {
                int originalIndex = order.get(i);
                shuffled.add(p.options.get(originalIndex).trim());
                if (originalIndex == p.correctIndex) newCorrectIndex = i;
            }

            String topic = isBlank(p.topic) ? "General" : p.topic.trim();
            String explanation = isBlank(p.explanation) ? "" : p.explanation.trim();
            result.add(new QuizQuestion(topic, p.question.trim(), shuffled, newCorrectIndex, explanation));
        }
        return result;
    }

    private String buildPrompt(String title, int count, List<String> existingTopics, String materialText) {
        StringBuilder sb = new StringBuilder();
        sb.append("You are LearnMate, an expert academic study assistant.\n")
                .append("Create exactly ").append(count)
                .append(" multiple-choice quiz questions from the academic subject matter below.\n")
                .append("Rules:\n")
                .append("- Write the questions in the same language as the material.\n")
                .append("- Focus ONLY on core academic concepts, definitions, mechanisms, formulas, and applied understanding of the subject.\n")
                .append("- STRICTLY IGNORE all class/course administrative metadata: NEVER ask about course codes, class numbers, lecturer/instructor names, university/department names, semesters, dates, schedules, room numbers, slide/page numbers, grading weights, attendance rules, copyright headers, or reference lists.\n")
                .append("- Every question must be self-contained (never say 'On slide 4' or 'In this course').\n")
                .append("- Each question has exactly 4 answer options and exactly one correct answer.\n")
                .append("- Wrong options must be plausible but clearly incorrect according to the material.\n")
                .append("- Cover different parts of the material; avoid trivial or duplicate questions.\n")
                .append("- \"topic\" is a short, general topic name (1-4 words) that groups related questions. ")
                .append("Several questions may share a topic.\n");
        if (!existingTopics.isEmpty()) {
            sb.append("- When a question fits one of these existing topics, use that exact name: ")
                    .append(String.join(", ", existingTopics)).append("\n");
        }
        sb.append("- \"explanation\" briefly says why the correct answer is right (1-2 sentences).\n")
                .append("- \"correctIndex\" is the 0-based index of the correct option.\n")
                .append("Return ONLY a valid JSON array matching this exact schema:\n")
                .append("[\n")
                .append("  {\"topic\": \"Short topic name\", \"question\": \"Question text\", ")
                .append("\"options\": [\"Option A\", \"Option B\", \"Option C\", \"Option D\"], ")
                .append("\"correctIndex\": 0, \"explanation\": \"Why the answer is correct\"}\n")
                .append("]\n\n")
                .append("Material Title: ").append(title).append("\n")
                .append("Material Content:\n").append(materialText);
        return sb.toString();
    }

    private String truncateForPrompt(String text) {
        if (text.length() <= MAX_PROMPT_CHARS) return text;
        return text.substring(0, MAX_PROMPT_CHARS);
    }

    private static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }

    private static class QuestionPayload {
        @SerializedName("topic")
        String topic;

        @SerializedName("question")
        String question;

        @SerializedName("options")
        List<String> options;

        @SerializedName("correctIndex")
        Integer correctIndex;

        @SerializedName("explanation")
        String explanation;
    }
}
