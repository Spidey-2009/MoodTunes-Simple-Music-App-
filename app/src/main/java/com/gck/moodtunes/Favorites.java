package com.gck.moodtunes;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Tracks which songs the user has hearted, persisted across app restarts. */
public class Favorites {

    private static final String PREFS_NAME = "favorites";

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static boolean isFavorite(Context context, long songId) {
        return prefs(context).getBoolean(String.valueOf(songId), false);
    }

    public static boolean toggle(Context context, long songId) {
        boolean newValue = !isFavorite(context, songId);
        prefs(context).edit().putBoolean(String.valueOf(songId), newValue).apply();
        return newValue;
    }

    /** Every song id currently marked as a favorite (order not guaranteed). */
    public static Set<Long> getFavoriteSongIds(Context context) {
        Set<Long> ids = new HashSet<>();
        Map<String, ?> all = prefs(context).getAll();
        for (Map.Entry<String, ?> entry : all.entrySet()) {
            if (Boolean.TRUE.equals(entry.getValue())) {
                try {
                    ids.add(Long.parseLong(entry.getKey()));
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return ids;
    }

    /** How many songs are currently favorited. */
    public static int getFavoriteCount(Context context) {
        return getFavoriteSongIds(context).size();
    }
}
