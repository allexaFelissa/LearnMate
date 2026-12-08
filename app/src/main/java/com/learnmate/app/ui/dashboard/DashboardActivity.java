package com.learnmate.app.ui.dashboard;

import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.learnmate.app.R;
import com.learnmate.app.core.db.dao.FlashcardDao;
import com.learnmate.app.core.db.dao.MaterialDao;
import com.learnmate.app.core.navigation.NavExtras;
import com.learnmate.app.core.readiness.ReadinessCalculator;
import com.learnmate.app.core.readiness.ReadinessService;
import com.learnmate.app.core.utils.AppExecutors;
import com.learnmate.app.core.utils.UiUtils;
import com.learnmate.app.core.utils.UserSessionManager;
import com.learnmate.app.databinding.ActivityDashboardBinding;
import com.learnmate.app.model.Material;
import com.learnmate.app.ui.auth.LoginActivity;
import com.learnmate.app.ui.flashcard.FlashcardsActivity;
import com.learnmate.app.ui.material.MaterialAdapter;
import com.learnmate.app.ui.material.MaterialDetailActivity;
import com.learnmate.app.ui.material.MyMaterialsActivity;
import com.learnmate.app.ui.progress.ProgressDashboardActivity;
import com.learnmate.app.ui.readiness.StudyReadinessActivity;
import com.learnmate.app.ui.timer.StudyTimerActivity;

import java.util.List;

public class DashboardActivity extends AppCompatActivity {

    private ActivityDashboardBinding binding;
    private MaterialDao materialDao;
    private FlashcardDao flashcardDao;
    private ReadinessService readinessService;
    private MaterialAdapter recentAdapter;
    private long latestMaterialId = -1L;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityDashboardBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        UiUtils.applyGradientHeaderInsets(binding.rootContainer, binding.headerContainer, binding.bottomNav.bottomNavWrapper);
        UiUtils.setupBottomNav(this, binding.bottomNav, UiUtils.TAB_HOME);

        materialDao = new MaterialDao(this);
        flashcardDao = new FlashcardDao(this);
        readinessService = new ReadinessService(this);

        recentAdapter = new MaterialAdapter(material -> {
            Intent intent = new Intent(this, MaterialDetailActivity.class);
            intent.putExtra(NavExtras.EXTRA_MATERIAL_ID, material.getId());
            startActivity(intent);
        });
        binding.rvRecentMaterials.setLayoutManager(new LinearLayoutManager(this));
        binding.rvRecentMaterials.setAdapter(recentAdapter);

        setupClickListeners();
        updateReadinessUi(null);
    }

    private void setupClickListeners() {
        View.OnClickListener openMaterials = v ->
                startActivity(new Intent(this, MyMaterialsActivity.class));
        View.OnClickListener openProgress = v ->
                startActivity(new Intent(this, ProgressDashboardActivity.class));
        View.OnClickListener openReadiness = v ->
                startActivity(new Intent(this, StudyReadinessActivity.class));
        View.OnClickListener openTimer = v ->
                startActivity(new Intent(this, StudyTimerActivity.class));

        // Top header actions
        binding.btnHeaderMenu.setOnClickListener(v -> showAccountMenu());
        binding.btnHeaderNotifications.setOnClickListener(v ->
                Toast.makeText(this, "No new study reminders yet", Toast.LENGTH_SHORT).show());

        // Quick stat cards
        binding.cardStatMaterials.setOnClickListener(openMaterials);
        binding.cardStatFlashcards.setOnClickListener(v -> {
            Intent intent = new Intent(this, FlashcardsActivity.class);
            if (latestMaterialId != -1L) {
                intent.putExtra(NavExtras.EXTRA_MATERIAL_ID, latestMaterialId);
            }
            startActivity(intent);
        });
        binding.cardStatTimer.setOnClickListener(openTimer);

        // Readiness banner chips
        binding.btnBannerReadiness.setOnClickListener(openReadiness);
        binding.btnBannerProgress.setOnClickListener(openProgress);

        // Quick action 2x2 tiles
        binding.btnMyMaterials.setOnClickListener(openMaterials);
        binding.btnProgressPlaceholder.setOnClickListener(openProgress);
        binding.btnReadinessPlaceholder.setOnClickListener(openReadiness);
        binding.btnTimerPlaceholder.setOnClickListener(openTimer);

        // Recent materials add button
        binding.btnAddMaterial.setOnClickListener(openMaterials);
    }

    /**
     * Updates the Study Readiness score and 5-segment progress bar.
     */
    private void updateReadinessUi(ReadinessCalculator.Result readiness) {
        View[] segments = new View[]{
                binding.segReadiness1,
                binding.segReadiness2,
                binding.segReadiness3,
                binding.segReadiness4,
                binding.segReadiness5
        };

        if (readiness == null || !readiness.hasEnoughData) {
            binding.tvReadinessPlaceholder.setText("--%");
            for (View segment : segments) {
                segment.setBackgroundResource(R.drawable.bg_segment_empty);
            }
            return;
        }

        int clamped = Math.max(0, Math.min(100, (int) Math.round(readiness.score)));
        binding.tvReadinessPlaceholder.setText(clamped + "%");
        int filledCount = Math.round((clamped / 100f) * segments.length);
        for (int i = 0; i < segments.length; i++) {
            segments[i].setBackgroundResource(
                    i < filledCount ? R.drawable.bg_segment_filled : R.drawable.bg_segment_empty
            );
        }
    }

    private void showAccountMenu() {
        String username = UserSessionManager.getUsername(this);
        new AlertDialog.Builder(this)
                .setTitle("Signed in as " + username)
                .setItems(new String[]{"My Materials", "Log Out"}, (dialog, which) -> {
                    if (which == 0) {
                        startActivity(new Intent(this, MyMaterialsActivity.class));
                    } else {
                        UserSessionManager.logout(this);
                        Intent intent = new Intent(this, LoginActivity.class);
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                        startActivity(intent);
                        finish();
                    }
                })
                .show();
    }

    @Override
    protected void onResume() {
        super.onResume();
        binding.tvGreeting.setText("Hey, " + UserSessionManager.getUsername(this));
        loadDashboardData();
    }

    private void loadDashboardData() {
        AppExecutors.getInstance().diskIO().execute(() -> {
            int materialCount = materialDao.getMaterialCount();
            int masteredCards = flashcardDao.getTotalMasteredCount();
            int totalCards = flashcardDao.getTotalFlashcardCount();
            List<Material> recent = materialDao.getRecentMaterials(5);
            ReadinessCalculator.Result readiness = readinessService.buildReport(null).result;

            AppExecutors.getInstance().mainThread().execute(() -> {
                latestMaterialId = recent.isEmpty() ? -1L : recent.get(0).getId();
                updateReadinessUi(readiness);
                binding.tvMaterialCount.setText(String.valueOf(materialCount));
                binding.tvMaterialUnit.setText(materialCount == 1 ? "PDF File" : "PDF Files");
                binding.tvFlashcardCount.setText(masteredCards + "/" + totalCards);
                recentAdapter.submitList(recent);
                binding.tvRecentEmpty.setVisibility(recent.isEmpty() ? View.VISIBLE : View.GONE);
            });
        });
    }
}
