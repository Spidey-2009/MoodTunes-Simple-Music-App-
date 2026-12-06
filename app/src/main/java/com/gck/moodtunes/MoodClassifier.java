package com.gck.moodtunes;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Decides which mood a given song belongs to, and lets the user override
 * that decision by hand.
 *
 * Priority order (highest first):
 *   1. A manual mood the user assigned to this exact song (stored in
 *      SharedPreferences, survives app restarts).
 *   2. The folder the file lives in, if it matches a mood name
 *      (e.g. .../Music/Happy/song.mp3) - kept for people who already
 *      organize their library that way.
 *   3. The MediaStore genre tag, mapped to a mood via keyword matching.
 *   4. A stable fallback: songs with no usable genre/folder are spread
 *      evenly across all moods based on a hash of the song id, so the
 *      same song always lands in the same mood and every mood ends up
 *      with a distinct subset instead of the whole library.
 *
 * This means every mood shows a different, consistent set of songs even
 * on a phone that has never been organized into mood folders - and the
 * user can always fix a wrong guess by re-tagging a song from the list.
 */
public class MoodClassifier {

    private static final String PREFS_NAME = "mood_overrides";

    private static final Map<String, String> GENRE_KEYWORDS = new HashMap<>();
    static {
        GENRE_KEYWORDS.put("happy", "Happy");
        GENRE_KEYWORDS.put("pop", "Happy");
        GENRE_KEYWORDS.put("dance", "Happy");
        GENRE_KEYWORDS.put("disco", "Happy");

        GENRE_KEYWORDS.put("sad", "Sad");
        GENRE_KEYWORDS.put("blues", "Sad");
        GENRE_KEYWORDS.put("acoustic", "Sad");
        GENRE_KEYWORDS.put("emo", "Sad");

        GENRE_KEYWORDS.put("calm", "Calm");
        GENRE_KEYWORDS.put("chill", "Calm");
        GENRE_KEYWORDS.put("ambient", "Calm");
        GENRE_KEYWORDS.put("classical", "Calm");
        GENRE_KEYWORDS.put("jazz", "Calm");
        GENRE_KEYWORDS.put("lofi", "Calm");
        GENRE_KEYWORDS.put("lo-fi", "Calm");
        GENRE_KEYWORDS.put("instrumental", "Calm");

        GENRE_KEYWORDS.put("energetic", "Energetic");
        GENRE_KEYWORDS.put("rock", "Energetic");
        GENRE_KEYWORDS.put("metal", "Energetic");
        GENRE_KEYWORDS.put("edm", "Energetic");
        GENRE_KEYWORDS.put("electronic", "Energetic");
        GENRE_KEYWORDS.put("hip hop", "Energetic");
        GENRE_KEYWORDS.put("hip-hop", "Energetic");
        GENRE_KEYWORDS.put("rap", "Energetic");
        GENRE_KEYWORDS.put("workout", "Energetic");

        GENRE_KEYWORDS.put("romantic", "Romantic");
        GENRE_KEYWORDS.put("r&b", "Romantic");
        GENRE_KEYWORDS.put("rnb", "Romantic");
        GENRE_KEYWORDS.put("soul", "Romantic");
        GENRE_KEYWORDS.put("love", "Romantic");

        GENRE_KEYWORDS.put("angry", "Angry");
        GENRE_KEYWORDS.put("punk", "Angry");
        GENRE_KEYWORDS.put("hardcore", "Angry");
        GENRE_KEYWORDS.put("grunge", "Angry");
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    /** Explicitly assign a song to a mood; this always wins from now on. */
    public static void setOverride(Context context, long songId, String moodName) {
        prefs(context).edit().putString(String.valueOf(songId), moodName).apply();
    }

    /** Remove any manual override, reverting to automatic classification. */
    public static void clearOverride(Context context, long songId) {
        prefs(context).edit().remove(String.valueOf(songId)).apply();
    }

    @androidx.annotation.Nullable
    public static String getOverride(Context context, long songId) {
        return prefs(context).getString(String.valueOf(songId), null);
    }

    /** Returns the mood name (matching MoodColors names) this song belongs to. */
    public static String classify(Context context, Song song) {
        String override = getOverride(context, song.getId());
        if (override != null) return override;

        String fromFolder = matchFolder(song.getPath());
        if (fromFolder != null) return fromFolder;

        String fromGenre = matchGenre(song.getGenre());
        if (fromGenre != null) return fromGenre;

        return fallbackBucket(song.getId());
    }

    @androidx.annotation.Nullable
    private static String matchFolder(String path) {
        if (path == null) return null;
        String lower = path.toLowerCase(Locale.ROOT);
        for (MoodColors.MoodTheme mood : MoodColors.getAllMoods()) {
            if (lower.contains("/" + mood.folder.toLowerCase(Locale.ROOT) + "/")) {
                return mood.name;
            }
        }
        return null;
    }

    @androidx.annotation.Nullable
    private static String matchGenre(String genre) {
        if (genre == null || genre.trim().isEmpty()) return null;
        String lower = genre.toLowerCase(Locale.ROOT);
        for (Map.Entry<String, String> entry : GENRE_KEYWORDS.entrySet()) {
            if (lower.contains(entry.getKey())) {
                return entry.getValue();
            }
        }
        return null;
    }

    private static String fallbackBucket(long songId) {
        MoodColors.MoodTheme[] moods = MoodColors.getAllMoods();
        // A simple stable hash so the same song always maps to the same
        // mood, and the distribution is roughly even across moods.
        long hash = songId;
        hash ^= (hash >>> 33);
        hash *= 0xff51afd7ed558ccdL;
        hash ^= (hash >>> 33);
        int index = (int) (Math.abs(hash) % moods.length);
        return moods[index].name;
    }
}
