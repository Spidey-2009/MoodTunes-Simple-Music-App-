package com.gck.moodtunes;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentSender;
import android.content.ServiceConnection;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.animation.AnimationUtils;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;

import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class PlayerActivity extends AppCompatActivity implements MusicService.PlayerCallback {

    private static final int DELETE_REQUEST_CODE = 7001;

    private MusicService musicService;
    private boolean isBound = false;

    /** The song whose deletion is awaiting the system's confirmation dialog. */
    private Song pendingDeleteSong;

    private MoodColors.MoodTheme mood;

    /** Every song classified into the current mood - the real playback order. */
    private List<Song> masterSongs;
    /** Subset currently shown in the list (narrowed by the search box). */
    private List<Song> displayedSongs;
    private SongAdapter adapter;

    private TextView moodLabel, emptyStateText;
    private TextView moodEmojiBadge, moodSongCount, headerShuffleBtn, downloadBtn;

    private ImageButton bigPlayBtn, backBtn;
    private EditText searchInput;
    private ImageButton clearSearchBtn;
    private ImageButton searchToggleBtn, queueBtn, overflowBtn;

    private View rootLayout;
    private FrameLayout miniPlayerContainer;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable progressRunnable = new Runnable() {
        @Override
        public void run() {
            if (isBound && musicService != null && musicService.isPlaying()) {

            }
            handler.postDelayed(this, 250);
        }
    };

    private final ServiceConnection connection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            MusicService.LocalBinder binder = (MusicService.LocalBinder) service;
            musicService = binder.getService();
            isBound = true;
            musicService.addCallback(PlayerActivity.this);

            Song alreadyPlaying = musicService.getCurrentSong();
            if (alreadyPlaying != null && musicService.isMoodContext(mood.name)) {
                // The service is already playing this mood's playlist - e.g.
                // reopened from the notification, lock screen, or app icon
                // while music kept playing in the background. Just sync the
                // UI to what's already going instead of restarting the song.

            } else {
                musicService.setMoodContext(mood.name, mood.primaryColor);
                musicService.loadPlaylist(masterSongs, 0);
            }
            renderMiniPlayer(
                    musicService.getCurrentSong(),
                    musicService.isPlaying()
            );
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            isBound = false;
            musicService = null;
        }
    };

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_player);

        String moodName = getIntent().getStringExtra("MOOD");
        mood = MoodColors.findByName(moodName == null ? "Happy" : moodName);

        bindViews();
        applyMoodTheme();

        masterSongs = MusicRepository.getSongsForMood(this, mood.name);
        displayedSongs = new ArrayList<>(masterSongs);
        updateSongCountLabel();

        RecyclerView recyclerView = findViewById(R.id.songRecyclerView);
        recyclerView.setLayoutManager(new LinearLayoutManager(this));
        adapter = new SongAdapter(this, displayedSongs, mood.primaryColor,
                position -> {
                    Song chosen = displayedSongs.get(position);
                    int masterIndex = indexInMaster(chosen.getId());
                    if (isBound && masterIndex >= 0) {
                        musicService.loadPlaylist(masterSongs, masterIndex);

                        Intent intent = new Intent(PlayerActivity.this,
                                NowPlayingActivity.class);
                        startActivity(intent);
                    }
                },
                (position, anchor) -> showSongMenu(displayedSongs.get(position), anchor));
        recyclerView.setLayoutAnimation(
                android.view.animation.AnimationUtils.loadLayoutAnimation(this, R.anim.layout_animation_fall_in));
        recyclerView.setAdapter(adapter);
        recyclerView.scheduleLayoutAnimation();


        setupSearch();

        Intent serviceIntent = new Intent(this, MusicService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent);
        } else {
            startService(serviceIntent);
        }
        bindService(serviceIntent, connection, Context.BIND_AUTO_CREATE);
    }

    private int indexInMaster(long songId) {
        for (int i = 0; i < masterSongs.size(); i++) {
            if (masterSongs.get(i).getId() == songId) return i;
        }
        return -1;
    }

    private void bindViews() {
        rootLayout = findViewById(R.id.playerRoot);
        moodLabel = findViewById(R.id.moodLabel);
        moodEmojiBadge = findViewById(R.id.moodEmojiBadge);
        moodSongCount = findViewById(R.id.moodSongCount);
        bigPlayBtn = findViewById(R.id.bigPlayBtn);
        headerShuffleBtn = findViewById(R.id.headerShuffleBtn);
        downloadBtn = findViewById(R.id.downloadBtn);
        backBtn = findViewById(R.id.backBtn);
        emptyStateText = findViewById(R.id.emptyStateText);
        searchInput = findViewById(R.id.searchInput);
        clearSearchBtn = findViewById(R.id.clearSearchBtn);
        searchToggleBtn = findViewById(R.id.searchToggleBtn);
        queueBtn = findViewById(R.id.queueBtn);
        overflowBtn = findViewById(R.id.overflowBtn);
        miniPlayerContainer = findViewById(R.id.miniPlayerContainer);
    }

    private void applyMoodTheme() {
        moodLabel.setText(mood.name);
        moodEmojiBadge.setText(mood.emoji);

        // Keep a small mood-color badge for identity, but the rest of the
        // screen stays plain/neutral (light background, dark text) rather
        // than a full colored gradient takeover.
        GradientDrawable badgeBg = (GradientDrawable) moodEmojiBadge.getBackground().mutate();
        badgeBg.setColor(mood.primaryColor);


        bigPlayBtn.setColorFilter(mood.primaryColor);
    }

    private void updateSongCountLabel() {
        int count = masterSongs.size();
        moodSongCount.setText((count == 1 ? "1 song" : count + " songs") + " \u00b7 Tap to play");
    }

    private void setupSearch() {
        searchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                clearSearchBtn.setVisibility(s.length() > 0 ? View.VISIBLE : View.GONE);
                filterSongs(s.toString());
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        clearSearchBtn.setOnClickListener(v -> searchInput.setText(""));
    }

    private void filterSongs(String query) {
        String needle = query.trim().toLowerCase(Locale.getDefault());
        displayedSongs.clear();
        if (needle.isEmpty()) {
            displayedSongs.addAll(masterSongs);
        } else {
            for (Song song : masterSongs) {
                boolean titleMatch = song.getTitle() != null
                        && song.getTitle().toLowerCase(Locale.getDefault()).contains(needle);
                boolean artistMatch = song.getArtist() != null
                        && song.getArtist().toLowerCase(Locale.getDefault()).contains(needle);
                if (titleMatch || artistMatch) displayedSongs.add(song);
            }
        }
        adapter.notifyDataSetChanged();
        if (isBound) adapter.setPlayingPositionForSongId(getCurrentPlayingId());
        emptyStateText.setVisibility(displayedSongs.isEmpty() && !masterSongs.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private long getCurrentPlayingId() {
        Song current = musicService != null ? musicService.getCurrentSong() : null;
        return current != null ? current.getId() : -1;
    }

    private Song getCurrentPlayingSong() {
        return musicService != null ? musicService.getCurrentSong() : null;
    }

    private void showOverflowMenu(View anchor) {
        PopupMenu popup = new PopupMenu(this, anchor);
        popup.getMenu().add("Shuffle all");
        popup.getMenu().add("Song info");
        popup.getMenu().add("Back to moods");
        popup.setOnMenuItemClickListener(item -> {
            String title = item.getTitle().toString();
            switch (title) {
                case "Shuffle all":
                    if (isBound && !musicService.isShuffleOn()) {
                        musicService.toggleShuffle();
                    }
                    Toast.makeText(this, "Shuffle on", Toast.LENGTH_SHORT).show();
                    return true;
                case "Song info":
                    Song current = getCurrentPlayingSong();
                    if (current != null) {
                        String album = current.getAlbum() == null ? "Unknown album" : current.getAlbum();
                        Toast.makeText(this, current.getTitle() + " - " + album, Toast.LENGTH_LONG).show();
                    } else {
                        Toast.makeText(this, "Nothing is playing right now", Toast.LENGTH_SHORT).show();
                    }
                    return true;
                case "Back to moods":
                    finish();
                    return true;
                default:
                    return false;
            }
        });
        popup.show();
    }

    private static final String MENU_ITEM_DELETE = "Delete permanently";

    private void showSongMenu(Song song, View anchor) {
        PopupMenu popup = new PopupMenu(this, anchor);
        popup.getMenu().add("Move to mood:");
        popup.getMenu().getItem(0).setEnabled(false);
        for (MoodColors.MoodTheme candidate : MoodColors.getAllMoods()) {
            popup.getMenu().add(candidate.name);
        }
        popup.getMenu().add(MENU_ITEM_DELETE);

        popup.setOnMenuItemClickListener(item -> {
            String title = item.getTitle().toString();
            if (MENU_ITEM_DELETE.equals(title)) {
                confirmDelete(song);
                return true;
            }
            String chosenMood = title;
            MoodClassifier.setOverride(this, song.getId(), chosenMood);
            Toast.makeText(this, "Moved \"" + song.getTitle() + "\" to " + chosenMood, Toast.LENGTH_SHORT).show();

            if (!MoodColors.isAllSongs(mood.name) && !MoodColors.isFavorites(mood.name)
                    && !chosenMood.equalsIgnoreCase(mood.name)) {
                // No longer belongs in this mood's list - drop it from view.
                masterSongs.remove(song);
                displayedSongs.remove(song);
                adapter.notifyDataSetChanged();
                emptyStateText.setVisibility(displayedSongs.isEmpty() && !masterSongs.isEmpty() ? View.VISIBLE : View.GONE);
            }
            return true;
        });
        popup.show();
    }

    /**
     * Confirms with the user before doing anything irreversible, then
     * attempts the delete. This permanently removes the audio file from the
     * device, not just from MoodTunes - it can't be undone.
     */
    private void confirmDelete(Song song) {
        new AlertDialog.Builder(this)
                .setTitle("Delete \"" + song.getTitle() + "\"?")
                .setMessage("This permanently deletes the file from your device. This can't be undone.")
                .setPositiveButton("Delete", (dialog, which) -> performDelete(song))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void performDelete(Song song) {
        // If this is the song currently playing, stop first so we're not
        // holding the file open while trying to delete it.
        if (isBound && musicService.getCurrentSong() != null
                && musicService.getCurrentSong().getId() == song.getId()) {
            musicService.pause();
        }

        MusicRepository.DeleteResult result = MusicRepository.deleteSong(this, song);
        if (result.pendingConfirmation != null) {
            // Android 10/11+ requires an explicit user tap in a system dialog
            // before it will actually delete a file. Remember which song
            // this was for so we can update the list once that comes back.
            pendingDeleteSong = song;
            try {
                startIntentSenderForResult(result.pendingConfirmation, DELETE_REQUEST_CODE,
                        null, 0, 0, 0, null);
            } catch (IntentSender.SendIntentException e) {
                Toast.makeText(this, "Couldn't delete \"" + song.getTitle() + "\"", Toast.LENGTH_SHORT).show();
                pendingDeleteSong = null;
            }
        } else if (result.success) {
            removeSongFromLists(song);
            Toast.makeText(this, "Deleted \"" + song.getTitle() + "\"", Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, "Couldn't delete \"" + song.getTitle() + "\"", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == DELETE_REQUEST_CODE) {
            if (resultCode == RESULT_OK && pendingDeleteSong != null) {
                removeSongFromLists(pendingDeleteSong);
                Toast.makeText(this, "Deleted \"" + pendingDeleteSong.getTitle() + "\"", Toast.LENGTH_SHORT).show();
            } else if (pendingDeleteSong != null) {
                Toast.makeText(this, "Delete cancelled", Toast.LENGTH_SHORT).show();
            }
            pendingDeleteSong = null;
        }
    }

    /** Removes a deleted song from both the master and displayed lists, and refreshes the UI. */
    private void removeSongFromLists(Song song) {
        masterSongs.remove(song);
        displayedSongs.remove(song);
        adapter.notifyDataSetChanged();
        if (isBound) adapter.setPlayingPositionForSongId(getCurrentPlayingId());
        emptyStateText.setVisibility(displayedSongs.isEmpty() && !masterSongs.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void renderMiniPlayer(@Nullable Song song, boolean isPlaying) {
        if (song == null) {
            if (miniPlayerContainer.getVisibility() != View.GONE) {
                miniPlayerContainer.animate().translationY(dpToPx(40)).alpha(0f).setDuration(180)
                        .withEndAction(() -> {
                            miniPlayerContainer.setVisibility(View.GONE);
                            miniPlayerContainer.removeAllViews();
                        }).start();
            }
            return;
        }

        boolean wasHidden = miniPlayerContainer.getVisibility() != View.VISIBLE;
        MoodColors.MoodTheme mood = MoodColors.findByName(musicService.getCurrentMood());

        miniPlayerContainer.removeAllViews();
        miniPlayerContainer.addView(buildMiniPlayerView(mood, song, isPlaying));
        miniPlayerContainer.setVisibility(View.VISIBLE);

        if (wasHidden) {
            miniPlayerContainer.setAlpha(0f);
            miniPlayerContainer.setTranslationY(dpToPx(40));
            miniPlayerContainer.animate().alpha(1f).translationY(0f).setDuration(240)
                    .setInterpolator(AnimationUtils.loadInterpolator(this, android.R.interpolator.decelerate_cubic))
                    .start();
        }
    }

    private View buildMiniPlayerView(MoodColors.MoodTheme mood, Song song, boolean isPlaying) {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dpToPx(10), dpToPx(10), dpToPx(14), dpToPx(10));

        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{mood.darkColor, mood.primaryColor, mood.lightColor});
        bg.setCornerRadius(dpToPx(20));
        bar.setBackground(bg);
        bar.setClipToOutline(true);

        FrameLayout artFrame = new FrameLayout(this);
        LinearLayout.LayoutParams artFrameParams = new LinearLayout.LayoutParams(dpToPx(46), dpToPx(46));
        artFrameParams.setMarginEnd(dpToPx(12));
        artFrame.setLayoutParams(artFrameParams);
        artFrame.setBackground(circleOrRoundedBg());
        artFrame.setClipToOutline(true);

        ImageView art = new ImageView(this);
        art.setLayoutParams(new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        art.setImageResource(R.drawable.ic_music_note);
        artFrame.addView(art);
        bar.addView(artFrame);

        AlbumArtLoader.load(this, song, bitmap -> {
            if (bitmap != null) art.setImageBitmap(bitmap);
        });

        LinearLayout textColumn = new LinearLayout(this);
        textColumn.setOrientation(LinearLayout.VERTICAL);
        textColumn.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView titleView = new TextView(this);
        titleView.setText(song.getTitle());
        titleView.setTextColor(Color.WHITE);
        titleView.setTextSize(14);
        titleView.setTypeface(titleView.getTypeface(), Typeface.BOLD);
        titleView.setSingleLine(true);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.MARQUEE);
        titleView.setMarqueeRepeatLimit(-1);
        titleView.setSelected(true);
        textColumn.addView(titleView);

        TextView subtitleView = new TextView(this);
        String artist = song.getArtist() == null ? "Unknown Artist" : song.getArtist();
        subtitleView.setText(artist + " \u00b7 " + mood.name + " Mode");
        subtitleView.setTextColor(0xCCFFFFFF);
        subtitleView.setTextSize(11);
        subtitleView.setSingleLine(true);
        subtitleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        textColumn.addView(subtitleView);

        bar.addView(textColumn);
        ImageButton previous = new ImageButton(this);
        previous.setImageResource(R.drawable.ic_prev);
        previous.setBackground(null);
        previous.setColorFilter(Color.WHITE);
        previous.setLayoutParams(new LinearLayout.LayoutParams(dpToPx(32), dpToPx(32)));
        previous.setOnClickListener(v -> {
            if (isBound) musicService.previous();
        });
        bar.addView(previous);
        ImageButton playPause = new ImageButton(this);
        playPause.setImageResource(isPlaying ? R.drawable.ic_pause : R.drawable.ic_play);
        playPause.setBackground(null);
        playPause.setColorFilter(Color.WHITE);
        LinearLayout.LayoutParams playParams = new LinearLayout.LayoutParams(dpToPx(38), dpToPx(38));
        playParams.setMarginEnd(dpToPx(4));
        playPause.setLayoutParams(playParams);
        playPause.setOnClickListener(v -> {
            if (isBound) musicService.togglePlayPause();
        });
        bar.addView(playPause);
        ImageButton next = new ImageButton(this);
        next.setImageResource(R.drawable.ic_next);
        next.setBackground(null);
        next.setColorFilter(Color.WHITE);
        next.setLayoutParams(new LinearLayout.LayoutParams(dpToPx(32), dpToPx(32)));
        next.setOnClickListener(v -> {
            if (isBound) musicService.next();
        });
        bar.addView(next);
        bar.setOnClickListener(v -> openBigPlayer());
        return bar;
    }
    private GradientDrawable circleOrRoundedBg() {
        GradientDrawable d = new GradientDrawable();
        d.setColor(0x33000000);
        d.setCornerRadius(dpToPx(12));
        return d;
    }
    private int dpToPx(int dp) {
        float density = getResources().getDisplayMetrics().density;
        return Math.round(dp * density);
    }
    private void openBigPlayer() {
        if (!isBound || musicService == null || musicService.getCurrentSong() == null) return;
        Intent intent = new Intent(this, NowPlayingActivity.class);
        intent.putExtra("FROM_LIST", true);
        startActivity(intent);
        overridePendingTransition(R.anim.slide_up_in, R.anim.fade_out_scale);
    }

    @Override
    protected void onStart() {
        super.onStart();
        handler.post(progressRunnable);
    }

    @Override
    protected void onStop() {
        super.onStop();
        handler.removeCallbacks(progressRunnable);
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(R.anim.fade_in_scale, R.anim.slide_down_out);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (isBound) {
            musicService.removeCallback(this);
            unbindService(connection);
            isBound = false;
        }
        // Deliberately NOT stopping the service here - that's what keeps
        // music playing after you leave this screen or switch apps.
    }
    @Override
    public void onSongChanged(Song song, int position) {
        runOnUiThread(() -> {

            if (adapter != null) {
                adapter.setPlayingPositionForSongId(song.getId());
            }

            renderMiniPlayer(
                    song,
                    isBound && musicService != null && musicService.isPlaying()
            );
        });
    }
    @Override
    public void onPlaybackStateChanged(boolean isPlaying) {

        runOnUiThread(() -> {

            Song current = musicService != null
                    ? musicService.getCurrentSong()
                    : null;

            renderMiniPlayer(current, isPlaying);

        });

    }
}

