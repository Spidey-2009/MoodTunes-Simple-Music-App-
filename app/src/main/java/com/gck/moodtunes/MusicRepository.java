package com.gck.moodtunes;

import android.app.RecoverableSecurityException;
import android.content.ContentUris;
import android.content.Context;
import android.content.IntentSender;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;

import androidx.annotation.Nullable;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Reads every audio file already indexed by Android's MediaStore, then
 * filters it down to whichever songs MoodClassifier says belong to the
 * requested mood (see MoodClassifier for the priority order it uses:
 * manual tag > mood folder > genre tag > stable fallback bucket).
 *
 * Every mood is guaranteed to show *some* songs even on a library with no
 * genre tags or folder structure, because the fallback bucket spreads
 * every song across all moods deterministically - but critically, each
 * mood gets a different subset instead of the entire library.
 */
public class MusicRepository {

    public static List<Song> getSongsForMood(Context context, String moodName) {
        List<Song> all = queryAllSongs(context);
        if (MoodColors.isAllSongs(moodName)) return all;

        if (MoodColors.isFavorites(moodName)) {
            java.util.Set<Long> favoriteIds = Favorites.getFavoriteSongIds(context);
            List<Song> favorites = new ArrayList<>();
            for (Song song : all) {
                if (favoriteIds.contains(song.getId())) favorites.add(song);
            }
            return favorites;
        }

        List<Song> matched = new ArrayList<>();
        for (Song song : all) {
            if (moodName.equalsIgnoreCase(MoodClassifier.classify(context, song))) {
                matched.add(song);
            }
        }
        return matched;
    }

    @Nullable
    public static Song getSongById(Context context, long songId) {
        for (Song song : queryAllSongs(context)) {
            if (song.getId() == songId) return song;
        }
        return null;
    }

    /**
     * Counts how many songs fall into each mood, in a single pass over the
     * library (rather than calling getSongsForMood once per mood, which
     * would re-query MediaStore every time). Used by the mood selection
     * screen to show "N songs" under each mood.
     */
    public static java.util.Map<String, Integer> getSongCountsByMood(Context context) {
        java.util.Map<String, Integer> counts = new java.util.HashMap<>();
        List<Song> all = queryAllSongs(context);
        counts.put(MoodColors.ALL_SONGS_NAME, all.size());
        for (Song song : all) {
            String mood = MoodClassifier.classify(context, song);
            Integer current = counts.get(mood);
            counts.put(mood, current == null ? 1 : current + 1);
        }
        return counts;
    }

    public static List<Song> queryAllSongs(Context context) {
        List<Song> songs = new ArrayList<>();

        Uri collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;

        String[] projection = new String[]{
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.DATA,
                MediaStore.Audio.Media.DURATION,
                MediaStore.Audio.Media.ALBUM_ID,
                MediaStore.Audio.Media.GENRE
        };

        String selection = MediaStore.Audio.Media.IS_MUSIC + " != 0";
        String sortOrder = MediaStore.Audio.Media.TITLE + " ASC";

        try (Cursor cursor = context.getContentResolver()
                .query(collection, projection, selection, null, sortOrder)) {

            if (cursor != null) {
                int idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID);
                int titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE);
                int artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST);
                int albumCol = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM);
                int dataCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA);
                int durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION);
                int albumIdCol = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM_ID);
                int genreCol = cursor.getColumnIndex(MediaStore.Audio.Media.GENRE);

                while (cursor.moveToNext()) {
                    String path = cursor.getString(dataCol);
                    if (path == null) continue;

                    long id = cursor.getLong(idCol);
                    String title = cursor.getString(titleCol);
                    String artist = cursor.getString(artistCol);
                    String album = albumCol >= 0 ? cursor.getString(albumCol) : null;
                    long duration = cursor.getLong(durationCol);
                    long albumId = albumIdCol >= 0 ? cursor.getLong(albumIdCol) : -1;
                    String genre = genreCol >= 0 ? cursor.getString(genreCol) : null;

                    songs.add(new Song(id, title, artist, album, path, duration, albumId, genre));
                }
            }
        }

        return songs;
    }

    /**
     * Result of a delete attempt. On Android 10 and below, deletion either
     * finishes immediately (success = true) or fails outright. On Android
     * 11+, and on Android 10 for files this app doesn't own, the system
     * requires a one-tap user confirmation - in that case success is false
     * but pendingConfirmation is set to an IntentSender the caller must
     * launch with startIntentSenderForResult. Deletion only actually happens
     * once the user approves that system dialog.
     */
    public static class DeleteResult {
        public final boolean success;
        public final IntentSender pendingConfirmation;

        DeleteResult(boolean success, IntentSender pendingConfirmation) {
            this.success = success;
            this.pendingConfirmation = pendingConfirmation;
        }
    }

    /**
     * Permanently deletes a song's audio file from the device (not just from
     * this app's view of the library) and removes it from MediaStore's
     * index. This cannot be undone.
     */
    public static DeleteResult deleteSong(Context context, Song song) {
        Uri songUri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, song.getId());

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // Android 11+: always route through the system batch-delete request.
            // It shows a one-tap confirmation and, once approved, deletes both
            // the MediaStore entry and the underlying file itself.
            android.app.PendingIntent pi = MediaStore.createDeleteRequest(
                    context.getContentResolver(), Collections.singletonList(songUri));
            return new DeleteResult(false, pi.getIntentSender());
        }

        try {
            int rows = context.getContentResolver().delete(songUri, null, null);
            deleteFileQuietly(song.getPath());
            return new DeleteResult(rows > 0, null);
        } catch (RecoverableSecurityException e) {
            // Android 10, file not owned by this app: the system can grant
            // permission via this IntentSender if the user approves.
            return new DeleteResult(false, e.getUserAction().getActionIntent().getIntentSender());
        } catch (SecurityException e) {
            return new DeleteResult(false, null);
        }
    }

    private static void deleteFileQuietly(String path) {
        try {
            File file = new File(path);
            if (file.exists()) file.delete();
        } catch (Exception ignored) {
        }
    }
}
