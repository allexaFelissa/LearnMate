package com.learnmate.app.ui.quiz;

import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.learnmate.app.R;
import com.learnmate.app.core.ai.AiCallback;
import com.learnmate.app.core.ai.QuizAiService;
import com.learnmate.app.core.db.dao.MaterialDao;
import com.learnmate.app.core.db.dao.QuizAttemptDao;
import com.learnmate.app.core.db.dao.TopicPerformanceDao;
import com.learnmate.app.core.navigation.NavExtras;
import com.learnmate.app.core.utils.AppExecutors;
import com.learnmate.app.core.utils.UiUtils;
import com.learnmate.app.databinding.ActivityQuizBinding;
import com.learnmate.app.model.Material;
import com.learnmate.app.model.QuizAttempt;
import com.learnmate.app.model.QuizQuestion;
import com.learnmate.app.model.TopicPerformance;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * AI-generated multiple-choice quiz for one material.
 * Flow: SETUP (pick question count) → LOADING (Gemini) → QUESTION (answer + instant feedback) → RESULT (score saved).
 */
public class QuizActivity extends AppCompatActivity {

    private static final String STATE_PHASE = "quiz_phase";
    private static final String STATE_QUESTIONS = "quiz_questions_json";
    private static final String STATE_INDEX = "quiz_current_index";
    private static final String STATE_ANSWERS = "quiz_answers";
    private static final String STATE_SAVED = "quiz_result_saved";

    private static final int NOT_ANSWERED = -1;

    private enum Phase { SETUP, LOADING, QUESTION, RESULT }

    private ActivityQuizBinding binding;
    private MaterialDao materialDao;
    private QuizAttemptDao quizAttemptDao;
    private TopicPerformanceDao topicPerformanceDao;
    private QuizAiService quizAiService;
    private final Gson gson = new Gson();

    private long materialId = -1L;
    private Material currentMaterial;

    private Phase phase = Phase.SETUP;
    private List<QuizQuestion> questions = new ArrayList<>();
    private int[] answers = new int[0];
    private int currentIndex = 0;
    private boolean resultSaved = false;

    private Button[] optionButtons;
    private ColorStateList defaultOptionTint;
    private ColorStateList defaultOptionTextColors;
    private OnBackPressedCallback quitGuard;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityQuizBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        UiUtils.applyGradientHeaderInsets(binding.rootContainer, binding.headerContainer, binding.quizBodyContainer);
        binding.btnBack.setOnClickListener(v -> getOnBackPressedDispatcher().onBackPressed());

        materialDao = new MaterialDao(this);
        quizAttemptDao = new QuizAttemptDao(this);
        topicPerformanceDao = new TopicPerformanceDao(this);
        quizAiService = new QuizAiService(this);

        materialId = getIntent().getLongExtra(NavExtras.EXTRA_MATERIAL_ID, -1L);
        if (materialId == -1L) {
            Toast.makeText(this, "Invalid material ID", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        optionButtons = new Button[]{binding.btnOption0, binding.btnOption1, binding.btnOption2, binding.btnOption3};
        defaultOptionTint = binding.btnOption0.getBackgroundTintList();
        defaultOptionTextColors = binding.btnOption0.getTextColors();
        for (int i = 0; i < optionButtons.length; i++) {
            final int index = i;
            optionButtons[i].setOnClickListener(v -> onOptionSelected(index));
        }

        binding.btnStartQuiz.setOnClickListener(v -> startQuiz());
        binding.btnNextQuestion.setOnClickListener(v -> goToNextQuestion());
        binding.btnRetakeQuiz.setOnClickListener(v -> resetToSetup());
        binding.btnFinishQuiz.setOnClickListener(v -> finish());

        // Ask before leaving mid-quiz (covers both system back and the toolbar back arrow).
        quitGuard = new OnBackPressedCallback(false) {
            @Override
            public void handleOnBackPressed() {
                confirmQuit();
            }
        };
        getOnBackPressedDispatcher().addCallback(this, quitGuard);

        if (savedInstanceState != null) {
            restoreState(savedInstanceState);
        }
        render();
        loadMaterial();
    }

    // ==================== Data loading ====================

    private void loadMaterial() {
        AppExecutors.getInstance().diskIO().execute(() -> {
            Material m = materialDao.getMaterialById(materialId);
            List<QuizAttempt> attempts = quizAttemptDao.getAttemptsByMaterial(materialId);
            double best = quizAttemptDao.getBestPercentageForMaterial(materialId);

            AppExecutors.getInstance().mainThread().execute(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (m == null) {
                    Toast.makeText(this, "Material not found", Toast.LENGTH_SHORT).show();
                    finish();
                    return;
                }
                currentMaterial = m;
                setTitle("Quiz: " + m.getTitle());
                binding.tvQuizMaterialTitle.setText(m.getTitle());

                if (attempts.isEmpty()) {
                    binding.tvQuizHistory.setText("You haven't taken a quiz on this material yet.");
                } else {
                    binding.tvQuizHistory.setText(String.format(Locale.US,
                            "Attempts: %d  •  Best: %.0f%%  •  Last: %.0f%%",
                            attempts.size(), best, attempts.get(0).getPercentage()));
                }

                // In case the quiz was finished before the material finished loading (e.g. after rotation).
                if (phase == Phase.RESULT) saveResultIfNeeded();
                render();
            });
        });
    }

    private void startQuiz() {
        if (currentMaterial == null) return;

        int count = 5;
        int checkedId = binding.rgQuestionCount.getCheckedRadioButtonId();
        if (checkedId == R.id.rbCount10) count = 10;
        else if (checkedId == R.id.rbCount15) count = 15;

        phase = Phase.LOADING;
        render();

        quizAiService.generateQuiz(currentMaterial, count, new AiCallback<List<QuizQuestion>>() {
            @Override
            public void onSuccess(List<QuizQuestion> result) {
                if (isFinishing() || isDestroyed()) return;
                questions = new ArrayList<>(result);
                answers = new int[questions.size()];
                Arrays.fill(answers, NOT_ANSWERED);
                currentIndex = 0;
                resultSaved = false;
                phase = Phase.QUESTION;
                render();
            }

            @Override
            public void onError(String errorMessage) {
                if (isFinishing() || isDestroyed()) return;
                phase = Phase.SETUP;
                render();
                Toast.makeText(QuizActivity.this, errorMessage, Toast.LENGTH_LONG).show();
            }
        });
    }

    // ==================== Rendering ====================

    private void render() {
        binding.setupContainer.setVisibility(phase == Phase.SETUP || phase == Phase.LOADING ? View.VISIBLE : View.GONE);
        binding.quizContainer.setVisibility(phase == Phase.QUESTION ? View.VISIBLE : View.GONE);
        binding.resultContainer.setVisibility(phase == Phase.RESULT ? View.VISIBLE : View.GONE);
        quitGuard.setEnabled(phase == Phase.QUESTION);

        switch (phase) {
            case SETUP:
            case LOADING:
                renderSetup();
                break;
            case QUESTION:
                renderQuestion();
                break;
            case RESULT:
                renderResult();
                break;
        }
    }

    private void renderSetup() {
        boolean loading = phase == Phase.LOADING;
        binding.progressQuiz.setVisibility(loading ? View.VISIBLE : View.GONE);
        binding.tvQuizLoading.setVisibility(loading ? View.VISIBLE : View.GONE);
        binding.btnStartQuiz.setEnabled(!loading && currentMaterial != null);
        for (int i = 0; i < binding.rgQuestionCount.getChildCount(); i++) {
            binding.rgQuestionCount.getChildAt(i).setEnabled(!loading);
        }
    }

    private void renderQuestion() {
        QuizQuestion q = questions.get(currentIndex);
        int total = questions.size();

        binding.tvQuestionProgress.setText("Question " + (currentIndex + 1) + " / " + total);
        binding.pbQuizProgress.setMax(total);
        binding.pbQuizProgress.setProgress(currentIndex + 1);
        binding.tvQuestionTopic.setText("Topic: " + q.getTopic());
        binding.tvQuestionText.setText(q.getQuestion());

        List<String> options = q.getOptions();
        for (int i = 0; i < optionButtons.length; i++) {
            Button btn = optionButtons[i];
            if (i < options.size()) {
                btn.setVisibility(View.VISIBLE);
                btn.setText(optionLetter(i) + ".  " + options.get(i));
                btn.setBackgroundTintList(defaultOptionTint);
                btn.setTextColor(defaultOptionTextColors);
                btn.setEnabled(true);
            } else {
                btn.setVisibility(View.GONE);
            }
        }

        int selected = answers[currentIndex];
        if (selected == NOT_ANSWERED) {
            binding.tvFeedback.setVisibility(View.GONE);
            binding.btnNextQuestion.setVisibility(View.INVISIBLE);
        } else {
            showFeedback(q, selected);
        }
    }

    private void showFeedback(QuizQuestion q, int selected) {
        int success = ContextCompat.getColor(this, R.color.success);
        int danger = ContextCompat.getColor(this, R.color.danger);
        int onColor = ContextCompat.getColor(this, R.color.on_primary);

        for (Button btn : optionButtons) btn.setEnabled(false);

        Button correctBtn = optionButtons[q.getCorrectIndex()];
        correctBtn.setBackgroundTintList(ColorStateList.valueOf(success));
        correctBtn.setTextColor(onColor);

        boolean isCorrect = q.isCorrect(selected);
        if (!isCorrect) {
            Button chosenBtn = optionButtons[selected];
            chosenBtn.setBackgroundTintList(ColorStateList.valueOf(danger));
            chosenBtn.setTextColor(onColor);
        }

        String headline = isCorrect
                ? "Correct!"
                : "Not quite. The correct answer is " + optionLetter(q.getCorrectIndex()) + ".";
        String explanation = q.getExplanation();
        binding.tvFeedback.setText(explanation == null || explanation.isEmpty()
                ? headline : headline + "\n\n" + explanation);
        binding.tvFeedback.setTextColor(isCorrect ? success : danger);
        binding.tvFeedback.setVisibility(View.VISIBLE);

        boolean isLast = currentIndex == questions.size() - 1;
        binding.btnNextQuestion.setText(isLast ? "See Results" : "Next Question");
        binding.btnNextQuestion.setVisibility(View.VISIBLE);
    }

    private void renderResult() {
        int total = questions.size();
        int score = computeScore();
        double percentage = total > 0 ? (score * 100.0) / total : 0.0;

        binding.tvResultPercent.setText(String.format(Locale.US, "%.0f%%", percentage));
        binding.tvResultScore.setText(score + " / " + total + " correct");

        String message;
        if (percentage >= 80) message = "Great job! You know this material well.";
        else if (percentage >= 60) message = "Good effort. Review the topics you missed.";
        else message = "Keep studying. Focus on the weak topics below, then try again.";
        binding.tvResultMessage.setText(message);

        StringBuilder breakdown = new StringBuilder();
        for (TopicPerformance t : buildTopicResults()) {
            if (breakdown.length() > 0) breakdown.append("\n");
            double topicPct = (t.getCorrectCount() * 100.0) / t.getTotalCount();
            breakdown.append(String.format(Locale.US, "•  %s:  %d / %d  (%.0f%%)",
                    t.getTopicName(), t.getCorrectCount(), t.getTotalCount(), topicPct));
        }
        binding.tvTopicBreakdown.setText(breakdown.toString());
    }

    // ==================== Actions ====================

    private void onOptionSelected(int index) {
        if (phase != Phase.QUESTION || answers[currentIndex] != NOT_ANSWERED) return;
        answers[currentIndex] = index;
        renderQuestion();
    }

    private void goToNextQuestion() {
        if (currentIndex < questions.size() - 1) {
            currentIndex++;
            renderQuestion();
            binding.questionScroll.scrollTo(0, 0);
        } else {
            phase = Phase.RESULT;
            saveResultIfNeeded();
            render();
        }
    }

    private void resetToSetup() {
        phase = Phase.SETUP;
        questions = new ArrayList<>();
        answers = new int[0];
        currentIndex = 0;
        resultSaved = false;
        render();
        loadMaterial(); // refresh attempt history
    }

    private void confirmQuit() {
        new AlertDialog.Builder(this)
                .setTitle("Quit quiz?")
                .setMessage("Your answers so far won't be saved.")
                .setPositiveButton("Quit", (dialog, which) -> finish())
                .setNegativeButton("Keep going", null)
                .show();
    }

    // ==================== Scoring & saving ====================

    private int computeScore() {
        int score = 0;
        for (int i = 0; i < questions.size(); i++) {
            if (questions.get(i).isCorrect(answers[i])) score++;
        }
        return score;
    }

    /** Correct/total per topic for this quiz, in the order topics first appear. Topic names are case-insensitive. */
    private List<TopicPerformance> buildTopicResults() {
        Map<String, TopicPerformance> byTopic = new LinkedHashMap<>();
        for (int i = 0; i < questions.size(); i++) {
            QuizQuestion q = questions.get(i);
            String key = q.getTopic().toLowerCase(Locale.ROOT);
            TopicPerformance t = byTopic.get(key);
            if (t == null) {
                t = new TopicPerformance(q.getTopic(), 0, 0);
                byTopic.put(key, t);
            }
            t.setTotalCount(t.getTotalCount() + 1);
            if (q.isCorrect(answers[i])) t.setCorrectCount(t.getCorrectCount() + 1);
        }
        return new ArrayList<>(byTopic.values());
    }

    private void saveResultIfNeeded() {
        if (resultSaved || currentMaterial == null || questions.isEmpty()) return;
        resultSaved = true;

        QuizAttempt attempt = new QuizAttempt(materialId, computeScore(), questions.size());
        List<TopicPerformance> topicResults = buildTopicResults();
        long subjectId = currentMaterial.getSubjectId();

        AppExecutors.getInstance().diskIO().execute(() -> {
            quizAttemptDao.insertAttempt(attempt);
            topicPerformanceDao.recordResults(subjectId, topicResults);
        });
    }

    // ==================== State (rotation) ====================

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        // A Gemini request in flight is lost on rotation, so fall back to SETUP.
        Phase savedPhase = phase == Phase.LOADING ? Phase.SETUP : phase;
        outState.putString(STATE_PHASE, savedPhase.name());
        outState.putString(STATE_QUESTIONS, gson.toJson(questions));
        outState.putInt(STATE_INDEX, currentIndex);
        outState.putIntArray(STATE_ANSWERS, answers);
        outState.putBoolean(STATE_SAVED, resultSaved);
    }

    private void restoreState(Bundle state) {
        try {
            phase = Phase.valueOf(state.getString(STATE_PHASE, Phase.SETUP.name()));
            List<QuizQuestion> restored = gson.fromJson(state.getString(STATE_QUESTIONS, "[]"),
                    new TypeToken<List<QuizQuestion>>() {}.getType());
            questions = restored != null ? restored : new ArrayList<>();
            int[] restoredAnswers = state.getIntArray(STATE_ANSWERS);
            answers = restoredAnswers != null ? restoredAnswers : new int[0];
            currentIndex = state.getInt(STATE_INDEX, 0);
            resultSaved = state.getBoolean(STATE_SAVED, false);
        } catch (Exception e) {
            phase = Phase.SETUP;
        }

        boolean valid = !questions.isEmpty() && answers.length == questions.size()
                && currentIndex >= 0 && currentIndex < questions.size();
        if ((phase == Phase.QUESTION || phase == Phase.RESULT) && !valid) {
            phase = Phase.SETUP;
            questions = new ArrayList<>();
            answers = new int[0];
            currentIndex = 0;
        }
    }

    private static String optionLetter(int index) {
        return String.valueOf((char) ('A' + index));
    }
}
