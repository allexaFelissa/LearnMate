package com.learnmate.app.ui.flashcard;

import android.app.AlertDialog;
import android.os.Bundle;
import android.view.View;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.learnmate.app.R;

import com.learnmate.app.core.ai.AiCallback;
import com.learnmate.app.core.ai.FlashcardAiService;
import com.learnmate.app.core.db.dao.FlashcardDao;
import com.learnmate.app.core.db.dao.MaterialDao;
import com.learnmate.app.core.navigation.NavExtras;
import com.learnmate.app.core.utils.AppExecutors;
import com.learnmate.app.core.utils.UiUtils;
import com.learnmate.app.databinding.ActivityFlashcardsBinding;
import com.learnmate.app.model.Flashcard;
import com.learnmate.app.model.Material;

import java.util.ArrayList;
import java.util.List;

public class FlashcardsActivity extends AppCompatActivity {

    private ActivityFlashcardsBinding binding;
    private MaterialDao materialDao;
    private FlashcardDao flashcardDao;
    private FlashcardAiService flashcardAiService;

    private Material currentMaterial;
    private final List<Flashcard> cards = new ArrayList<>();
    private int currentIndex = 0;
    private boolean showingBack = false;
    private boolean isFlipping = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityFlashcardsBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        UiUtils.applyGradientHeaderInsets(binding.rootContainer, binding.headerContainer, binding.bottomControls);
        binding.btnBack.setOnClickListener(v -> getOnBackPressedDispatcher().onBackPressed());

        materialDao = new MaterialDao(this);
        flashcardDao = new FlashcardDao(this);
        flashcardAiService = new FlashcardAiService(this);

        long materialId = getIntent().getLongExtra(NavExtras.EXTRA_MATERIAL_ID, -1L);

        // Set camera distance so the 3D Y-axis flip looks crisp
        float scale = getResources().getDisplayMetrics().density;
        binding.flashcardView.setCameraDistance(8000f * scale);

        binding.cardInnerLayout.setOnClickListener(v -> flipCurrentCard());

        binding.btnPrevCard.setOnClickListener(v -> {
            if (currentIndex > 0) {
                currentIndex--;
                showingBack = false;
                renderCurrentCard();
            }
        });

        binding.btnNextCard.setOnClickListener(v -> {
            if (currentIndex < cards.size() - 1) {
                currentIndex++;
                showingBack = false;
                renderCurrentCard();
            }
        });

        binding.btnToggleMastered.setOnClickListener(v -> toggleMastered());
        binding.btnDeleteCard.setOnClickListener(v -> deleteCurrentCard());
        binding.btnGenerateCards.setOnClickListener(v -> showGenerateDialog());
        binding.btnAddCard.setOnClickListener(v -> showAddCardDialog());

        AppExecutors.getInstance().diskIO().execute(() -> {
            Material m = materialId != -1L ? materialDao.getMaterialById(materialId) : null;
            if (m == null) {
                List<Material> recent = materialDao.getRecentMaterials(1);
                if (!recent.isEmpty()) {
                    m = recent.get(0);
                }
            }
            final Material resolvedMaterial = m;
            List<Flashcard> saved = resolvedMaterial != null
                    ? flashcardDao.getFlashcardsByMaterial(resolvedMaterial.getId(), false)
                    : new ArrayList<>();
            AppExecutors.getInstance().mainThread().execute(() -> {
                currentMaterial = resolvedMaterial;
                if (resolvedMaterial == null) {
                    binding.tvFlashcardMaterialTitle.setText("No materials uploaded yet");
                    binding.btnGenerateCards.setEnabled(false);
                    binding.btnGenerateCards.setAlpha(0.5f);
                    binding.btnAddCard.setEnabled(false);
                    binding.btnAddCard.setAlpha(0.5f);
                } else {
                    binding.tvFlashcardMaterialTitle.setText(resolvedMaterial.getTitle());
                }
                cards.clear();
                cards.addAll(saved);
                currentIndex = 0;
                showingBack = false;
                renderCurrentCard();
            });
        });
    }

    private void flipCurrentCard() {
        if (cards.isEmpty() || isFlipping) return;
        isFlipping = true;

        binding.flashcardView.animate()
                .rotationY(90f)
                .scaleX(0.95f)
                .scaleY(0.95f)
                .setDuration(150)
                .setInterpolator(new AccelerateInterpolator())
                .withEndAction(() -> {
                    showingBack = !showingBack;
                    renderCurrentCard();
                    binding.flashcardView.setRotationY(-90f);
                    binding.flashcardView.animate()
                            .rotationY(0f)
                            .scaleX(1f)
                            .scaleY(1f)
                            .setDuration(170)
                            .setInterpolator(new DecelerateInterpolator())
                            .withEndAction(() -> isFlipping = false)
                            .start();
                })
                .start();
    }

    private void renderCurrentCard() {
        if (cards.isEmpty()) {
            binding.tvFlashcardProgress.setText("0 / 0 cards");
            binding.tvCardTopic.setVisibility(View.GONE);
            binding.tvCardSideLabel.setVisibility(View.GONE);
            binding.tvCardText.setText("No flashcards yet. Tap 'AI Generate' or 'Manual Card'.");
            binding.flashcardView.setCardBackgroundColor(ContextCompat.getColor(this, R.color.card_bg));
            binding.btnToggleMastered.setEnabled(false);
            binding.btnToggleMastered.setAlpha(0.5f);
            binding.btnDeleteCard.setEnabled(false);
            binding.btnDeleteCard.setAlpha(0.5f);
            return;
        }

        if (currentIndex >= cards.size()) currentIndex = cards.size() - 1;
        Flashcard card = cards.get(currentIndex);

        int masteredCount = 0;
        for (Flashcard c : cards) {
            if (c.isMastered()) masteredCount++;
        }

        binding.tvFlashcardProgress.setText((currentIndex + 1) + " / " + cards.size()
                + "  •  " + masteredCount + " Mastered");
        binding.tvCardSideLabel.setVisibility(View.VISIBLE);
        binding.tvCardSideLabel.setText("Tap to flip");
        binding.tvCardTopic.setVisibility(View.VISIBLE);
        binding.tvCardTopic.setText(card.getTopic() + (card.isMastered() ? "  ✓ Mastered" : ""));
        binding.tvCardText.setText(showingBack ? card.getBackText() : card.getFrontText());

        // Subtle visual shift on flipped side so the state change is immediately clear
        binding.flashcardView.setCardBackgroundColor(ContextCompat.getColor(
                this, showingBack ? R.color.badge_purple_bg : R.color.card_bg));

        binding.btnToggleMastered.setEnabled(true);
        binding.btnToggleMastered.setAlpha(1f);
        binding.btnToggleMastered.setText(card.isMastered() ? "Needs Review" : "Mark Mastered");
        binding.btnDeleteCard.setEnabled(true);
        binding.btnDeleteCard.setAlpha(1f);
    }

    private void toggleMastered() {
        if (cards.isEmpty()) return;
        Flashcard card = cards.get(currentIndex);
        boolean nextState = !card.isMastered();
        card.setMastered(nextState);
        renderCurrentCard();

        AppExecutors.getInstance().diskIO().execute(() ->
                flashcardDao.setMastered(card.getId(), nextState));
    }

    private void deleteCurrentCard() {
        if (cards.isEmpty()) return;
        Flashcard card = cards.remove(currentIndex);
        if (currentIndex >= cards.size() && currentIndex > 0) {
            currentIndex--;
        }
        showingBack = false;
        renderCurrentCard();

        AppExecutors.getInstance().diskIO().execute(() ->
                flashcardDao.deleteFlashcard(card.getId()));
    }

    private void showGenerateDialog() {
        if (currentMaterial == null) return;
        String[] options = {"Generate 5 Cards (Append)", "Generate 10 Cards (Append)", "Regenerate 10 Cards (Replace All)"};
        new AlertDialog.Builder(this)
                .setTitle("AI Flashcards")
                .setItems(options, (dialog, which) -> {
                    int count = (which == 0) ? 5 : 10;
                    boolean replace = (which == 2);
                    binding.progressFlashcards.setVisibility(View.VISIBLE);
                    binding.btnGenerateCards.setEnabled(false);

                    flashcardAiService.generateFlashcards(currentMaterial, count, replace, new AiCallback<List<Flashcard>>() {
                        @Override
                        public void onSuccess(List<Flashcard> result) {
                            binding.progressFlashcards.setVisibility(View.GONE);
                            binding.btnGenerateCards.setEnabled(true);
                            cards.clear();
                            cards.addAll(result);
                            currentIndex = 0;
                            showingBack = false;
                            renderCurrentCard();
                            Toast.makeText(FlashcardsActivity.this, "Flashcards ready!", Toast.LENGTH_SHORT).show();
                        }

                        @Override
                        public void onError(String errorMessage) {
                            binding.progressFlashcards.setVisibility(View.GONE);
                            binding.btnGenerateCards.setEnabled(true);
                            Toast.makeText(FlashcardsActivity.this, errorMessage, Toast.LENGTH_LONG).show();
                        }
                    });
                })
                .show();
    }

    private void showAddCardDialog() {
        if (currentMaterial == null) return;
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        container.setPadding(pad, pad, pad, pad);

        EditText etTopic = new EditText(this);
        etTopic.setHint("Topic (optional)");
        container.addView(etTopic);

        EditText etFront = new EditText(this);
        etFront.setHint("Front (Question / Term)");
        container.addView(etFront);

        EditText etBack = new EditText(this);
        etBack.setHint("Back (Answer / Definition)");
        container.addView(etBack);

        new AlertDialog.Builder(this)
                .setTitle("Add Manual Flashcard")
                .setView(container)
                .setPositiveButton("Add", (dialog, which) -> {
                    String front = etFront.getText().toString().trim();
                    String back = etBack.getText().toString().trim();
                    String topic = etTopic.getText().toString().trim();
                    if (front.isEmpty() || back.isEmpty()) {
                        Toast.makeText(this, "Front and Back are required.", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    Flashcard card = new Flashcard(
                            currentMaterial.getId(),
                            topic.isEmpty() ? "General" : topic,
                            front,
                            back
                    );
                    AppExecutors.getInstance().diskIO().execute(() -> {
                        flashcardDao.insertFlashcard(card);
                        AppExecutors.getInstance().mainThread().execute(() -> {
                            cards.add(card);
                            currentIndex = cards.size() - 1;
                            showingBack = false;
                            renderCurrentCard();
                        });
                    });
                })
                .setNegativeButton("Cancel", null)
                .show();
    }
}
