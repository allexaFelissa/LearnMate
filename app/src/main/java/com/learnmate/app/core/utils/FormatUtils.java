package com.learnmate.app.core.utils;

import androidx.annotation.ColorRes;

import com.learnmate.app.R;

import java.util.Locale;

/**
 * Shared display formatting for study time and scores (Quiz, Timer, Progress, Readiness).
 */
public final class FormatUtils {
    private FormatUtils() {}

    /** 45 → "45 sec", 1500 → "25 min", 3900 → "1 h 5 min" */
    public static String formatDuration(long totalSeconds) {
        if (totalSeconds < 60) return totalSeconds + " sec";
        long h = totalSeconds / 3600;
        long m = (totalSeconds % 3600) / 60;
        return h > 0 ? h + " h " + m + " min" : m + " min";
    }

    /** 83.333 → "83%" */
    public static String formatPercent(double percent) {
        return String.format(Locale.US, "%.0f%%", percent);
    }

    /** Red under 60, amber under 80, green from 80 (scores on a 0–100 scale). */
    @ColorRes
    public static int scoreColorRes(double percent) {
        if (percent < 60) return R.color.danger;
        if (percent < 80) return R.color.warning;
        return R.color.success;
    }
}
