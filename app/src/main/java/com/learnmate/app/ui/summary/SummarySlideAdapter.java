package com.learnmate.app.ui.summary;

import android.content.Context;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.learnmate.app.R;
import com.learnmate.app.databinding.ItemSummarySlideBinding;
import com.learnmate.app.model.Summary;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Renders an AI Summary as a swipeable PPT-style slide deck (Overview, Key Points, Key Terms).
 */
public class SummarySlideAdapter extends RecyclerView.Adapter<SummarySlideAdapter.SlideViewHolder> {

    public static class SlideItem {
        public static final int TYPE_OVERVIEW = 0;
        public static final int TYPE_KEY_POINTS = 1;
        public static final int TYPE_KEY_TERMS = 2;

        final int type;
        final String badge;
        final String title;
        final int startIndex;
        final List<String> bullets;
        final List<Summary.KeyTerm> terms;

        SlideItem(int type, String badge, String title, int startIndex,
                  List<String> bullets, List<Summary.KeyTerm> terms) {
            this.type = type;
            this.badge = badge;
            this.title = title;
            this.startIndex = startIndex;
            this.bullets = bullets != null ? bullets : new ArrayList<>();
            this.terms = terms != null ? terms : new ArrayList<>();
        }
    }

    private final List<SlideItem> slides = new ArrayList<>();

    public void submitSlides(List<SlideItem> newSlides) {
        slides.clear();
        if (newSlides != null) {
            slides.addAll(newSlides);
        }
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public SlideViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemSummarySlideBinding binding = ItemSummarySlideBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false);
        return new SlideViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull SlideViewHolder holder, int position) {
        SlideItem slide = slides.get(position);
        Context ctx = holder.itemView.getContext();

        holder.binding.tvSlideBadge.setText(slide.badge);
        holder.binding.tvSlideTitle.setText(slide.title);
        holder.binding.tvSlideNumber.setText((position + 1) + " / " + slides.size());
        holder.binding.tvSlideFooterHint.setText(
                position < slides.size() - 1 ? "Swipe left for next slide →" : "End of summary deck"
        );

        // Align accent color & badge style with pastel-indigo theme
        if (slide.type == SlideItem.TYPE_OVERVIEW) {
            holder.binding.viewSlideAccent.setBackgroundColor(ContextCompat.getColor(ctx, R.color.primary));
            holder.binding.tvSlideBadge.setBackgroundResource(R.drawable.bg_badge_purple);
            holder.binding.tvSlideBadge.setTextColor(ContextCompat.getColor(ctx, R.color.badge_purple_fg));
        } else if (slide.type == SlideItem.TYPE_KEY_POINTS) {
            holder.binding.viewSlideAccent.setBackgroundColor(ContextCompat.getColor(ctx, R.color.badge_blue_fg));
            holder.binding.tvSlideBadge.setBackgroundResource(R.drawable.bg_badge_blue);
            holder.binding.tvSlideBadge.setTextColor(ContextCompat.getColor(ctx, R.color.badge_blue_fg));
        } else {
            holder.binding.viewSlideAccent.setBackgroundColor(ContextCompat.getColor(ctx, R.color.badge_orange_fg));
            holder.binding.tvSlideBadge.setBackgroundResource(R.drawable.bg_badge_orange);
            holder.binding.tvSlideBadge.setTextColor(ContextCompat.getColor(ctx, R.color.badge_orange_fg));
        }

        holder.binding.slidePointsContainer.removeAllViews();

        if (slide.type == SlideItem.TYPE_KEY_TERMS) {
            for (Summary.KeyTerm kt : slide.terms) {
                holder.binding.slidePointsContainer.addView(createTermCard(ctx, kt));
            }
        } else {
            for (int i = 0; i < slide.bullets.size(); i++) {
                int num = slide.startIndex + i;
                holder.binding.slidePointsContainer.addView(
                        createBulletRow(ctx, slide.type == SlideItem.TYPE_KEY_POINTS ? num : -1, slide.bullets.get(i))
                );
            }
        }
    }

    private LinearLayout createBulletRow(Context ctx, int number, String text) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.TOP);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.bottomMargin = dp(ctx, 12);
        row.setLayoutParams(rowLp);
        row.setBackgroundResource(R.drawable.bg_nav_bar_container);
        row.setPadding(dp(ctx, 12), dp(ctx, 12), dp(ctx, 14), dp(ctx, 12));

        TextView badge = new TextView(ctx);
        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(dp(ctx, 28), dp(ctx, 28));
        badgeLp.rightMargin = dp(ctx, 10);
        badge.setLayoutParams(badgeLp);
        badge.setGravity(Gravity.CENTER);
        badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        badge.setTypeface(null, Typeface.BOLD);
        if (number > 0) {
            badge.setText(String.format(Locale.US, "%02d", number));
            badge.setBackgroundResource(R.drawable.bg_badge_blue);
            badge.setTextColor(ContextCompat.getColor(ctx, R.color.badge_blue_fg));
        } else {
            badge.setText("•");
            badge.setBackgroundResource(R.drawable.bg_badge_purple);
            badge.setTextColor(ContextCompat.getColor(ctx, R.color.badge_purple_fg));
        }

        TextView body = new TextView(ctx);
        body.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        body.setText(text);
        body.setTextColor(ContextCompat.getColor(ctx, R.color.text_primary));
        body.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        body.setLineSpacing(dp(ctx, 3), 1f);

        row.addView(badge);
        row.addView(body);
        return row;
    }

    private LinearLayout createTermCard(Context ctx, Summary.KeyTerm kt) {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(ctx, 12);
        card.setLayoutParams(lp);
        card.setBackgroundResource(R.drawable.bg_nav_bar_container);
        card.setPadding(dp(ctx, 14), dp(ctx, 12), dp(ctx, 14), dp(ctx, 12));

        TextView tvTerm = new TextView(ctx);
        tvTerm.setText(kt.getTerm());
        tvTerm.setTextColor(ContextCompat.getColor(ctx, R.color.primary));
        tvTerm.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        tvTerm.setTypeface(null, Typeface.BOLD);

        TextView tvDef = new TextView(ctx);
        LinearLayout.LayoutParams defLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        defLp.topMargin = dp(ctx, 4);
        tvDef.setLayoutParams(defLp);
        tvDef.setText(kt.getDefinition());
        tvDef.setTextColor(ContextCompat.getColor(ctx, R.color.text_primary));
        tvDef.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        tvDef.setLineSpacing(dp(ctx, 3), 1f);

        card.addView(tvTerm);
        card.addView(tvDef);
        return card;
    }

    private int dp(Context ctx, int value) {
        return (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, ctx.getResources().getDisplayMetrics());
    }

    @Override
    public int getItemCount() {
        return slides.size();
    }

    static class SlideViewHolder extends RecyclerView.ViewHolder {
        final ItemSummarySlideBinding binding;

        SlideViewHolder(ItemSummarySlideBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
