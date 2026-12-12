package com.learnmate.app.ui.summary;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Typeface;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.viewpager2.widget.ViewPager2;

import com.learnmate.app.R;
import com.learnmate.app.core.ai.AiCallback;
import com.learnmate.app.core.ai.GeminiClient;
import com.learnmate.app.core.ai.SummaryAiService;
import com.learnmate.app.core.db.dao.MaterialDao;
import com.learnmate.app.core.navigation.NavExtras;
import com.learnmate.app.core.utils.AppExecutors;
import com.learnmate.app.core.utils.UiUtils;
import com.learnmate.app.databinding.ActivityAiSummaryBinding;
import com.learnmate.app.model.Material;
import com.learnmate.app.model.Summary;

import java.util.ArrayList;
import java.util.List;

public class AiSummaryActivity extends AppCompatActivity {

    private static final int POINTS_PER_SLIDE = 3;
    private static final int TERMS_PER_SLIDE = 3;

    private ActivityAiSummaryBinding binding;
    private MaterialDao materialDao;
    private SummaryAiService summaryAiService;
    private SummarySlideAdapter slideAdapter;

    private Material currentMaterial;
    private String currentStyle = Summary.STYLE_CONCISE;
    private String renderedSummaryText = "";
    private int totalSlides = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityAiSummaryBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        UiUtils.applyGradientHeaderInsets(binding.rootContainer, binding.headerContainer, binding.bottomSlideControls);
        binding.btnBack.setOnClickListener(v -> getOnBackPressedDispatcher().onBackPressed());

        materialDao = new MaterialDao(this);
        summaryAiService = new SummaryAiService(this);

        long materialId = getIntent().getLongExtra(NavExtras.EXTRA_MATERIAL_ID, -1L);
        if (materialId == -1L) {
            finish();
            return;
        }

        slideAdapter = new SummarySlideAdapter();
        binding.vpSummarySlides.setAdapter(slideAdapter);
        binding.vpSummarySlides.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override
            public void onPageSelected(int position) {
                updateSlideControls(position);
            }
        });

        binding.btnStyleConcise.setOnClickListener(v -> switchStyle(Summary.STYLE_CONCISE));
        binding.btnStyleDetailed.setOnClickListener(v -> switchStyle(Summary.STYLE_DETAILED));
        binding.btnStyleExam.setOnClickListener(v -> switchStyle(Summary.STYLE_EXAM_CHEAT_SHEET));
        binding.btnRegenerateSummary.setOnClickListener(v -> loadSummary(true));
        binding.btnCopySummary.setOnClickListener(v -> copyToClipboard());

        binding.btnPrevSlide.setOnClickListener(v -> {
            int cur = binding.vpSummarySlides.getCurrentItem();
            if (cur > 0) {
                binding.vpSummarySlides.setCurrentItem(cur - 1, true);
            }
        });

        binding.btnNextSlide.setOnClickListener(v -> {
            int cur = binding.vpSummarySlides.getCurrentItem();
            if (cur < totalSlides - 1) {
                binding.vpSummarySlides.setCurrentItem(cur + 1, true);
            }
        });

        updateStyleTabUi();
        updateSlideControls(0);

        AppExecutors.getInstance().diskIO().execute(() -> {
            Material m = materialDao.getMaterialById(materialId);
            AppExecutors.getInstance().mainThread().execute(() -> {
                if (m == null) {
                    finish();
                    return;
                }
                currentMaterial = m;
                binding.tvSummaryHeader.setText(m.getTitle());
                loadSummary(false);
            });
        });
    }

    private void switchStyle(String style) {
        currentStyle = style;
        updateStyleTabUi();
        loadSummary(false);
    }

    private void updateStyleTabUi() {
        applyTabStyle(binding.btnStyleConcise, Summary.STYLE_CONCISE.equals(currentStyle));
        applyTabStyle(binding.btnStyleDetailed, Summary.STYLE_DETAILED.equals(currentStyle));
        applyTabStyle(binding.btnStyleExam, Summary.STYLE_EXAM_CHEAT_SHEET.equals(currentStyle));
    }

    private void applyTabStyle(TextView tab, boolean selected) {
        if (selected) {
            tab.setBackgroundResource(R.drawable.bg_pill_primary);
            tab.setTextColor(ContextCompat.getColor(this, R.color.on_primary));
            UiUtils.setFontStyle(tab, Typeface.BOLD);
        } else {
            tab.setBackground(null);
            tab.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
            UiUtils.setFontStyle(tab, Typeface.NORMAL);
        }
    }

    private void loadSummary(boolean forceRegenerate) {
        if (currentMaterial == null) return;
        binding.progressSummary.setVisibility(View.VISIBLE);
        binding.tvSummaryStatus.setText(forceRegenerate
                ? "Regenerating slide deck via Gemini..."
                : "Loading slide deck...");

        summaryAiService.getOrGenerateSummary(currentMaterial, currentStyle, forceRegenerate, new AiCallback<Summary>() {
            @Override
            public void onSuccess(Summary summary) {
                binding.progressSummary.setVisibility(View.GONE);
                String modelInfo = GeminiClient.getInstance().getLastUsedModel();
                String suffix = modelInfo.isEmpty() ? "Cached" : "AI • " + modelInfo;
                List<SummarySlideAdapter.SlideItem> slides = buildSlides(summary);
                totalSlides = slides.size();
                slideAdapter.submitSlides(slides);
                binding.vpSummarySlides.setCurrentItem(0, false);
                updateSlideControls(0);

                binding.tvSummaryStatus.setText(totalSlides + " slides • " + suffix);
                renderedSummaryText = formatSummary(summary);
            }

            @Override
            public void onError(String errorMessage) {
                binding.progressSummary.setVisibility(View.GONE);
                binding.tvSummaryStatus.setText("Error: " + errorMessage);
                Toast.makeText(AiSummaryActivity.this, errorMessage, Toast.LENGTH_LONG).show();
            }
        });
    }

    /**
     * Converts a Summary into concise, PPT-style slides (Overview, Key Points chunks, Key Terms chunks).
     */
    private List<SummarySlideAdapter.SlideItem> buildSlides(Summary summary) {
        List<SummarySlideAdapter.SlideItem> slides = new ArrayList<>();

        // Slide 1: Overview broken into short scannable lines
        String overview = summary.getOverview() != null ? summary.getOverview().trim() : "";
        if (!overview.isEmpty()) {
            List<String> overviewBullets = splitIntoShortBullets(overview);
            String title = currentMaterial != null ? currentMaterial.getTitle() : "Overview";
            slides.add(new SummarySlideAdapter.SlideItem(
                    SummarySlideAdapter.SlideItem.TYPE_OVERVIEW,
                    "OVERVIEW",
                    title,
                    1,
                    overviewBullets,
                    null
            ));
        }

        // Slides 2..K: Key Points (3 short points per slide)
        List<String> points = summary.getKeyPoints();
        int pointPages = (int) Math.ceil(points.size() / (double) POINTS_PER_SLIDE);
        for (int p = 0; p < pointPages; p++) {
            int from = p * POINTS_PER_SLIDE;
            int to = Math.min(from + POINTS_PER_SLIDE, points.size());
            List<String> chunk = new ArrayList<>(points.subList(from, to));
            String slideTitle = pointPages > 1
                    ? "Key Takeaways (" + (p + 1) + "/" + pointPages + ")"
                    : "Key Takeaways";
            slides.add(new SummarySlideAdapter.SlideItem(
                    SummarySlideAdapter.SlideItem.TYPE_KEY_POINTS,
                    "KEY POINTS",
                    slideTitle,
                    from + 1,
                    chunk,
                    null
            ));
        }

        // Final Slides: Key Terms (3 terms per slide)
        List<Summary.KeyTerm> terms = summary.getKeyTerms();
        int termPages = (int) Math.ceil(terms.size() / (double) TERMS_PER_SLIDE);
        for (int t = 0; t < termPages; t++) {
            int from = t * TERMS_PER_SLIDE;
            int to = Math.min(from + TERMS_PER_SLIDE, terms.size());
            List<Summary.KeyTerm> chunk = new ArrayList<>(terms.subList(from, to));
            String slideTitle = termPages > 1
                    ? "Key Terms (" + (t + 1) + "/" + termPages + ")"
                    : "Key Terms";
            slides.add(new SummarySlideAdapter.SlideItem(
                    SummarySlideAdapter.SlideItem.TYPE_KEY_TERMS,
                    "KEY TERMS",
                    slideTitle,
                    from + 1,
                    null,
                    chunk
            ));
        }

        return slides;
    }

    private List<String> splitIntoShortBullets(String overview) {
        List<String> bullets = new ArrayList<>();
        String[] sentences = overview.split("(?<=[.!?])\\s+");
        for (String s : sentences) {
            String trimmed = s.trim();
            if (!trimmed.isEmpty()) {
                bullets.add(trimmed);
            }
        }
        if (bullets.isEmpty() && !overview.isEmpty()) {
            bullets.add(overview);
        }
        return bullets;
    }

    private void updateSlideControls(int position) {
        if (totalSlides <= 0) {
            binding.tvSlideCounter.setText("Slide 0 / 0");
            binding.btnPrevSlide.setEnabled(false);
            binding.btnPrevSlide.setAlpha(0.45f);
            binding.btnNextSlide.setEnabled(false);
            binding.btnNextSlide.setAlpha(0.45f);
            binding.slideDotsContainer.removeAllViews();
            return;
        }

        binding.tvSlideCounter.setText("Slide " + (position + 1) + " / " + totalSlides);
        boolean canPrev = position > 0;
        boolean canNext = position < totalSlides - 1;
        binding.btnPrevSlide.setEnabled(canPrev);
        binding.btnPrevSlide.setAlpha(canPrev ? 1f : 0.45f);
        binding.btnNextSlide.setEnabled(canNext);
        binding.btnNextSlide.setAlpha(canNext ? 1f : 0.45f);

        renderDots(position);
    }

    private void renderDots(int activePosition) {
        binding.slideDotsContainer.removeAllViews();
        int dotHeight = dp(6);
        int activeWidth = dp(20);
        int inactiveWidth = dp(6);
        int margin = dp(3);

        for (int i = 0; i < totalSlides; i++) {
            View dot = new View(this);
            boolean active = (i == activePosition);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    active ? activeWidth : inactiveWidth, dotHeight);
            lp.setMargins(margin, 0, margin, 0);
            dot.setLayoutParams(lp);
            dot.setBackgroundResource(active ? R.drawable.bg_pill_primary : R.drawable.bg_nav_bar_container);
            binding.slideDotsContainer.addView(dot);
        }
    }

    private int dp(int value) {
        return (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics());
    }

    private String formatSummary(Summary summary) {
        StringBuilder sb = new StringBuilder();
        sb.append("OVERVIEW\n").append(summary.getOverview()).append("\n\n");

        sb.append("KEY POINTS\n");
        for (String pt : summary.getKeyPoints()) {
            sb.append("• ").append(pt).append("\n");
        }

        if (!summary.getKeyTerms().isEmpty()) {
            sb.append("\nKEY TERMS\n");
            for (Summary.KeyTerm kt : summary.getKeyTerms()) {
                sb.append("• ").append(kt.getTerm()).append(": ").append(kt.getDefinition()).append("\n");
            }
        }
        return sb.toString().trim();
    }

    private void copyToClipboard() {
        if (renderedSummaryText.isEmpty()) return;
        ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard != null) {
            clipboard.setPrimaryClip(ClipData.newPlainText("LearnMate Summary", renderedSummaryText));
            Toast.makeText(this, "Summary copied to clipboard", Toast.LENGTH_SHORT).show();
        }
    }
}
