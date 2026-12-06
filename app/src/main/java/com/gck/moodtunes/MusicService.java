package com.gck.moodtunes;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Binder;
import android.os.Build;
import android.os.IBinder;
import android.support.v4.media.MediaMetadataCompat;
import android.support.v4.media.session.MediaSessionCompat;
import android.support.v4.media.session.PlaybackStateCompat;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.media.app.NotificationCompat.MediaStyle;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Runs independently of any Activity, so playback survives you leaving the
 * app or opening something else (START_STICKY + startForeground).
 *
 * Call handling: rather than asking for phone-state permissions, this uses
 * Android's normal audio-focus system. When a call rings, the Phone app
 * requests audio focus and we get AUDIOFOCUS_LOSS_TRANSIENT -> we pause.
 * When the call ends and focus comes back, we get AUDIOFOCUS_GAIN -> we
 * resume automatically, only if we were actually playing before the call.
 *
 * Headphone handling: also listens for ACTION_AUDIO_BECOMING_NOISY, which
 * Android fires the instant wired headphones are unplugged or a Bluetooth
 * audio device disconnects, and pauses immediately instead of switching to
 * the speaker unannounced.
 */
public class MusicService extends Service implements MediaPlayer.OnCompletionListener,
        MediaPlayer.OnPreparedListener, AudioManager.OnAudioFocusChangeListener {

    public static final String CHANNEL_ID = "moodtunes_playback_channel";
    private static final int NOTIFICATION_ID = 1001;

    public static final String ACTION_PLAY_PAUSE = "com.gck.moodtunes.ACTION_PLAY_PAUSE";
    public static final String ACTION_NEXT = "com.gck.moodtunes.ACTION_NEXT";
    public static final String ACTION_PREV = "com.gck.moodtunes.ACTION_PREV";
    public static final String ACTION_STOP = "com.gck.moodtunes.ACTION_STOP";

    public enum RepeatMode { OFF, ALL, ONE }

    private final IBinder binder = new LocalBinder();

    private MediaPlayer mediaPlayer;
    private AudioManager audioManager;
    private AudioFocusRequest focusRequest;
    private MediaSessionCompat mediaSession;

    private List<Song> playlist = new ArrayList<>();
    private final List<Integer> playOrder = new ArrayList<>();
    private int orderIndex = 0;

    private boolean shuffleOn = false;
    private RepeatMode repeatMode = RepeatMode.OFF;
    private boolean wasPlayingBeforeFocusLoss = false;
    private String currentMood = "Happy";
    private int accentColor = 0xFFFFB300;

    /** Set by loadPlaylist(..., seekToMs) - applied once the track finishes preparing, then cleared. */
    private int pendingSeekMs = -1;

    // Album art for whichever song is current. Loaded async (it comes from
    // decoding the audio file's embedded picture), so it starts null and is
    // filled in - and the notification/lock-screen refreshed - once ready.
    private Bitmap currentArt;
    private long currentArtSongId = -1;

    // Multiple activities can be bound at once (e.g. the song list sitting
    // underneath the big player, or a leftover instance still in the back
    // stack), so every bound listener needs to hear about changes - not just
    // whichever one happened to bind most recently. A single field here used
    // to mean the big player would silently stop getting live updates
    // whenever another screen (re)bound after it, which is why next/previous
    // used to appear "stuck" until you left and reopened the screen.
    private final java.util.Set<PlayerCallback> callbacks = new java.util.LinkedHashSet<>();

    // Pauses playback the instant headphones are unplugged or a Bluetooth
    // audio device disconnects, instead of blasting out of the speaker.
    private final BroadcastReceiver noisyAudioReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent.getAction())) {
                pause();
            }
        }
    };
    private boolean noisyReceiverRegistered = false;

    public interface PlayerCallback {
        void onSongChanged(Song song, int position);
        void onPlaybackStateChanged(boolean isPlaying);
    }

    public class LocalBinder extends Binder {
        MusicService getService() {
            return MusicService.this;
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        audioManager = (AudioManager) getSystemService(AUDIO_SERVICE);

        mediaSession = new MediaSessionCompat(this, "MoodTunesSession");
        mediaSession.setCallback(new MediaSessionCompat.Callback() {
            @Override public void onPlay() { resume(); }
            @Override public void onPause() { pause(); }
            @Override public void onSkipToNext() { next(); }
            @Override public void onSkipToPrevious() { previous(); }
            @Override
            public void onSeekTo(long pos) {
                seekTo((int) pos);
            }
            @Override public void onStop() { stopSelfPlayback(); }
        });
        mediaSession.setActive(true);

        registerReceiver(noisyAudioReceiver, new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
        noisyReceiverRegistered = true;

        createNotificationChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && intent.getAction() != null) {
            switch (intent.getAction()) {
                case ACTION_PLAY_PAUSE:
                    togglePlayPause();
                    break;
                case ACTION_NEXT:
                    next();
                    break;
                case ACTION_PREV:
                    previous();
                    break;
                case ACTION_STOP:
                    stopSelfPlayback();
                    break;
                default:
                    break;
            }
        }
        return START_STICKY;
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return binder;
    }

    /** Registers a listener to receive live playback updates. Safe to call from multiple bound activities at once. */
    public void addCallback(PlayerCallback callback) {
        if (callback != null) callbacks.add(callback);
    }

    /** Unregisters a listener - call this (with the same instance passed to addCallback) when an activity stops/unbinds. */
    public void removeCallback(PlayerCallback callback) {
        callbacks.remove(callback);
    }

    private void notifySongChanged(Song song, int position) {
        for (PlayerCallback cb : new java.util.ArrayList<>(callbacks)) {
            cb.onSongChanged(song, position);
        }
    }

    private void notifyPlaybackStateChanged(boolean isPlaying) {
        for (PlayerCallback cb : new java.util.ArrayList<>(callbacks)) {
            cb.onPlaybackStateChanged(isPlaying);
        }
    }

    public void setMoodContext(String moodName, int accentColor) {
        this.currentMood = moodName;
        this.accentColor = accentColor;
    }

    /** Whether the service is already playing/loaded for the given mood, so callers can avoid restarting playback unnecessarily. */
    public boolean isMoodContext(String moodName) {
        return currentMood != null && currentMood.equalsIgnoreCase(moodName);
    }

    /** The mood whose playlist is currently loaded in the service, if any. */
    public String getCurrentMood() {
        return currentMood;
    }

    public void loadPlaylist(List<Song> songs, int startPosition) {
        loadPlaylist(songs, startPosition, -1);
    }

    /** Same as loadPlaylist(songs, startPosition), but also seeks to seekToMs once the track is ready - used to resume a saved session at the right spot. */
    public void loadPlaylist(List<Song> songs, int startPosition, int seekToMs) {
        playlist = new ArrayList<>(songs);
        buildPlayOrder();
        int idx = playOrder.indexOf(startPosition);
        orderIndex = Math.max(idx, 0);
        pendingSeekMs = seekToMs;
        playCurrent();
    }

    private void buildPlayOrder() {
        playOrder.clear();
        for (int i = 0; i < playlist.size(); i++) playOrder.add(i);
        if (shuffleOn) {
            Collections.shuffle(playOrder, new Random());
        }
    }

    public void toggleShuffle() {
        shuffleOn = !shuffleOn;
        int currentSongIndex = playOrder.isEmpty() ? 0 : playOrder.get(orderIndex);
        buildPlayOrder();
        int found = playOrder.indexOf(currentSongIndex);
        orderIndex = Math.max(found, 0);
    }

    public boolean isShuffleOn() {
        return shuffleOn;
    }

    public void cycleRepeatMode() {
        switch (repeatMode) {
            case OFF:
                repeatMode = RepeatMode.ALL;
                break;
            case ALL:
                repeatMode = RepeatMode.ONE;
                break;
            case ONE:
                repeatMode = RepeatMode.OFF;
                break;
        }
    }

    public RepeatMode getRepeatMode() {
        return repeatMode;
    }

    private void playCurrent() {
        if (playlist.isEmpty() || orderIndex < 0 || orderIndex >= playOrder.size()) return;
        if (!requestAudioFocus()) return;

        releasePlayer();

        Song song = playlist.get(playOrder.get(orderIndex));
        try {
            mediaPlayer = new MediaPlayer();
            mediaPlayer.setDataSource(song.getPath());
            mediaPlayer.setOnPreparedListener(this);
            mediaPlayer.setOnCompletionListener(this);
            mediaPlayer.prepareAsync();
        } catch (Exception e) {
            e.printStackTrace();
        }

        // Clear stale art from the previous song immediately, then kick off
        // loading the new song's art in the background. Title/artist are
        // known synchronously so the lock screen and notification panel
        // never show "Unknown song" while art is still decoding.
        currentArt = null;
        currentArtSongId = song.getId();
        updateMetadata(song, null);
        loadArtForCurrentSong(song);

        notifySongChanged(song, playOrder.get(orderIndex));
        startForeground(NOTIFICATION_ID, buildNotification(song, false));
    }

    @Override
    public void onPrepared(MediaPlayer mp) {
        if (pendingSeekMs > 0) {
            mp.seekTo(pendingSeekMs);
            pendingSeekMs = -1;
        }
        mp.start();
        notifyPlaybackStateChanged(true);
        Song song = getCurrentSong();
        if (song != null) startForeground(NOTIFICATION_ID, buildNotification(song, true));
        updatePlaybackState(PlaybackStateCompat.STATE_PLAYING);
    }

    /**
     * Loads embedded album art off the main thread and, once ready, pushes
     * it into both the MediaSession metadata (what the lock screen and
     * quick-settings media card read) and the notification's large icon.
     * Guards against a stale callback landing after the user has already
     * skipped to another song.
     */
    private void loadArtForCurrentSong(Song song) {
        AlbumArtLoader.load(this, song, bitmap -> {
            if (song.getId() != currentArtSongId) return; // song changed while we were loading
            currentArt = bitmap;
            updateMetadata(song, bitmap);
            if (mediaPlayer != null) {
                startForeground(NOTIFICATION_ID, buildNotification(song, mediaPlayer.isPlaying()));
            }
        });
    }

    /**
     * Publishes the current song's title, artist, duration, and album art to
     * the MediaSession. This is what lock-screen media controls and the
     * notification-shade "media card" actually read from - setting only the
     * NotificationCompat title/text (as before) isn't enough on most
     * launchers/OEM skins, which is why they showed "Unknown song".
     */
    private void updateMetadata(Song song, Bitmap art) {
        MediaMetadataCompat.Builder builder = new MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, song.getTitle())
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST,
                        song.getArtist() == null ? "Unknown Artist" : song.getArtist())
                .putString(MediaMetadataCompat.METADATA_KEY_ALBUM_ARTIST,
                        song.getArtist() == null ? "Unknown Artist" : song.getArtist())
                .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, song.getDuration());
        if (art != null) {
            builder.putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, art);
        }
        mediaSession.setMetadata(builder.build());
    }

    @Override
    public void onCompletion(MediaPlayer mp) {
        if (repeatMode == RepeatMode.ONE) {
            playCurrent();
            return;
        }
        if (advanceIndex()) {
            playCurrent();
        } else {
            notifyPlaybackStateChanged(false);
        }
    }

    private boolean advanceIndex() {
        if (orderIndex < playOrder.size() - 1) {
            orderIndex++;
            return true;
        }
        if (repeatMode == RepeatMode.ALL) {
            if (shuffleOn) buildPlayOrder();
            orderIndex = 0;
            return true;
        }
        return false;
    }

    public void next() {
        if (!advanceIndex()) {
            orderIndex = 0;
        }
        playCurrent();
    }

    public void previous() {
        if (mediaPlayer != null && mediaPlayer.getCurrentPosition() > 3000) {
            mediaPlayer.seekTo(0);
            return;
        }
        orderIndex = orderIndex > 0 ? orderIndex - 1 : Math.max(playOrder.size() - 1, 0);
        playCurrent();
    }

    public void togglePlayPause() {
        if (mediaPlayer == null) return;
        if (mediaPlayer.isPlaying()) {
            pause();
        } else {
            resume();
        }
    }

    public void pause() {
        if (mediaPlayer != null && mediaPlayer.isPlaying()) {
            mediaPlayer.pause();
            notifyPlaybackStateChanged(false);
            Song song = getCurrentSong();
            if (song != null) startForeground(NOTIFICATION_ID, buildNotification(song, false));
            updatePlaybackState(PlaybackStateCompat.STATE_PAUSED);
            saveSessionIfPossible();
        }
    }

    public void resume() {
        if (mediaPlayer != null && !mediaPlayer.isPlaying()) {
            if (!requestAudioFocus()) return;
            mediaPlayer.start();
            notifyPlaybackStateChanged(true);
            Song song = getCurrentSong();
            if (song != null) startForeground(NOTIFICATION_ID, buildNotification(song, true));
            updatePlaybackState(PlaybackStateCompat.STATE_PLAYING);
        }
    }

    public void seekTo(int ms) {
        if (mediaPlayer != null) mediaPlayer.seekTo(ms);
    }

    /** Seeks forward/back by deltaMs (negative to rewind), clamped to the track's bounds. */
    public void seekRelative(int deltaMs) {
        if (mediaPlayer == null) return;
        int target = mediaPlayer.getCurrentPosition() + deltaMs;
        target = Math.max(0, Math.min(target, mediaPlayer.getDuration()));
        mediaPlayer.seekTo(target);
    }

    /** 1-based position of the current song within the active playback queue. */
    public int getQueuePosition() {
        return orderIndex + 1;
    }

    /** Total number of songs in the active playback queue. */
    public int getQueueSize() {
        return playOrder.size();
    }

    public int getCurrentPosition() {
        return mediaPlayer != null ? mediaPlayer.getCurrentPosition() : 0;
    }

    public int getDuration() {
        return mediaPlayer != null ? mediaPlayer.getDuration() : 0;
    }

    public boolean isPlaying() {
        return mediaPlayer != null && mediaPlayer.isPlaying();
    }

    public Song getCurrentSong() {
        if (playlist.isEmpty() || orderIndex < 0 || orderIndex >= playOrder.size()) return null;
        return playlist.get(playOrder.get(orderIndex));
    }

    /** Snapshots "what was playing, and where" so it can be offered back as a resume prompt next launch. */
    private void saveSessionIfPossible() {
        Song song = getCurrentSong();
        if (song == null || mediaPlayer == null) return;
        try {
            PlaybackSession.save(this, currentMood, song.getId(), mediaPlayer.getCurrentPosition());
        } catch (IllegalStateException ignored) {
        }
    }

    private boolean requestAudioFocus() {
        int result;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build();
            focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(attrs)
                    .setOnAudioFocusChangeListener(this)
                    .build();
            result = audioManager.requestAudioFocus(focusRequest);
        } else {
            result = audioManager.requestAudioFocus(
                    this, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
        }
        return result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
    }

    @Override
    public void onAudioFocusChange(int focusChange) {
        switch (focusChange) {
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT:
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK:
                // A call (or another app) is taking over briefly - pause and
                // remember we were playing so we can resume automatically.
                wasPlayingBeforeFocusLoss = isPlaying();
                pause();
                break;
            case AudioManager.AUDIOFOCUS_GAIN:
                if (wasPlayingBeforeFocusLoss) {
                    resume();
                    wasPlayingBeforeFocusLoss = false;
                }
                break;
            case AudioManager.AUDIOFOCUS_LOSS:
                // Another app permanently took over audio - stay paused.
                wasPlayingBeforeFocusLoss = false;
                pause();
                break;
            default:
                break;
        }
    }

    private void updatePlaybackState(int state) {
        PlaybackStateCompat playbackState = new PlaybackStateCompat.Builder()
                .setActions(
                        PlaybackStateCompat.ACTION_PLAY
                                | PlaybackStateCompat.ACTION_PAUSE
                                | PlaybackStateCompat.ACTION_SKIP_TO_NEXT
                                | PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS
                                | PlaybackStateCompat.ACTION_SEEK_TO)
                .setState(state, getCurrentPosition(), 1f)
                .build();
        mediaSession.setPlaybackState(playbackState);
    }

    private Notification buildNotification(Song song, boolean isPlaying) {
        PendingIntent playPauseIntent = servicePendingIntent(ACTION_PLAY_PAUSE);
        PendingIntent nextIntent = servicePendingIntent(ACTION_NEXT);
        PendingIntent prevIntent = servicePendingIntent(ACTION_PREV);

        int playPauseIcon = isPlaying ? R.drawable.ic_pause : R.drawable.ic_play;

        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_music_note)
                .setContentTitle(song.getTitle())
                .setContentText(song.getArtist() == null ? "Unknown Artist" : song.getArtist())
                .setColor(accentColor);

        if (currentArt != null && song.getId() == currentArtSongId) {
            builder.setLargeIcon(currentArt);
        }

        return builder
                .setOnlyAlertOnce(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .addAction(R.drawable.ic_prev, "Previous", prevIntent)
                .addAction(playPauseIcon, "Play/Pause", playPauseIntent)
                .addAction(R.drawable.ic_next, "Next", nextIntent)
                .setStyle(new MediaStyle()
                        .setMediaSession(mediaSession.getSessionToken())
                        .setShowActionsInCompactView(0, 1, 2))
                .setContentIntent(buildContentIntent())
                .build();
    }

    private PendingIntent buildContentIntent() {
        Intent intent = new Intent(this, PlayerActivity.class);
        intent.putExtra("MOOD", currentMood);

        // Plain FLAG_ACTIVITY_NEW_TASK is unreliable here: if the app's task
        // already exists (e.g. you backed out to the mood-picker earlier),
        // Android's documented behavior is to just bring that existing task
        // forward *as it last looked* rather than actually navigating to
        // PlayerActivity - which is exactly the "opens the mood picker
        // instead of the player" bug. TaskStackBuilder builds a proper
        // synthetic back stack (mood picker underneath, player on top) so
        // tapping the notification always lands on the player, with correct
        // back-button behavior, regardless of what the app's task looked
        // like before.
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;
        return androidx.core.app.TaskStackBuilder.create(this)
                .addNextIntentWithParentStack(intent)
                .getPendingIntent(0, flags);
    }

    private PendingIntent servicePendingIntent(String action) {
        Intent intent = new Intent(this, MusicService.class);
        intent.setAction(action);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getService(this, action.hashCode(), intent, flags);
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "MoodTunes Playback", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("Playback controls for MoodTunes");
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) manager.createNotificationChannel(channel);
        }
    }

    /**
     * Fully stops playback: releases the player, drops audio focus, removes
     * the notification, and clears the loaded playlist so getCurrentSong()
     * correctly reports nothing is playing (used by the mini-player's X /
     * dismiss button). Unlike pause, this can't be resumed from where it
     * left off - the next mood tap starts fresh.
     */
    public void stopSelfPlayback() {
        releasePlayer();
        abandonAudioFocus();
        stopForeground(true);
        playlist = new ArrayList<>();
        playOrder.clear();
        orderIndex = 0;
        currentArt = null;
        currentArtSongId = -1;
        PlaybackSession.clear(this);
        notifyPlaybackStateChanged(false);
        stopSelf();
    }

    private void releasePlayer() {
        if (mediaPlayer != null) {
            try {
                mediaPlayer.stop();
            } catch (IllegalStateException ignored) {
            }
            mediaPlayer.release();
            mediaPlayer = null;
        }
    }

    private void abandonAudioFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (focusRequest != null) audioManager.abandonAudioFocusRequest(focusRequest);
        } else {
            audioManager.abandonAudioFocus(this);
        }
    }

    @Override
    public void onDestroy() {
        saveSessionIfPossible();
        releasePlayer();
        abandonAudioFocus();
        mediaSession.release();
        if (noisyReceiverRegistered) {
            unregisterReceiver(noisyAudioReceiver);
            noisyReceiverRegistered = false;
        }
        super.onDestroy();
    }
}
