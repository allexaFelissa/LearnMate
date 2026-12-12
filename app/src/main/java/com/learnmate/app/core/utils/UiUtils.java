package com.learnmate.app.core.utils;

import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.content.res.ResourcesCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.appbar.MaterialToolbar;
import com.learnmate.app.R;
import com.learnmate.app.databinding.IncludeBottomNavBinding;
import com.learnmate.app.ui.dashboard.DashboardActivity;
import com.learnmate.app.ui.material.MyMaterialsActivity;
import com.learnmate.app.ui.progress.ProgressDashboardActivity;
import com.learnmate.app.ui.timer.StudyTimerActivity;

/**
 * Shared UI helpers for edge-to-edge safe insets, bottom navigation, and toolbar setup.
 */
public final class UiUtils {

    public static final int TAB_HOME = 0;
    public static final int TAB_MATERIALS = 1;
    public static final int TAB_PROGRESS = 2;
    public static final int TAB_TIMER = 3;

    private UiUtils() {}

    /**
     * Applies system bar (status bar + navigation bar + IME) padding to the root view
     * so content never overlaps system bars on Android 15+ edge-to-edge devices.
     */
    public static void applySystemBarInsets(View rootView) {
        ViewCompat.setOnApplyWindowInsetsListener(rootView, (v, windowInsets) -> {
            Insets bars = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.ime()
            );
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return WindowInsetsCompat.CONSUMED;
        });
        ViewCompat.requestApplyInsets(rootView);
    }

    /**
     * Applies edge-to-edge insets for screens with a full-bleed purple gradient header
     * so the header extends cleanly behind the status bar while content and bottom bars stay safe.
     */
    public static void applyGradientHeaderInsets(View rootView, View headerView, View bottomView) {
        final int hLeft = headerView.getPaddingLeft();
        final int hTop = headerView.getPaddingTop();
        final int hRight = headerView.getPaddingRight();
        final int hBottom = headerView.getPaddingBottom();

        final int bLeft = bottomView != null ? bottomView.getPaddingLeft() : 0;
        final int bTop = bottomView != null ? bottomView.getPaddingTop() : 0;
        final int bRight = bottomView != null ? bottomView.getPaddingRight() : 0;
        final int bBottom = bottomView != null ? bottomView.getPaddingBottom() : 0;

        ViewCompat.setOnApplyWindowInsetsListener(rootView, (v, windowInsets) -> {
            Insets bars = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.ime()
            );
            headerView.setPadding(
                    hLeft + bars.left,
                    hTop + bars.top,
                    hRight + bars.right,
                    hBottom
            );
            if (bottomView != null) {
                bottomView.setPadding(
                        bLeft + bars.left,
                        bTop,
                        bRight + bars.right,
                        bBottom + bars.bottom
                );
            }
            return WindowInsetsCompat.CONSUMED;
        });
        ViewCompat.requestApplyInsets(rootView);
    }

    /**
     * Configures the shared 4-tab floating bottom navigation bar (Home, Materials, Progress, Timer).
     */
    public static void setupBottomNav(AppCompatActivity activity, IncludeBottomNavBinding nav, int activeTab) {
        styleTab(activity, nav.navHome, nav.ivNavHome, nav.tvNavHome, activeTab == TAB_HOME);
        styleTab(activity, nav.navMaterials, nav.ivNavMaterials, nav.tvNavMaterials, activeTab == TAB_MATERIALS);
        styleTab(activity, nav.navProgress, nav.ivNavProgress, nav.tvNavProgress, activeTab == TAB_PROGRESS);
        styleTab(activity, nav.navTimer, nav.ivNavTimer, nav.tvNavTimer, activeTab == TAB_TIMER);

        nav.navHome.setOnClickListener(v -> {
            if (activeTab != TAB_HOME) {
                switchToTab(activity, DashboardActivity.class, activeTab != TAB_HOME);
            }
        });
        nav.navMaterials.setOnClickListener(v -> {
            if (activeTab != TAB_MATERIALS) {
                switchToTab(activity, MyMaterialsActivity.class, activeTab != TAB_HOME);
            }
        });
        nav.navProgress.setOnClickListener(v -> {
            if (activeTab != TAB_PROGRESS) {
                switchToTab(activity, ProgressDashboardActivity.class, activeTab != TAB_HOME);
            }
        });
        nav.navTimer.setOnClickListener(v -> {
            if (activeTab != TAB_TIMER) {
                switchToTab(activity, StudyTimerActivity.class, activeTab != TAB_HOME);
            }
        });
    }

    private static void styleTab(AppCompatActivity activity, LinearLayout tab, ImageView icon, TextView label, boolean active) {
        int color = ContextCompat.getColor(activity, active ? R.color.text_primary : R.color.text_secondary);
        if (active) {
            tab.setBackgroundResource(R.drawable.bg_nav_tab_active);
            tab.setElevation(4f);
            setFontStyle(label, Typeface.BOLD);
        } else {
            tab.setBackground(null);
            tab.setElevation(0f);
            setFontStyle(label, Typeface.NORMAL);
        }
        icon.setImageTintList(ColorStateList.valueOf(color));
        label.setTextColor(color);
    }

    public static void setFontStyle(TextView view, int style) {
        Typeface lexend = ResourcesCompat.getFont(view.getContext(), R.font.lexend);
        view.setTypeface(lexend, style);
    }

    private static void switchToTab(AppCompatActivity activity, Class<?> target, boolean finishCurrent) {
        Intent intent = new Intent(activity, target);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        activity.startActivity(intent);
        activity.overridePendingTransition(0, 0);
        if (finishCurrent) {
            activity.finish();
        }
    }

    /**
     * Configures a MaterialToolbar as the Activity's ActionBar with an optional back button.
     */
    public static void setupToolbar(AppCompatActivity activity, MaterialToolbar toolbar, String title, boolean showBack) {
        activity.setSupportActionBar(toolbar);
        if (activity.getSupportActionBar() != null) {
            activity.getSupportActionBar().setTitle(title);
            activity.getSupportActionBar().setDisplayHomeAsUpEnabled(showBack);
            activity.getSupportActionBar().setDisplayShowHomeEnabled(showBack);
        }
        if (showBack) {
            toolbar.setNavigationOnClickListener(v -> activity.getOnBackPressedDispatcher().onBackPressed());
        }
    }
}
