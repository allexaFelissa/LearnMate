package com.learnmate.app.ui.dashboard;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.learnmate.app.R;
import com.learnmate.app.core.db.dao.FlashcardDao;
import com.learnmate.app.core.db.dao.MaterialDao;
import com.learnmate.app.core.navigation.NavExtras;
import com.learnmate.app.core.readiness.ReadinessCalculator;
import com.learnmate.app.core.readiness.ReadinessService;
import com.learnmate.app.core.utils.AppExecutors;
import com.learnmate.app.databinding.ActivityDashboardBinding;
import com.learnmate.app.model.Material;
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

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityDashboardBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        applyEdgeToEdgeInsets();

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

    private void applyEdgeToEdgeInsets() {
        final int headerTopBase = binding.headerContainer.getPaddingTop();
        final int headerLeftBase = binding.headerContainer.getPaddingLeft();
        final int headerRightBase = binding.headerContainer.getPaddingRight();
        final int headerBottomBase = binding.headerContainer.getPaddingBottom();

        final int navLeftBase = binding.bottomNavWrapper.getPaddingLeft();
        final int navTopBase = binding.bottomNavWrapper.getPaddingTop();
        final int navRightBase = binding.bottomNavWrapper.getPaddingRight();
        final int navBottomBase = binding.bottomNavWrapper.getPaddingBottom();

        ViewCompat.setOnApplyWindowInsetsListener(binding.rootContainer, (v, windowInsets) -> {
            Insets bars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars());
            binding.headerContainer.setPadding(
                    headerLeftBase + bars.left,
                    headerTopBase + bars.top,
                    headerRightBase + bars.right,
                    headerBottomBase
            );
            binding.bottomNavWrapper.setPadding(
                    navLeftBase + bars.left,
                    navTopBase,
                    navRightBase + bars.right,
                    navBottomBase + bars.bottom
            );
            return WindowInsetsCompat.CONSUMED;
        });
        ViewCompat.requestApplyInsets(binding.rootContainer);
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
        binding.btnHeaderMenu.setOnClickListener(openMaterials);
        binding.btnHeaderNotifications.setOnClickListener(v ->
                Toast.makeText(this, "No new study reminders yet", Toast.LENGTH_SHORT).show());
        binding.btnHeaderSearch.setOnClickListener(openMaterials);

        // Quick stat cards
        binding.cardStatMaterials.setOnClickListener(openMaterials);
        binding.cardStatFlashcards.setOnClickListener(openMaterials);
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

        // Bottom navigation bar
        binding.navHome.setOnClickListener(v ->
                binding.rvRecentMaterials.smoothScrollToPosition(0));
        binding.navMaterials.setOnClickListener(openMaterials);
        binding.navProgress.setOnClickListener(openProgress);
        binding.navTimer.setOnClickListener(openTimer);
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

    @Override
    protected void onResume() {
        super.onResume();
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
