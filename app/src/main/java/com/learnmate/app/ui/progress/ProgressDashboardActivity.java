package com.learnmate.app.ui.progress;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;

import com.learnmate.app.core.db.dao.QuizAttemptDao;
import com.learnmate.app.core.db.dao.StudySessionDao;
import com.learnmate.app.core.db.dao.SubjectDao;
import com.learnmate.app.core.db.dao.TopicPerformanceDao;
import com.learnmate.app.core.utils.AppExecutors;
import com.learnmate.app.core.utils.FormatUtils;
import com.learnmate.app.core.utils.UiUtils;
import com.learnmate.app.databinding.ActivityProgressDashboardBinding;
import com.learnmate.app.databinding.ItemQuizAttemptBinding;
import com.learnmate.app.databinding.ItemTopicMasteryBinding;
import com.learnmate.app.model.QuizAttempt;
import com.learnmate.app.model.Subject;
import com.learnmate.app.model.TopicPerformance;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Learning progress overview: quiz count, average score, study time, Weak Topics, topic mastery and
 * recent quiz attempts. Can be filtered by subject.
 */
public class ProgressDashboardActivity extends AppCompatActivity {

    private static final String STATE_SUBJECT_POSITION = "progress_subject_position";
    private static final int WEAK_TOPICS_LIMIT = 5;
    private static final int RECENT_ATTEMPTS_LIMIT = 10;
    private static final long SEVEN_DAYS_MS = 7L * 24 * 60 * 60 * 1000;

    private ActivityProgressDashboardBinding binding;
    private QuizAttemptDao quizAttemptDao;
    private StudySessionDao studySessionDao;
    private TopicPerformanceDao topicPerformanceDao;
    private SubjectDao subjectDao;

    /** Parallel to the spinner entries; index 0 is "All subjects" (null). */
    private final List<Long> subjectIds = new ArrayList<>();
    private int selectedPosition = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityProgressDashboardBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        UiUtils.applyGradientHeaderInsets(binding.rootContainer, binding.headerContainer, binding.bottomNav.bottomNavWrapper);
        UiUtils.setupBottomNav(this, binding.bottomNav, UiUtils.TAB_PROGRESS);
        binding.btnBack.setOnClickListener(v -> getOnBackPressedDispatcher().onBackPressed());

        quizAttemptDao = new QuizAttemptDao(this);
        studySessionDao = new StudySessionDao(this);
        topicPerformanceDao = new TopicPerformanceDao(this);
        subjectDao = new SubjectDao(this);

        if (savedInstanceState != null) {
            selectedPosition = savedInstanceState.getInt(STATE_SUBJECT_POSITION, 0);
        }

        binding.tvWeakTopicsHint.setText(String.format(Locale.US,
                "Topics under %.0f%% mastery (at least %d questions answered). Study these first.",
                TopicPerformanceDao.WEAK_MASTERY_THRESHOLD, TopicPerformanceDao.WEAK_MIN_QUESTIONS));

        loadSubjects();
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadData(); // refresh after taking a quiz or finishing a timer session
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
                binding.spinnerProgressSubject.setAdapter(adapter);
                if (selectedPosition >= labels.size()) selectedPosition = 0;
                binding.spinnerProgressSubject.setSelection(selectedPosition);

                binding.spinnerProgressSubject.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                    @Override
                    public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                        if (position == selectedPosition) return;
                        selectedPosition = position;
                        loadData();
                    }

                    @Override
                    public void onNothingSelected(AdapterView<?> parent) {}
                });

                loadData();
            });
        });
    }

    private Long selectedSubjectId() {
        if (selectedPosition <= 0 || selectedPosition >= subjectIds.size()) return null;
        return subjectIds.get(selectedPosition);
    }

    private void loadData() {
        Long subjectId = selectedSubjectId();
        long weekAgo = System.currentTimeMillis() - SEVEN_DAYS_MS;

        AppExecutors.getInstance().diskIO().execute(() -> {
            List<QuizAttempt> attempts = subjectId == null
                    ? quizAttemptDao.getAllAttempts()
                    : quizAttemptDao.getAttemptsBySubject(subjectId);
            double avgScore = quizAttemptDao.getAveragePercentage(subjectId);
            long totalSeconds = studySessionDao.getTotalStudySeconds(subjectId, 0L);
            long weekSeconds = studySessionDao.getTotalStudySeconds(subjectId, weekAgo);
            List<TopicPerformance> weakTopics = topicPerformanceDao.getWeakTopics(subjectId, WEAK_TOPICS_LIMIT);
            List<TopicPerformance> allTopics = subjectId == null
                    ? topicPerformanceDao.getAllTopics()
                    : topicPerformanceDao.getTopicsBySubject(subjectId);

            AppExecutors.getInstance().mainThread().execute(() -> {
                if (isFinishing() || isDestroyed()) return;

                binding.tvStatQuizzes.setText(String.valueOf(attempts.size()));
                binding.tvStatAvgScore.setText(attempts.isEmpty() ? "--" : FormatUtils.formatPercent(avgScore));
                binding.tvStatStudyTotal.setText(FormatUtils.formatDuration(totalSeconds));
                binding.tvStatStudyWeek.setText(FormatUtils.formatDuration(weekSeconds));

                renderTopics(binding.weakTopicsContainer, weakTopics, subjectId == null);
                binding.tvWeakEmpty.setVisibility(weakTopics.isEmpty() ? View.VISIBLE : View.GONE);
                binding.tvWeakEmpty.setText(allTopics.isEmpty()
                        ? "No data yet. Take a few quizzes to find your weak topics."
                        : "No weak topics right now. Nice work! Keep taking quizzes to stay on track.");

                renderTopics(binding.topicsContainer, allTopics, subjectId == null);
                binding.tvTopicsEmpty.setVisibility(allTopics.isEmpty() ? View.VISIBLE : View.GONE);

                renderAttempts(attempts.subList(0, Math.min(RECENT_ATTEMPTS_LIMIT, attempts.size())));
                binding.tvAttemptsEmpty.setVisibility(attempts.isEmpty() ? View.VISIBLE : View.GONE);
            });
        });
    }

    // ==================== Rendering ====================

    private void renderTopics(LinearLayout container, List<TopicPerformance> topics, boolean showSubject) {
        container.removeAllViews();
        LayoutInflater inflater = getLayoutInflater();
        for (TopicPerformance t : topics) {
            ItemTopicMasteryBinding row = ItemTopicMasteryBinding.inflate(inflater, container, false);
            int color = ContextCompat.getColor(this, FormatUtils.scoreColorRes(t.getMasteryScore()));

            row.tvTopicName.setText(t.getTopicName());
            row.tvTopicScore.setText(FormatUtils.formatPercent(t.getMasteryScore()));
            row.tvTopicScore.setTextColor(color);
            row.pbTopicMastery.setProgress((int) Math.round(t.getMasteryScore()));
            row.pbTopicMastery.setIndicatorColor(color);
            row.pbTopicMastery.setTrackColor(ColorUtils.setAlphaComponent(color, 50));

            String meta = t.getCorrectCount() + " / " + t.getTotalCount() + " correct";
            if (showSubject && t.getSubjectName() != null) meta = t.getSubjectName() + "  •  " + meta;
            row.tvTopicMeta.setText(meta);

            container.addView(row.getRoot());
        }
    }

    private void renderAttempts(List<QuizAttempt> attempts) {
        binding.attemptsContainer.removeAllViews();
        LayoutInflater inflater = getLayoutInflater();
        SimpleDateFormat fmt = new SimpleDateFormat("d MMM yyyy, HH:mm", Locale.getDefault());
        for (QuizAttempt a : attempts) {
            ItemQuizAttemptBinding row = ItemQuizAttemptBinding.inflate(inflater, binding.attemptsContainer, false);
            row.tvAttemptTitle.setText(a.getMaterialTitle() != null ? a.getMaterialTitle() : "Deleted material");
            row.tvAttemptMeta.setText(a.getScore() + " / " + a.getTotalQuestions() + " correct  •  "
                    + fmt.format(new Date(a.getTakenAt())));
            row.tvAttemptPercent.setText(FormatUtils.formatPercent(a.getPercentage()));
            row.tvAttemptPercent.setTextColor(ContextCompat.getColor(this, FormatUtils.scoreColorRes(a.getPercentage())));
            binding.attemptsContainer.addView(row.getRoot());
        }
    }
}
