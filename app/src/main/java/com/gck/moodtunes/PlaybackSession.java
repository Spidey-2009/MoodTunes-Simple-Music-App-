package com.gck.moodtunes;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.Nullable;

/**
 * Remembers the mood, song, and playback position MoodTunes was last showing,
 * so that if the app (and its background service) gets fully killed - by the
 * user swiping it away, or the system reclaiming memory - the next time the
 * app is opened it can offer a "Resume playback of X?" prompt instead of
 * silently forgetting where you were, the way VLC does.
 *
 * This is deliberately separate from RecentlyPlayed: RecentlyPlayed is a
 * history list, kept even while nothing is playing. PlaybackSession is a
 * single "where exactly did we leave off" snapshot that gets cleared the
 * moment the user acts on it (resumes or dismisses) or explicitly stops
 * playback, so the prompt doesn't keep reappearing.
 */
public class PlaybackSession {

    private static final String PREFS_NAME = "playback_session";
    private static final String KEY_MOOD = "mood";
    private static final String KEY_SONG_ID = "song_id";
    private static final String KEY_POSITION_MS = "position_ms";

    public static class Session {
        public final String mood;
        public final long songId;
        public final int positionMs;

        Session(String mood, long songId, int positionMs) {
            this.mood = mood;
            this.songId = songId;
            this.positionMs = positionMs;
        }
    }

    public static void save(Context context, String mood, long songId, int positionMs) {
        prefs(context).edit()
                .putString(KEY_MOOD, mood)
                .putLong(KEY_SONG_ID, songId)
                .putInt(KEY_POSITION_MS, positionMs)
                .apply();
    }

    @Nullable
    public static Session get(Context context) {
        SharedPreferences p = prefs(context);
        long songId = p.getLong(KEY_SONG_ID, -1);
        String mood = p.getString(KEY_MOOD, null);
        if (songId < 0 || mood == null) return null;
        return new Session(mood, songId, p.getInt(KEY_POSITION_MS, 0));
    }

    public static void clear(Context context) {
        prefs(context).edit().clear().apply();
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }
}
