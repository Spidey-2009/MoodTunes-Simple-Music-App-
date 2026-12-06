package com.gck.moodtunes;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

/** Remembers the last couple of distinct songs played, most-recent first. */
public class RecentlyPlayed {

    private static final String PREFS_NAME = "recently_played";
    private static final String KEY_ENTRIES = "entries";
    private static final int MAX_ENTRIES = 2;
    private static final String FIELD_SEP = "\u0001";
    private static final String ENTRY_SEP = "\u0002";

    public static class Entry {
        public final String mood;
        public final long songId;

        Entry(String mood, long songId) {
            this.mood = mood;
            this.songId = songId;
        }
    }

    public static void record(Context context, String mood, long songId) {
        List<Entry> entries = getAll(context);
        entries.removeIf(e -> e.songId == songId);
        entries.add(0, new Entry(mood, songId));
        while (entries.size() > MAX_ENTRIES) entries.remove(entries.size() - 1);

        StringBuilder sb = new StringBuilder();
        for (Entry e : entries) {
            if (sb.length() > 0) sb.append(ENTRY_SEP);
            sb.append(e.mood).append(FIELD_SEP).append(e.songId);
        }
        prefs(context).edit().putString(KEY_ENTRIES, sb.toString()).apply();
    }

    public static List<Entry> getAll(Context context) {
        List<Entry> result = new ArrayList<>();
        String raw = prefs(context).getString(KEY_ENTRIES, "");
        if (raw.isEmpty()) return result;
        for (String chunk : raw.split(ENTRY_SEP)) {
            String[] parts = chunk.split(FIELD_SEP);
            if (parts.length == 2) {
                try {
                    result.add(new Entry(parts[0], Long.parseLong(parts[1])));
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return result;
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }
}
