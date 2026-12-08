package com.learnmate.app.ui.readiness;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;

import com.learnmate.app.core.db.dao.SubjectDao;
import com.learnmate.app.core.readiness.ReadinessCalculator;
import com.learnmate.app.core.readiness.ReadinessService;
import com.learnmate.app.core.utils.AppExecutors;
import com.learnmate.app.core.utils.FormatUtils;
import com.learnmate.app.core.utils.UiUtils;
import com.learnmate.app.databinding.ActivityStudyReadinessBinding;
import com.learnmate.app.databinding.ItemTopicMasteryBinding;
import com.learnmate.app.model.Subject;
import com.learnmate.app.model.TopicPerformance;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Study Readiness: an estimated preparation score (0–100) from quiz results, topic mastery and study
 * progress, with a breakdown, trend, and suggestions. Not a prediction of the actual exam score.
 */
public class StudyReadinessActivity extends AppCompatActivity {

    private static final String STATE_SUBJECT_POSITION = "readiness_subject_position";

    private ActivityStudyReadinessBinding binding;
    private ReadinessService readinessService;
    private SubjectDao subjectDao;

    /** Parallel to spinner entries; index 0 = "All subjects" (null). */
    private final List<Long> subjectIds = new ArrayList<>();
    private int selectedPosition = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityStudyReadinessBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        UiUtils.applyGradientHeaderInsets(binding.rootContainer, binding.headerContainer, binding.scrollContainer);
        binding.btnBack.setOnClickListener(v -> getOnBackPressedDispatcher().onBackPressed());

        readinessService = new ReadinessService(this);
        subjectDao = new SubjectDao(this);

        if (savedInstanceState != null) {
            selectedPosition = savedInstanceState.getInt(STATE_SUBJECT_POSITION, 0);
        }

        binding.tvReadinessFormula.setText(String.format(Locale.US,
                "Readiness = %.0f%% quiz results + %.0f%% topic mastery + %.0f%% study progress.\n"
                        + "•  Quiz results: average of your last %d quiz scores.\n"
                        + "•  Topic mastery: overall correct answers across all quiz topics.\n"
                        + "•  Study progress: half material coverage (materials you've been quizzed on), "
                        + "half study time in the last 7 days vs a %s weekly target.",
                ReadinessCalculator.WEIGHT_QUIZ * 100,
                ReadinessCalculator.WEIGHT_MASTERY * 100,
                ReadinessCalculator.WEIGHT_PROGRESS * 100,
                ReadinessCalculator.RECENT_QUIZ_COUNT,
                FormatUtils.formatDuration(ReadinessCalculator.WEEKLY_STUDY_TARGET_SECONDS)));

        loadSubjects();
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadReadiness();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_SUBJECT_POSITION, selectedPosition);
    }

    // ==================== Loading ====================

    private void loadSubjects() {
        AppExecutors.getInstance().diskIO().execute(() -> {
            List<Subject> subjects = subjectDao.getAllSubjects();
            AppExecutors.getInstance().mainThread().execute(() -> {
                if (isFinishing() || isDestroyed()) return;

                List<String> labels = new ArrayList<>();
                subjectIds.clear();
                labels.add("All subjects");
                subjectIds.add(null);
                for (Subject s : subjects) {
                    labels.add(s.getName());
                    subjectIds.add(s.getId());
                }

                ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, labels);
                adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
                binding.spinnerReadinessSubject.setAdapter(adapter);
                if (selectedPosition >= labels.size()) selectedPosition = 0;
                binding.spinnerReadinessSubject.setSelection(selectedPosition);

                binding.spinnerReadinessSubject.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                    @Override
                    public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                        if (position == selectedPosition) return;
                        selectedPosition = position;
                        loadReadiness();
                    }

                    @Override
                    public void onNothingSelected(AdapterView<?> parent) {}
                });

                loadReadiness();
            });
        });
    }

    private Long selectedSubjectId() {
        if (selectedPosition <= 0 || selectedPosition >= subjectIds.size()) return null;
        return subjectIds.get(selectedPosition);
    }

    private void loadReadiness() {
        Long subjectId = selectedSubjectId();
        AppExecutors.getInstance().diskIO().execute(() -> {
            ReadinessService.Report report = readinessService.buildReportAndSaveSnapshot(subjectId);
            AppExecutors.getInstance().mainThread().execute(() -> {
                if (isFinishing() || isDestroyed()) return;
                render(report);
            });
        });
    }

    // ==================== Rendering ====================

    private void render(ReadinessService.Report report) {
        ReadinessCalculator.Result r = report.result;

        if (!r.hasEnoughData) {
            binding.pbReadiness.setProgress(0);
            binding.tvReadinessScore.setText("--");
            binding.tvReadinessLevel.setText("No score yet");
            binding.tvReadinessLevel.setTextColor(ContextCompat.getColor(this, com.learnmate.app.R.color.text_secondary));
            binding.tvReadinessTrend.setText("");
            binding.tvReadinessNoData.setVisibility(View.VISIBLE);
            binding.readinessDetails.setVisibility(View.GONE);
            return;
        }
        binding.tvReadinessNoData.setVisibility(View.GONE);
        binding.readinessDetails.setVisibility(View.VISIBLE);

        int color = ContextCompat.getColor(this, FormatUtils.scoreColorRes(r.score));
        binding.pbReadiness.setProgress((int) Math.round(r.score));
        binding.pbReadiness.setIndicatorColor(color);
        binding.pbReadiness.setTrackColor(ColorUtils.setAlphaComponent(color, 50));
        binding.tvReadinessScore.setText(String.valueOf(Math.round(r.score)));
        binding.tvReadinessLevel.setText(r.level.getLabel());
        binding.tvReadinessLevel.setTextColor(color);
        binding.tvReadinessTrend.setText(buildTrendText(report));

        renderBreakdown(report);
        binding.tvRecommendations.setText(buildRecommendations(report));
    }

    private String buildTrendText(ReadinessService.Report report) {
        if (report.firstCheck) return "First readiness check. Come back after more quizzes to see your trend.";
        if (report.previous == null) return "No change recently.";

        long diff = Math.round(report.result.score - report.previous.getReadinessScore());
        String date = new SimpleDateFormat("d MMM", Locale.getDefault()).format(new Date(report.previous.getCalculatedAt()));
        if (diff > 0) return "▲ Up " + diff + " points since " + date;
        if (diff < 0) return "▼ Down " + (-diff) + " points since " + date;
        return "No change since " + date;
    }

    private void renderBreakdown(ReadinessService.Report report) {
        ReadinessCalculator.Result r = report.result;
        binding.breakdownContainer.removeAllViews();

        addBreakdownRow(
                String.format(Locale.US, "Quiz results  (%.0f%%)", ReadinessCalculator.WEIGHT_QUIZ * 100),
                r.quizScore,
                "Average of your last " + ReadinessCalculator.RECENT_QUIZ_COUNT + " quizzes");
        addBreakdownRow(
                String.format(Locale.US, "Topic mastery  (%.0f%%)", ReadinessCalculator.WEIGHT_MASTERY * 100),
                r.masteryScore,
                "Correct answers across all quiz topics");
        addBreakdownRow(
                String.format(Locale.US, "Study progress  (%.0f%%)", ReadinessCalculator.WEIGHT_PROGRESS * 100),
                r.progressScore,
                report.quizzedMaterials + " of " + report.totalMaterials + " materials quizzed  •  "
                        + FormatUtils.formatDuration(report.studySecondsLast7Days) + " of "
                        + FormatUtils.formatDuration(ReadinessCalculator.WEEKLY_STUDY_TARGET_SECONDS)
                        + " studied this week");
    }

    private void addBreakdownRow(String label, double value, String meta) {
        ItemTopicMasteryBinding row = ItemTopicMasteryBinding.inflate(
                LayoutInflater.from(this), binding.breakdownContainer, false);
        int color = ContextCompat.getColor(this, FormatUtils.scoreColorRes(value));
        row.tvTopicName.setText(label);
        row.tvTopicScore.setText(FormatUtils.formatPercent(value));
        row.tvTopicScore.setTextColor(color);
        row.pbTopicMastery.setProgress((int) Math.round(value));
        row.pbTopicMastery.setIndicatorColor(color);
        row.pbTopicMastery.setTrackColor(ColorUtils.setAlphaComponent(color, 50));
        row.tvTopicMeta.setText(meta);
        binding.breakdownContainer.addView(row.getRoot());
    }

    private String buildRecommendations(ReadinessService.Report report) {
        ReadinessCalculator.Result r = report.result;
        List<String> tips = new ArrayList<>();

        if (!report.weakTopics.isEmpty()) {
            StringBuilder names = new StringBuilder();
            for (TopicPerformance t : report.weakTopics) {
                if (names.length() > 0) names.append(", ");
                names.append(t.getTopicName()).append(" (").append(FormatUtils.formatPercent(t.getMasteryScore())).append(")");
            }
            tips.add("Review your weak topics: " + names + ". Flashcards and the AI summary can help.");
        }

        int unquizzed = report.totalMaterials - report.quizzedMaterials;
        if (unquizzed > 0) {
            tips.add("Take a quiz on the " + unquizzed + (unquizzed == 1 ? " material" : " materials")
                    + " you haven't been quizzed on yet.");
        }

        long remaining = ReadinessCalculator.WEEKLY_STUDY_TARGET_SECONDS - report.studySecondsLast7Days;
        if (remaining > 0) {
            tips.add("Study " + FormatUtils.formatDuration(remaining)
                    + " more this week with the Study Timer to reach the weekly target.");
        }

        if (r.quizScore < 70) {
            tips.add("Retake quizzes to raise your recent quiz average (currently "
                    + FormatUtils.formatPercent(r.quizScore) + ").");
        }

        if (tips.isEmpty()) {
            tips.add("You're well prepared. Keep reviewing regularly to stay sharp.");
        }

        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < tips.size(); i++) {
            if (i > 0) sb.append("\n");
            sb.append(i + 1).append(".  ").append(tips.get(i));
        }
        return sb.toString();
    }
}
