package com.learnmate.app.ui.timer;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.learnmate.app.R;
import com.learnmate.app.core.db.dao.MaterialDao;
import com.learnmate.app.core.db.dao.StudySessionDao;
import com.learnmate.app.core.db.dao.SubjectDao;
import com.learnmate.app.core.navigation.NavExtras;
import com.learnmate.app.core.utils.AppExecutors;
import com.learnmate.app.core.utils.FormatUtils;
import com.learnmate.app.core.utils.UiUtils;
import com.learnmate.app.databinding.ActivityStudyTimerBinding;
import com.learnmate.app.model.Material;
import com.learnmate.app.model.StudySession;
import com.learnmate.app.model.Subject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Study session timer with focus-length countdown (15/25/45/60 min) or an open-ended stopwatch.
 *
 * The running session is stored as timestamps in SharedPreferences (not a ticking counter), so it keeps
 * counting through rotation, leaving the screen, or the app being closed. Only one session runs at a time:
 * if a session is active, it is shown no matter which material the screen was opened from.
 * Optional extra: NavExtras.EXTRA_MATERIAL_ID (ties the session to that material and its subject).
 */
public class StudyTimerActivity extends AppCompatActivity {

    private static final String PREFS_NAME = "study_timer";
    private static final String KEY_ACTIVE = "active";
    private static final String KEY_RUNNING = "running";
    private static final String KEY_STARTED_AT = "started_at";
    private static final String KEY_ACCUMULATED_MS = "accumulated_ms";
    private static final String KEY_TARGET_MS = "target_ms";
    private static final String KEY_MATERIAL_ID = "material_id";
    private static final String KEY_SUBJECT_ID = "subject_id";

    private static final String STATE_SELECTED_SUBJECT = "timer_selected_subject";

    /** Sessions shorter than this are not saved. */
    private static final long MIN_SAVE_SECONDS = 30;
    private static final long TICK_MS = 250;

    private ActivityStudyTimerBinding binding;
    private SharedPreferences prefs;
    private StudySessionDao studySessionDao;
    private MaterialDao materialDao;
    private SubjectDao subjectDao;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            tick();
            handler.postDelayed(this, TICK_MS);
        }
    };

    private long intentMaterialId = -1L;
    private Material material; // material of the active session, or of the Intent when idle
    private final List<Subject> subjects = new ArrayList<>();
    private final Map<Long, String> subjectNames = new HashMap<>();
    private long pendingSubjectId = -1L;

    // Session state (mirrors SharedPreferences)
    private boolean active;
    private boolean running;
    private long startedAt;      // wall-clock millis when the current running stretch began
    private long accumulatedMs;  // time banked from earlier running stretches (before pauses)
    private long targetMs;       // 0 = stopwatch (no limit)
    private long sessionMaterialId = -1L;
    private long sessionSubjectId = -1L;
    private boolean completing = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityStudyTimerBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        UiUtils.applyGradientHeaderInsets(binding.rootContainer, binding.headerContainer, binding.bottomNav.bottomNavWrapper);
        UiUtils.setupBottomNav(this, binding.bottomNav, UiUtils.TAB_TIMER);
        binding.btnBack.setOnClickListener(v -> getOnBackPressedDispatcher().onBackPressed());

        prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        studySessionDao = new StudySessionDao(this);
        materialDao = new MaterialDao(this);
        subjectDao = new SubjectDao(this);

        intentMaterialId = getIntent().getLongExtra(NavExtras.EXTRA_MATERIAL_ID, -1L);
        if (savedInstanceState != null) {
            pendingSubjectId = savedInstanceState.getLong(STATE_SELECTED_SUBJECT, -1L);
        }

        readState();

        binding.btnStartPause.setOnClickListener(v -> onStartPauseClicked());
        binding.btnFinishSession.setOnClickListener(v -> onFinishClicked());
        binding.btnDiscardSession.setOnClickListener(v -> onDiscardClicked());
        binding.chipGroupDuration.setOnCheckedStateChangeListener((group, ids) -> render());

        render();
        loadContextAndStats();
    }

    @Override
    protected void onResume() {
        super.onResume();
        readState();
        handler.post(ticker);
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(ticker);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        Subject selected = getSelectedSubject();
        outState.putLong(STATE_SELECTED_SUBJECT, selected != null ? selected.getId() : -1L);
    }

    // ==================== Loading ====================

    private void loadContextAndStats() {
        long materialToLoad = active ? sessionMaterialId : intentMaterialId;
        long startOfToday = startOfTodayMillis();

        AppExecutors.getInstance().diskIO().execute(() -> {
            Material m = materialToLoad > 0 ? materialDao.getMaterialById(materialToLoad) : null;
            List<Subject> allSubjects = subjectDao.getAllSubjects();
            long todaySeconds = studySessionDao.getTotalStudySecondsSince(startOfToday);
            List<StudySession> recent = studySessionDao.getRecentSessions(5);

            AppExecutors.getInstance().mainThread().execute(() -> {
                if (isFinishing() || isDestroyed()) return;
                material = m;

                subjects.clear();
                subjects.addAll(allSubjects);
                subjectNames.clear();
                for (Subject s : allSubjects) subjectNames.put(s.getId(), s.getName());
                setupSubjectSpinner();

                binding.tvTodayTotal.setText(formatDuration(todaySeconds) + " studied");
                binding.tvRecentSessions.setText(buildRecentText(recent));
                render();
            });
        });
    }

    private void setupSubjectSpinner() {
        ArrayAdapter<Subject> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, subjects);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        binding.spinnerSubject.setAdapter(adapter);

        long wanted = pendingSubjectId > 0 ? pendingSubjectId : sessionSubjectId;
        for (int i = 0; i < subjects.size(); i++) {
            if (subjects.get(i).getId() == wanted) {
                binding.spinnerSubject.setSelection(i);
                break;
            }
        }
        pendingSubjectId = -1L;
    }

    // ==================== Timer actions ====================

    private void onStartPauseClicked() {
        if (!active) {
            targetMs = selectedTargetMs();
            if (material != null) {
                sessionMaterialId = material.getId();
                sessionSubjectId = material.getSubjectId();
            } else {
                Subject s = getSelectedSubject();
                sessionMaterialId = -1L;
                sessionSubjectId = s != null ? s.getId() : -1L;
            }
            active = true;
            accumulatedMs = 0L;
            running = true;
            startedAt = System.currentTimeMillis();
        } else if (running) {
            accumulatedMs = elapsedMs();
            running = false;
        } else {
            running = true;
            startedAt = System.currentTimeMillis();
        }
        writeState();
        render();
    }

    private void onFinishClicked() {
        if (!active) return;
        long seconds = elapsedMs() / 1000;
        if (seconds < MIN_SAVE_SECONDS) {
            new AlertDialog.Builder(this)
                    .setTitle("Session too short")
                    .setMessage("Sessions under " + MIN_SAVE_SECONDS + " seconds aren't saved. Discard it?")
                    .setPositiveButton("Discard", (d, w) -> discardSession())
                    .setNegativeButton("Keep studying", null)
                    .show();
            return;
        }
        saveAndReset(seconds, false);
    }

    private void onDiscardClicked() {
        if (!active) return;
        new AlertDialog.Builder(this)
                .setTitle("Discard session?")
                .setMessage("This session (" + formatDuration(elapsedMs() / 1000) + ") will not be saved.")
                .setPositiveButton("Discard", (d, w) -> discardSession())
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void discardSession() {
        clearState();
        render();
        loadContextAndStats();
    }

    private void tick() {
        if (active && running && targetMs > 0 && !completing && elapsedMs() >= targetMs) {
            // Countdown finished (possibly while the user was away): save exactly the target length.
            completing = true;
            saveAndReset(targetMs / 1000, true);
            return;
        }
        renderClock();
    }

    private void saveAndReset(long seconds, boolean timeUp) {
        StudySession session = new StudySession(
                sessionMaterialId > 0 ? sessionMaterialId : null,
                sessionSubjectId > 0 ? sessionSubjectId : null,
                seconds
        );
        clearState();
        render();

        AppExecutors.getInstance().diskIO().execute(() -> {
            studySessionDao.insertSession(session);
            AppExecutors.getInstance().mainThread().execute(() -> {
                completing = false;
                if (isFinishing() || isDestroyed()) return;
                loadContextAndStats();
                if (timeUp) {
                    new AlertDialog.Builder(this)
                            .setTitle("Time's up!")
                            .setMessage("Great focus! You studied " + formatDuration(seconds) + ". Session saved.")
                            .setPositiveButton("OK", null)
                            .show();
                } else {
                    Toast.makeText(this, "Session saved: " + formatDuration(seconds), Toast.LENGTH_SHORT).show();
                }
            });
        });
    }

    // ==================== Rendering ====================

    private void render() {
        // Context line
        String context;
        if (material != null) {
            String subject = material.getSubjectName() != null ? material.getSubjectName() : "General";
            context = "Studying: " + material.getTitle() + "\n" + subject;
        } else if (active && subjectNames.containsKey(sessionSubjectId)) {
            context = "Studying: " + subjectNames.get(sessionSubjectId);
        } else {
            context = "General study";
        }
        binding.tvTimerContext.setText(context);

        binding.subjectPickerContainer.setVisibility(material == null && !active ? View.VISIBLE : View.GONE);

        // Duration chips are locked once a session has started
        if (active) binding.chipGroupDuration.check(chipIdForTarget(targetMs));
        for (int i = 0; i < binding.chipGroupDuration.getChildCount(); i++) {
            binding.chipGroupDuration.getChildAt(i).setEnabled(!active);
        }

        if (!active) binding.btnStartPause.setText("Start");
        else binding.btnStartPause.setText(running ? "Pause" : "Resume");
        binding.btnFinishSession.setEnabled(active);
        binding.btnDiscardSession.setEnabled(active);

        if (running) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        renderClock();
    }

    private void renderClock() {
        long target = active ? targetMs : selectedTargetMs();
        long elapsed = active ? elapsedMs() : 0L;
        boolean countdown = target > 0;

        if (countdown) {
            long remaining = Math.max(0L, target - elapsed);
            binding.tvTimerDisplay.setText(formatClock((remaining + 999) / 1000)); // round up: shows 25:00 at start
            binding.pbTimer.setVisibility(View.VISIBLE);
            binding.pbTimer.setProgress((int) Math.min(1000, elapsed * 1000 / target));
        } else {
            binding.tvTimerDisplay.setText(formatClock(elapsed / 1000));
            binding.pbTimer.setVisibility(View.GONE);
        }

        String status;
        if (!active) status = "Ready";
        else if (!running) status = "Paused";
        else status = countdown ? "Focusing..." : "Studying...";
        binding.tvTimerStatus.setText(status);
    }

    private String buildRecentText(List<StudySession> recent) {
        if (recent.isEmpty()) return "No sessions yet.";
        SimpleDateFormat fmt = new SimpleDateFormat("d MMM, HH:mm", Locale.getDefault());
        StringBuilder sb = new StringBuilder();
        for (StudySession s : recent) {
            if (sb.length() > 0) sb.append("\n");
            String label;
            if (s.getMaterialTitle() != null) label = s.getMaterialTitle();
            else if (s.getSubjectId() != null && subjectNames.containsKey(s.getSubjectId())) label = subjectNames.get(s.getSubjectId());
            else label = "General study";
            sb.append("•  ").append(formatDuration(s.getDurationSeconds()))
                    .append("  —  ").append(label)
                    .append("  (").append(fmt.format(new Date(s.getCompletedAt()))).append(")");
        }
        return sb.toString();
    }

    // ==================== State helpers ====================

    private long elapsedMs() {
        long total = accumulatedMs + (running ? System.currentTimeMillis() - startedAt : 0L);
        return Math.max(0L, total);
    }

    private void readState() {
        active = prefs.getBoolean(KEY_ACTIVE, false);
        running = prefs.getBoolean(KEY_RUNNING, false);
        startedAt = prefs.getLong(KEY_STARTED_AT, 0L);
        accumulatedMs = prefs.getLong(KEY_ACCUMULATED_MS, 0L);
        targetMs = prefs.getLong(KEY_TARGET_MS, 0L);
        sessionMaterialId = prefs.getLong(KEY_MATERIAL_ID, -1L);
        sessionSubjectId = prefs.getLong(KEY_SUBJECT_ID, -1L);
    }

    private void writeState() {
        prefs.edit()
                .putBoolean(KEY_ACTIVE, active)
                .putBoolean(KEY_RUNNING, running)
                .putLong(KEY_STARTED_AT, startedAt)
                .putLong(KEY_ACCUMULATED_MS, accumulatedMs)
                .putLong(KEY_TARGET_MS, targetMs)
                .putLong(KEY_MATERIAL_ID, sessionMaterialId)
                .putLong(KEY_SUBJECT_ID, sessionSubjectId)
                .apply();
    }

    private void clearState() {
        active = false;
        running = false;
        startedAt = 0L;
        accumulatedMs = 0L;
        targetMs = 0L;
        sessionMaterialId = -1L;
        sessionSubjectId = -1L;
        prefs.edit().clear().apply();
    }

    private Subject getSelectedSubject() {
        Object item = binding.spinnerSubject.getSelectedItem();
        return item instanceof Subject ? (Subject) item : null;
    }

    private long selectedTargetMs() {
        int id = binding.chipGroupDuration.getCheckedChipId();
        int minutes;
        if (id == R.id.chip15) minutes = 15;
        else if (id == R.id.chip45) minutes = 45;
        else if (id == R.id.chip60) minutes = 60;
        else if (id == R.id.chipNoLimit) minutes = 0;
        else minutes = 25;
        return minutes * 60_000L;
    }

    private int chipIdForTarget(long target) {
        long minutes = target / 60_000L;
        if (minutes == 15) return R.id.chip15;
        if (minutes == 45) return R.id.chip45;
        if (minutes == 60) return R.id.chip60;
        if (minutes == 0) return R.id.chipNoLimit;
        return R.id.chip25;
    }

    private static long startOfTodayMillis() {
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        return cal.getTimeInMillis();
    }

    /** 1500 → "25:00", 3725 → "1:02:05" */
    private static String formatClock(long totalSeconds) {
        long h = totalSeconds / 3600;
        long m = (totalSeconds % 3600) / 60;
        long s = totalSeconds % 60;
        return h > 0
                ? String.format(Locale.US, "%d:%02d:%02d", h, m, s)
                : String.format(Locale.US, "%02d:%02d", m, s);
    }

    private static String formatDuration(long totalSeconds) {
        return FormatUtils.formatDuration(totalSeconds);
    }
}
