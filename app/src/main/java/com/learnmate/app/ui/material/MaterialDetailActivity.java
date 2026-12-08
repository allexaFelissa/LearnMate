package com.learnmate.app.ui.material;

import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.learnmate.app.core.db.dao.FlashcardDao;
import com.learnmate.app.core.db.dao.MaterialDao;
import com.learnmate.app.core.db.dao.SummaryDao;
import com.learnmate.app.core.navigation.NavExtras;
import com.learnmate.app.core.utils.AppExecutors;
import com.learnmate.app.core.utils.UiUtils;
import com.learnmate.app.databinding.ActivityMaterialDetailBinding;
import com.learnmate.app.model.Flashcard;
import com.learnmate.app.model.Material;
import com.learnmate.app.model.Summary;
import com.learnmate.app.ui.flashcard.FlashcardsActivity;
import com.learnmate.app.ui.quiz.QuizActivity;
import com.learnmate.app.ui.timer.StudyTimerActivity;
import com.learnmate.app.ui.summary.AiSummaryActivity;

import java.util.List;
import java.util.Locale;

public class MaterialDetailActivity extends AppCompatActivity {

    private ActivityMaterialDetailBinding binding;
    private MaterialDao materialDao;
    private FlashcardDao flashcardDao;
    private SummaryDao summaryDao;
    private long materialId = -1L;
    private Material currentMaterial;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityMaterialDetailBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        UiUtils.applyGradientHeaderInsets(binding.rootContainer, binding.headerContainer, binding.scrollContainer);
        binding.btnBack.setOnClickListener(v -> getOnBackPressedDispatcher().onBackPressed());

        materialDao = new MaterialDao(this);
        flashcardDao = new FlashcardDao(this);
        summaryDao = new SummaryDao(this);

        materialId = getIntent().getLongExtra(NavExtras.EXTRA_MATERIAL_ID, -1L);
        if (materialId == -1L) {
            Toast.makeText(this, "Invalid material ID", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        binding.btnAiSummary.setOnClickListener(v -> openAiSummary());
        binding.cardSummarySnapshot.setOnClickListener(v -> openAiSummary());

        binding.btnFlashcards.setOnClickListener(v -> openFlashcards());
        binding.cardMaterialMastery.setOnClickListener(v -> openFlashcards());

        // Person 2 integration hooks
        binding.btnTakeQuiz.setOnClickListener(v -> {
            Intent intent = new Intent(this, QuizActivity.class);
            intent.putExtra(NavExtras.EXTRA_MATERIAL_ID, materialId);
            startActivity(intent);
        });

        binding.btnStudyTimer.setOnClickListener(v -> {
            Intent intent = new Intent(this, StudyTimerActivity.class);
            intent.putExtra(NavExtras.EXTRA_MATERIAL_ID, materialId);
            startActivity(intent);
        });

        binding.btnDeleteMaterial.setOnClickListener(v -> confirmDelete());
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadMaterial();
    }

    private void openAiSummary() {
        Intent intent = new Intent(this, AiSummaryActivity.class);
        intent.putExtra(NavExtras.EXTRA_MATERIAL_ID, materialId);
        startActivity(intent);
    }

    private void openFlashcards() {
        Intent intent = new Intent(this, FlashcardsActivity.class);
        intent.putExtra(NavExtras.EXTRA_MATERIAL_ID, materialId);
        startActivity(intent);
    }

    private void loadMaterial() {
        AppExecutors.getInstance().diskIO().execute(() -> {
            materialDao.touchLastOpened(materialId);
            Material m = materialDao.getMaterialById(materialId);
            if (m == null) {
                AppExecutors.getInstance().mainThread().execute(() -> {
                    Toast.makeText(this, "Material not found", Toast.LENGTH_SHORT).show();
                    finish();
                });
                return;
            }

            List<Flashcard> cards = flashcardDao.getFlashcardsByMaterial(materialId, false);
            int mastered = 0;
            for (Flashcard c : cards) {
                if (c.isMastered()) mastered++;
            }

            Summary cachedSummary = summaryDao.getSummary(materialId, Summary.STYLE_CONCISE);
            if (cachedSummary == null) {
                cachedSummary = summaryDao.getSummary(materialId, Summary.STYLE_DETAILED);
            }
            if (cachedSummary == null) {
                cachedSummary = summaryDao.getSummary(materialId, Summary.STYLE_EXAM_CHEAT_SHEET);
            }

            final int finalMastered = mastered;
            final int totalCards = cards.size();
            final Summary finalSummary = cachedSummary;

            AppExecutors.getInstance().mainThread().execute(() -> {
                currentMaterial = m;
                binding.tvDetailTitle.setText(m.getTitle());
                String subject = m.getSubjectName() != null ? m.getSubjectName() : "General";
                binding.tvDetailMeta.setText(subject + " • " + m.getPageCount() + " pages");

                // Compute helpful reading stats
                String text = m.getExtractedText() != null ? m.getExtractedText().trim() : "";
                int words = text.isEmpty() ? 0 : text.split("\\s+").length;
                int readMins = Math.max(1, (int) Math.ceil(words / 200.0));

                binding.tvReadTimeValue.setText("~" + readMins + "m");
                binding.tvWordCountValue.setText(formatWordCount(words));
                binding.tvMaterialMasteryValue.setText(finalMastered + "/" + totalCards);

                if (finalSummary != null && finalSummary.getOverview() != null && !finalSummary.getOverview().trim().isEmpty()) {
                    binding.tvSummarySnapshotBadge.setText(formatStyleLabel(finalSummary.getStyle()));
                    binding.tvSummarySnapshotBody.setText(finalSummary.getOverview().trim());
                    binding.tvSummarySnapshotAction.setText("Read Full Summary →");
                } else {
                    binding.tvSummarySnapshotBadge.setText("Not generated");
                    binding.tvSummarySnapshotBody.setText(
                            "Generate an AI Summary to see a quick overview, key points, and key terms for this PDF.");
                    binding.tvSummarySnapshotAction.setText("Generate AI Summary →");
                }
            });
        });
    }

    private String formatWordCount(int words) {
        if (words >= 1000) {
            return String.format(Locale.US, "%.1fk", words / 1000.0);
        }
        return String.valueOf(words);
    }

    private String formatStyleLabel(String style) {
        if (Summary.STYLE_DETAILED.equals(style)) return "Detailed";
        if (Summary.STYLE_EXAM_CHEAT_SHEET.equals(style)) return "Exam Sheet";
        return "Concise";
    }

    private void confirmDelete() {
        new AlertDialog.Builder(this)
                .setTitle("Delete Material?")
                .setMessage("This will permanently delete this PDF along with its cached summaries and flashcards.")
                .setPositiveButton("Delete", (dialog, which) ->
                        AppExecutors.getInstance().diskIO().execute(() -> {
                            materialDao.deleteMaterial(materialId);
                            AppExecutors.getInstance().mainThread().execute(() -> {
                                Toast.makeText(this, "Material deleted", Toast.LENGTH_SHORT).show();
                                finish();
                            });
                        }))
                .setNegativeButton("Cancel", null)
                .show();
    }
}
