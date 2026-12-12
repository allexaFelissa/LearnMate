package com.learnmate.app.core.utils;

import androidx.annotation.ColorRes;

import com.learnmate.app.R;

import java.util.Locale;

public final class FormatUtils {
    private FormatUtils() {}

    public static String formatDuration(long totalSeconds) {
        if (totalSeconds < 60) return totalSeconds + " sec";
        long h = totalSeconds / 3600;
        long m = (totalSeconds % 3600) / 60;
        return h > 0 ? h + " h " + m + " min" : m + " min";
    }

    public static String formatPercent(double percent) {
        return String.format(Locale.US, "%.0f%%", percent);
    }

    @ColorRes
    public static int scoreColorRes(double percent) {
        if (percent < 60) return R.color.danger;
        if (percent < 80) return R.color.warning;
        return R.color.success;
    }
}
