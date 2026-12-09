package com.learnmate.app.core.utils;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Lightweight local session manager storing the signed-in student's username.
 */
public final class UserSessionManager {

    private static final String PREFS_NAME = "learnmate_user_session";
    private static final String KEY_LOGGED_IN = "logged_in";
    private static final String KEY_USERNAME = "username";

    private UserSessionManager() {}

    public static boolean isLoggedIn(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        String username = prefs.getString(KEY_USERNAME, "");
        return prefs.getBoolean(KEY_LOGGED_IN, false) && username != null && !username.trim().isEmpty();
    }

    public static void login(Context context, String username) {
        String clean = username != null ? username.trim() : "Learner";
        if (clean.isEmpty()) clean = "Learner";
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_LOGGED_IN, true)
                .putString(KEY_USERNAME, clean)
                .apply();
    }

    public static String getUsername(Context context) {
        String saved = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_USERNAME, "Learner");
        return (saved == null || saved.trim().isEmpty()) ? "Learner" : saved.trim();
    }

    public static void logout(Context context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .clear()
                .apply();
    }
}
