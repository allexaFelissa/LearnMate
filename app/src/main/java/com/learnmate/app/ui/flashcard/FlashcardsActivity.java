package com.learnmate.app.ui.flashcard;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.AlertDialog;
import android.os.Bundle;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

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

    private static final long FLIP_DURATION_MS = 420L;

    private ActivityFlashcardsBinding binding;
    private MaterialDao materialDao;
    private FlashcardDao flashcardDao;
    private FlashcardAiService flashcardAiService;

    private Material currentMaterial;
    private final List<Flashcard> cards = new ArrayList<>();
    private int currentIndex = 0;
    private boolean showingBack = false;
    private boolean isFlipping = false;
    private float baseCardElevationPx;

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

        // Configure 3D camera distance on both faces so perspective stays crisp
        float density = getResources().getDisplayMetrics().density;
        float cameraDist = 12000f * density;
        binding.cardFront.setCameraDistance(cameraDist);
        binding.cardBack.setCameraDistance(cameraDist);
        baseCardElevationPx = 3f * density;

        View.OnClickListener flipListener = v -> flipCurrentCard();
        binding.frontInnerLayout.setOnClickListener(flipListener);
        binding.backInnerLayout.setOnClickListener(flipListener);

        binding.btnPrevCard.setOnClickListener(v -> {
            if (!isFlipping && currentIndex > 0) {
                currentIndex--;
                showingBack = false;
                resetCardFaces();
                renderCurrentCard();
            }
        });

        binding.btnNextCard.setOnClickListener(v -> {
            if (!isFlipping && currentIndex < cards.size() - 1) {
                currentIndex++;
                showingBack = false;
                resetCardFaces();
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
                resetCardFaces();
                renderCurrentCard();
            });
        });
    }

    /**
     * Smooth 2-face 3D Y-axis flip. Modulates elevation by |cos(angle)| so the shadow
     * fades cleanly to 0 at 90 degrees instead of stretching or snapping.
     */
    private void flipCurrentCard() {
        if (cards.isEmpty() || isFlipping) return;
        isFlipping = true;

        final boolean flippingToBack = !showingBack;
        final View outgoing = flippingToBack ? binding.cardFront : binding.cardBack;
        final View incoming = flippingToBack ? binding.cardBack : binding.cardFront;

        outgoing.setVisibility(View.VISIBLE);
        incoming.setVisibility(View.INVISIBLE);

        // Disable hardware elevation shadow while rotating in 3D so Skia never projects a distorted gray box
        binding.cardFront.setCardElevation(0f);
        binding.cardBack.setCardElevation(0f);

        ValueAnimator animator = ValueAnimator.ofFloat(0f, 180f);
        animator.setDuration(FLIP_DURATION_MS);
        animator.setInterpolator(new AccelerateDecelerateInterpolator());

        animator.addUpdateListener(anim -> {
            float angle = (float) anim.getAnimatedValue();
            float cosFactor = (float) Math.abs(Math.cos(Math.toRadians(angle)));
            // Subtle depth scale dips to 0.94 at 90 degrees so corners never clip
            float scale = 1f - 0.06f * (1f - cosFactor);

            if (angle <= 90f) {
                outgoing.setVisibility(View.VISIBLE);
                incoming.setVisibility(View.INVISIBLE);
                outgoing.setRotationY(angle);
                outgoing.setScaleX(scale);
                outgoing.setScaleY(scale);
            } else {
                outgoing.setVisibility(View.INVISIBLE);
                incoming.setVisibility(View.VISIBLE);
                incoming.setRotationY(angle - 180f);
                incoming.setScaleX(scale);
                incoming.setScaleY(scale);
            }
        });

        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                showingBack = flippingToBack;
                resetCardFaces();
                isFlipping = false;
            }
        });

        animator.start();
    }

    private void resetCardFaces() {
        binding.cardFront.setRotationY(0f);
        binding.cardFront.setScaleX(1f);
        binding.cardFront.setScaleY(1f);
        binding.cardFront.setCardElevation(baseCardElevationPx);

        binding.cardBack.setRotationY(0f);
        binding.cardBack.setScaleX(1f);
        binding.cardBack.setScaleY(1f);
        binding.cardBack.setCardElevation(baseCardElevationPx);

        binding.cardFront.setVisibility(showingBack ? View.INVISIBLE : View.VISIBLE);
        binding.cardBack.setVisibility(showingBack ? View.VISIBLE : View.INVISIBLE);
    }

    private void renderCurrentCard() {
        if (cards.isEmpty()) {
            binding.tvFlashcardProgress.setText("0 / 0 cards");
            binding.tvFrontTopic.setVisibility(View.GONE);
            binding.tvFrontHint.setVisibility(View.GONE);
            binding.tvFrontText.setText("No flashcards yet. Tap 'AI Generate' or 'Manual Card'.");
            binding.cardFront.setVisibility(View.VISIBLE);
            binding.cardBack.setVisibility(View.INVISIBLE);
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

        String topicLabel = card.getTopic() + (card.isMastered() ? "  ✓ Mastered" : "");

        binding.tvFrontHint.setVisibility(View.VISIBLE);
        binding.tvFrontTopic.setVisibility(View.VISIBLE);
        binding.tvFrontTopic.setText(topicLabel);
        binding.tvFrontText.setText(card.getFrontText());

        binding.tvBackHint.setVisibility(View.VISIBLE);
        binding.tvBackTopic.setVisibility(View.VISIBLE);
        binding.tvBackTopic.setText(topicLabel);
        binding.tvBackText.setText(card.getBackText());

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
        if (cards.isEmpty() || isFlipping) return;
        Flashcard card = cards.remove(currentIndex);
        if (currentIndex >= cards.size() && currentIndex > 0) {
            currentIndex--;
        }
        showingBack = false;
        resetCardFaces();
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
                            resetCardFaces();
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
                            resetCardFaces();
                            renderCurrentCard();
                        });
                    });
                })
                .setNegativeButton("Cancel", null)
                .show();
    }
}
