package com.gck.moodtunes;

import android.Manifest;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.AnimationUtils;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Map;

public class MoodSelectionActivity extends AppCompatActivity implements MusicService.PlayerCallback {

    private static final int PERMISSION_REQUEST_CODE = 101;

    private MoodColors.MoodTheme pendingMood;
    private FrameLayout allSongsCardSlot;
    private FrameLayout favoritesCardSlot;
    private LinearLayout moodGridContainer;
    private LinearLayout continueListeningContainer;
    private TextView continueListeningEmpty;
    private LinearLayout bottomNavBar;
    private TextView greetingText;
    private FrameLayout miniPlayerContainer;
    private FrameLayout resumeBannerContainer;

    private MusicService musicService;
    private boolean isBound = false;

    /** Set when a mood is tapped before the service finishes connecting, so we can start it the moment it's ready. */
    private MoodColors.MoodTheme pendingPlayMood;

    /** Guards against re-recording the same song into Continue Listening on every UI refresh. */
    private long lastRecordedSongId = -1;

    private final ServiceConnection connection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            musicService = ((MusicService.LocalBinder) service).getService();
            isBound = true;
            musicService.addCallback(MoodSelectionActivity.this);

            if (pendingPlayMood != null) {
                MoodColors.MoodTheme mood = pendingPlayMood;
                pendingPlayMood = null;
                startPlaybackForMood(mood);
            }

            recordCurrentlyPlayingIfNeeded();
            refreshAll();
            renderMiniPlayer(musicService.getCurrentSong(), musicService.isPlaying());
            maybeShowResumeBanner();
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
        setContentView(R.layout.activity_mood_selection);

        allSongsCardSlot = findViewById(R.id.allSongsCardSlot);
        favoritesCardSlot = findViewById(R.id.favoritesCardSlot);
        moodGridContainer = findViewById(R.id.moodGridContainer);
        continueListeningContainer = findViewById(R.id.continueListeningContainer);
        continueListeningEmpty = findViewById(R.id.continueListeningEmpty);
        bottomNavBar = findViewById(R.id.bottomNavBar);
        greetingText = findViewById(R.id.greetingText);
        miniPlayerContainer = findViewById(R.id.miniPlayerContainer);
        resumeBannerContainer = findViewById(R.id.resumeBannerContainer);

        greetingText.setText(greetingForTimeOfDay());
        findViewById(R.id.settingsBtn).setOnClickListener(v ->
                Toast.makeText(this, "Settings coming soon", Toast.LENGTH_SHORT).show());

        buildBottomNav();
    }

    private String greetingForTimeOfDay() {
        int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        if (hour < 12) return "Good morning \uD83D\uDC4B";
        if (hour < 17) return "Good afternoon \u2600\uFE0F";
        return "Good evening \uD83C\uDF19";
    }

    @Override
    protected void onStart() {
        super.onStart();
        Intent intent = new Intent(this, MusicService.class);
        bindService(intent, connection, Context.BIND_AUTO_CREATE);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshAll();
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (isBound) {
            musicService.removeCallback(this);
            unbindService(connection);
            isBound = false;
        }
        musicService = null;
    }

    private void refreshAll() {
        refreshMoodGrid();
        refreshContinueListening();
    }

    // ---- Bottom nav --------------------------------------------------

    private void buildBottomNav() {
        bottomNavBar.removeAllViews();
        bottomNavBar.addView(buildNavTab("\uD83C\uDFE0", "Home", true));
        bottomNavBar.addView(buildNavTab("\uD83D\uDD0D", "Search", false));
        bottomNavBar.addView(buildNavTab("\uD83D\uDCDA", "Library", false));
        bottomNavBar.addView(buildNavTab("\uD83D\uDC64", "You", false));
    }

    private View buildNavTab(String icon, String label, boolean active) {
        LinearLayout tab = new LinearLayout(this);
        tab.setOrientation(LinearLayout.VERTICAL);
        tab.setGravity(Gravity.CENTER);
        tab.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
        tab.setClickable(true);
        tab.setFocusable(true);
        tab.setBackgroundResource(android.R.color.transparent);

        TextView iconView = new TextView(this);
        iconView.setText(icon);
        iconView.setTextSize(18);
        iconView.setGravity(Gravity.CENTER);
        tab.addView(iconView);

        TextView labelView = new TextView(this);
        labelView.setText(label);
        labelView.setTextSize(11);
        labelView.setTextColor(active ? 0xFF9F5CFF : 0xFF8A8A9E);
        labelView.setGravity(Gravity.CENTER);
        tab.addView(labelView);

        if (!active) {
            tab.setOnClickListener(v -> Toast.makeText(this, label + " coming soon", Toast.LENGTH_SHORT).show());
        }
        return tab;
    }

    // ---- Mood grid -----------------------------------------------------

    private void refreshMoodGrid() {
        allSongsCardSlot.removeAllViews();
        favoritesCardSlot.removeAllViews();
        moodGridContainer.removeAllViews();

        boolean hasPermission = hasAllPermissions();
        Map<String, Integer> songCounts = hasPermission
                ? MusicRepository.getSongCountsByMood(this) : null;

        String playingMood = (isBound && musicService != null && musicService.getCurrentSong() != null)
                ? musicService.getCurrentMood() : null;

        MoodColors.MoodTheme allSongs = MoodColors.getAllSongsTheme();
        Integer allCount = songCounts != null ? songCounts.get(MoodColors.ALL_SONGS_NAME) : null;
        boolean allSongsPlaying = playingMood != null && MoodColors.isAllSongs(playingMood);
        allSongsCardSlot.addView(createHeroCard(allSongs, allCount, allSongsPlaying));

        MoodColors.MoodTheme favorites = MoodColors.getFavoritesTheme();
        Integer favoriteCount = hasPermission ? Favorites.getFavoriteCount(this) : null;
        boolean favoritesPlaying = playingMood != null && MoodColors.isFavorites(playingMood);
        favoritesCardSlot.addView(createHeroCard(favorites, favoriteCount, favoritesPlaying));

        MoodColors.MoodTheme[] moods = MoodColors.getAllMoods();
        for (int i = 0; i < moods.length; i += 2) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rowParams.bottomMargin = dpToPx(12);
            row.setLayoutParams(rowParams);

            row.addView(createGridCard(moods[i], songCounts, playingMood, true));
            if (i + 1 < moods.length) {
                row.addView(createGridCard(moods[i + 1], songCounts, playingMood, false));
            } else {
                // Odd count - keep the row balanced with an invisible spacer.
                View spacer = new View(this);
                spacer.setLayoutParams(new LinearLayout.LayoutParams(0, 0, 1f));
                row.addView(spacer);
            }
            moodGridContainer.addView(row);
        }
    }

    /** Full-width "hero" tile for All Songs, styled like the mockup's featured category. */
    private View createHeroCard(MoodColors.MoodTheme mood, @Nullable Integer count, boolean isPlaying) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setClickable(true);
        card.setFocusable(true);
        card.setPadding(dpToPx(18), dpToPx(18), dpToPx(18), dpToPx(18));

        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{mood.darkColor, mood.primaryColor});
        bg.setCornerRadius(dpToPx(20));
        card.setBackground(bg);

        TextView badge = new TextView(this);
        badge.setText(mood.emoji);
        badge.setTextSize(24);
        badge.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams badgeParams = new LinearLayout.LayoutParams(dpToPx(48), dpToPx(48));
        badgeParams.setMarginEnd(dpToPx(14));
        badge.setLayoutParams(badgeParams);
        badge.setBackground(circleDrawable(0x33FFFFFF));
        card.addView(badge);

        LinearLayout textColumn = new LinearLayout(this);
        textColumn.setOrientation(LinearLayout.VERTICAL);
        textColumn.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView title = new TextView(this);
        title.setText(mood.name);
        title.setTextColor(Color.WHITE);
        title.setTextSize(18);
        title.setTypeface(title.getTypeface(), Typeface.BOLD);
        textColumn.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText(subtitleFor(count, isPlaying));
        subtitle.setTextColor(isPlaying ? Color.WHITE : 0xCCFFFFFF);
        subtitle.setTextSize(13);
        textColumn.addView(subtitle);
        card.addView(textColumn);

        ImageView playDot = new ImageView(this);
        playDot.setImageResource(isPlaying ? R.drawable.ic_pause : R.drawable.ic_play);
        playDot.setColorFilter(mood.darkColor);
        playDot.setBackground(circleDrawable(0xFFFFFFFF));
        LinearLayout.LayoutParams playParams = new LinearLayout.LayoutParams(dpToPx(42), dpToPx(42));
        playDot.setPadding(dpToPx(10), dpToPx(10), dpToPx(10), dpToPx(10));
        playDot.setLayoutParams(playParams);
        card.addView(playDot);

        card.setOnClickListener(v -> onMoodChosen(mood, isPlaying));
        addPressAnimation(card);
        return card;
    }

    private View createGridCard(MoodColors.MoodTheme mood, @Nullable Map<String, Integer> songCounts,
                                 @Nullable String playingMood, boolean isFirstInRow) {
        Integer count = songCounts != null ? songCounts.get(mood.name) : null;
        boolean isPlaying = playingMood != null && playingMood.equalsIgnoreCase(mood.name);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setClickable(true);
        card.setFocusable(true);
        card.setPadding(dpToPx(16), dpToPx(16), dpToPx(16), dpToPx(16));

        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        cardParams.setMarginEnd(isFirstInRow ? dpToPx(6) : 0);
        cardParams.setMarginStart(isFirstInRow ? 0 : dpToPx(6));
        card.setLayoutParams(cardParams);
        card.setMinimumHeight(dpToPx(120));

        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{mood.darkColor, mood.primaryColor});
        bg.setCornerRadius(dpToPx(20));
        card.setBackground(bg);
        card.setAlpha(isPlaying ? 1f : 0.9f);

        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView badge = new TextView(this);
        badge.setText(mood.emoji);
        badge.setTextSize(18);
        badge.setGravity(Gravity.CENTER);
        badge.setLayoutParams(new LinearLayout.LayoutParams(dpToPx(36), dpToPx(36)));
        badge.setBackground(circleDrawable(0x33FFFFFF));
        topRow.addView(badge);

        View spacerTop = new View(this);
        spacerTop.setLayoutParams(new LinearLayout.LayoutParams(0, 0, 1f));
        topRow.addView(spacerTop);

        ImageView playDot = new ImageView(this);
        playDot.setImageResource(isPlaying ? R.drawable.ic_pause : R.drawable.ic_play);
        playDot.setColorFilter(mood.darkColor);
        playDot.setBackground(circleDrawable(0xFFFFFFFF));
        playDot.setPadding(dpToPx(8), dpToPx(8), dpToPx(8), dpToPx(8));
        playDot.setLayoutParams(new LinearLayout.LayoutParams(dpToPx(32), dpToPx(32)));
        topRow.addView(playDot);
        card.addView(topRow);

        TextView title = new TextView(this);
        title.setText(mood.name);
        title.setTextColor(Color.WHITE);
        title.setTextSize(16);
        title.setTypeface(title.getTypeface(), Typeface.BOLD);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        titleParams.topMargin = dpToPx(14);
        title.setLayoutParams(titleParams);
        card.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText(subtitleFor(count, isPlaying));
        subtitle.setTextColor(isPlaying ? Color.WHITE : 0xCCFFFFFF);
        subtitle.setTextSize(12);
        subtitle.setTypeface(isPlaying ? Typeface.defaultFromStyle(Typeface.BOLD) : subtitle.getTypeface());
        LinearLayout.LayoutParams subtitleParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        subtitleParams.topMargin = dpToPx(2);
        subtitle.setLayoutParams(subtitleParams);
        card.addView(subtitle);

        card.setOnClickListener(v -> onMoodChosen(mood, isPlaying));
        addPressAnimation(card);
        return card;
    }

    private GradientDrawable circleDrawable(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(color);
        return d;
    }

    private void addPressAnimation(View v) {
        v.setOnTouchListener((view, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    view.animate().scaleX(0.97f).scaleY(0.97f).setDuration(120).start();
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    view.animate().scaleX(1f).scaleY(1f).setDuration(120).start();
                    break;
            }
            return false;
        });
    }

    private String subtitleFor(@Nullable Integer songCount, boolean isPlayingHere) {
        if (isPlayingHere) return "\u25B6 Now playing";
        if (songCount == null) return "Tap to start";
        if (songCount == 0) return "No songs yet";
        return songCount == 1 ? "1 song" : songCount + " songs";
    }

    private int dpToPx(int dp) {
        float density = getResources().getDisplayMetrics().density;
        return Math.round(dp * density);
    }

    // ---- Continue Listening --------------------------------------------

    private void recordCurrentlyPlayingIfNeeded() {
        if (!isBound || musicService == null) return;
        Song song = musicService.getCurrentSong();
        if (song != null && song.getId() != lastRecordedSongId) {
            lastRecordedSongId = song.getId();
            RecentlyPlayed.record(this, musicService.getCurrentMood(), song.getId());
        }
    }

    private void refreshContinueListening() {
        continueListeningContainer.removeAllViews();
        List<RecentlyPlayed.Entry> entries = RecentlyPlayed.getAll(this);
        if (entries.isEmpty() || !hasAllPermissions()) {
            continueListeningEmpty.setVisibility(View.VISIBLE);
            return;
        }
        continueListeningEmpty.setVisibility(View.GONE);
        for (RecentlyPlayed.Entry entry : entries) {
            Song song = MusicRepository.getSongById(this, entry.songId);
            if (song != null) {
                continueListeningContainer.addView(createContinueListeningRow(entry, song));
            }
        }
    }

    private View createContinueListeningRow(RecentlyPlayed.Entry entry, Song song) {
        boolean isCurrentSong = isBound && musicService != null && musicService.getCurrentSong() != null
                && musicService.getCurrentSong().getId() == song.getId();
        boolean isPlaying = isCurrentSong && musicService.isPlaying();

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundResource(R.drawable.bg_mood_card);
        row.setPadding(dpToPx(10), dpToPx(10), dpToPx(14), dpToPx(10));
        row.setClickable(true);
        row.setFocusable(true);

        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rowParams.bottomMargin = dpToPx(8);
        row.setLayoutParams(rowParams);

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
        row.addView(artFrame);
        AlbumArtLoader.load(this, song, bitmap -> {
            if (bitmap != null) art.setImageBitmap(bitmap);
        });

        LinearLayout textColumn = new LinearLayout(this);
        textColumn.setOrientation(LinearLayout.VERTICAL);
        textColumn.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView title = new TextView(this);
        title.setText(song.getTitle());
        title.setTextColor(Color.WHITE);
        title.setTextSize(14);
        title.setMaxLines(1);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        textColumn.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText(song.getArtist() == null ? "Unknown Artist" : song.getArtist());
        subtitle.setTextColor(0x99FFFFFF);
        subtitle.setTextSize(12);
        subtitle.setMaxLines(1);
        subtitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        textColumn.addView(subtitle);
        row.addView(textColumn);

        ImageButton playBtn = new ImageButton(this);
        playBtn.setImageResource(isPlaying ? R.drawable.ic_pause : R.drawable.ic_play);
        playBtn.setColorFilter(Color.WHITE);
        playBtn.setBackground(circleDrawable(MoodColors.findByName(entry.mood).primaryColor));
        playBtn.setPadding(dpToPx(10), dpToPx(10), dpToPx(10), dpToPx(10));
        playBtn.setLayoutParams(new LinearLayout.LayoutParams(dpToPx(38), dpToPx(38)));
        row.addView(playBtn);

        View.OnClickListener startThis = v -> {
            if (isCurrentSong) {
                if (isBound) musicService.togglePlayPause();
            } else {
                playSpecificSong(entry.mood, song);
            }
        };
        row.setOnClickListener(startThis);
        playBtn.setOnClickListener(startThis);
        return row;
    }

    private GradientDrawable circleOrRoundedBg() {
        GradientDrawable d = new GradientDrawable();
        d.setColor(0x33000000);
        d.setCornerRadius(dpToPx(12));
        return d;
    }

    private void playSpecificSong(String moodName, Song song) {
        MoodColors.MoodTheme mood = MoodColors.findByName(moodName);
        List<Song> songs = MusicRepository.getSongsForMood(this, mood.name);
        int startIndex = 0;
        for (int i = 0; i < songs.size(); i++) {
            if (songs.get(i).getId() == song.getId()) {
                startIndex = i;
                break;
            }
        }
        if (songs.isEmpty()) {
            Toast.makeText(this, "That song is no longer available", Toast.LENGTH_SHORT).show();
            return;
        }

        Intent serviceIntent = new Intent(this, MusicService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent);
        } else {
            startService(serviceIntent);
        }
        if (isBound) {
            musicService.setMoodContext(mood.name, mood.primaryColor);
            musicService.loadPlaylist(songs, startIndex);
            refreshAll();
        }
    }

    // ---- Playback plumbing (unchanged behavior from before) ------------

    private void onMoodChosen(MoodColors.MoodTheme mood, boolean isPlayingHere) {
        // Tapping a mood - whether or not it's the one currently playing -
        // always opens the song list with the mini player pinned at the
        // bottom. The full-screen big player is only reachable by tapping
        // the mini player bar itself (see openBigPlayer()).
        pendingMood = mood;
        if (hasAllPermissions()) {
            Intent intent = new Intent(this, PlayerActivity.class);
            intent.putExtra("MOOD", mood.name);
            startActivity(intent);
            overridePendingTransition(R.anim.slide_up_in, R.anim.fade_out_scale);
        } else {
            ActivityCompat.requestPermissions(this, requiredPermissions(), PERMISSION_REQUEST_CODE);
        }
    }

    private void startPlaybackForMood(MoodColors.MoodTheme mood) {
        List<Song> songs = MusicRepository.getSongsForMood(this, mood.name);
        if (songs.isEmpty()) {
            Toast.makeText(this, "No songs in " + mood.name + " yet", Toast.LENGTH_SHORT).show();
            return;
        }

        Intent serviceIntent = new Intent(this, MusicService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent);
        } else {
            startService(serviceIntent);
        }

        musicService.setMoodContext(mood.name, mood.primaryColor);
        musicService.loadPlaylist(songs, 0);
        refreshAll();
    }

    private String[] requiredPermissions() {
        List<String> perms = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 33) {
            perms.add(Manifest.permission.READ_MEDIA_AUDIO);
            perms.add(Manifest.permission.POST_NOTIFICATIONS);
        } else {
            perms.add(Manifest.permission.READ_EXTERNAL_STORAGE);
        }
        return perms.toArray(new String[0]);
    }

    private boolean hasAllPermissions() {
        for (String permission : requiredPermissions()) {
            if (ContextCompat.checkSelfPermission(this, permission) != PackageManager.PERMISSION_GRANTED) {
                return false;
            }
        }
        return true;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                            @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == PERMISSION_REQUEST_CODE && pendingMood != null && hasAllPermissions()) {
            Intent intent = new Intent(this, PlayerActivity.class);
            intent.putExtra("MOOD", pendingMood.name);
            startActivity(intent);
        }
    }

    private void openBigPlayer() {
        if (!isBound || musicService == null || musicService.getCurrentSong() == null) return;
        Intent intent = new Intent(this, NowPlayingActivity.class);
        intent.putExtra("FROM_LIST", true);
        startActivity(intent);
        overridePendingTransition(R.anim.slide_up_in, R.anim.fade_out_scale);
    }

    // ---- Mini-player -------------------------------------------------

    @Override
    public void onSongChanged(Song song, int position) {
        runOnUiThread(() -> {
            recordCurrentlyPlayingIfNeeded();
            renderMiniPlayer(song, isBound && musicService != null && musicService.isPlaying());
            hideResumeBanner();
            refreshAll();
        });
    }

    @Override
    public void onPlaybackStateChanged(boolean isPlaying) {
        runOnUiThread(() -> {
            Song current = isBound && musicService != null ? musicService.getCurrentSong() : null;
            renderMiniPlayer(current, isPlaying);
        });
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

    // ---- Resume-playback banner ---------------------------------------

    /**
     * Called once, right after the service connects. If nothing is loaded
     * yet (fresh app launch, service was fully killed) but a session was
     * saved from last time, offers to pick it back up - mirroring the
     * "Resume playback of X?" prompt VLC shows on launch.
     */
    private void maybeShowResumeBanner() {
        if (!isBound || musicService == null) return;
        if (musicService.getCurrentSong() != null) return; // already playing/loaded - nothing to resume
        if (!hasAllPermissions()) return;

        PlaybackSession.Session session = PlaybackSession.get(this);
        if (session == null) return;

        Song song = MusicRepository.getSongById(this, session.songId);
        if (song == null) {
            // The song itself was deleted/moved since - nothing sensible to resume.
            PlaybackSession.clear(this);
            return;
        }

        resumeBannerContainer.removeAllViews();
        resumeBannerContainer.addView(buildResumeBannerView(session, song));
        resumeBannerContainer.setVisibility(View.VISIBLE);
    }

    private void hideResumeBanner() {
        resumeBannerContainer.setVisibility(View.GONE);
        resumeBannerContainer.removeAllViews();
    }

    private View buildResumeBannerView(PlaybackSession.Session session, Song song) {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dpToPx(20), dpToPx(16), dpToPx(20), dpToPx(16));
        bar.setBackgroundColor(0xFF2A2A2A);

        TextView message = new TextView(this);
        message.setText("Resume playback of " + song.getTitle() + "?");
        message.setTextColor(Color.WHITE);
        message.setTextSize(14);
        message.setMaxLines(2);
        message.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams msgParams = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        msgParams.setMarginEnd(dpToPx(12));
        message.setLayoutParams(msgParams);
        bar.addView(message);

        TextView playAction = new TextView(this);
        playAction.setText("PLAY");
        playAction.setTextColor(0xFFFFA726);
        playAction.setTextSize(14);
        playAction.setTypeface(playAction.getTypeface(), Typeface.BOLD);
        playAction.setPadding(dpToPx(10), dpToPx(8), dpToPx(10), dpToPx(8));
        playAction.setClickable(true);
        playAction.setFocusable(true);
        playAction.setBackground(ContextCompat.getDrawable(this, android.R.drawable.list_selector_background));
        playAction.setOnClickListener(v -> resumeSession(session, song));
        bar.addView(playAction);

        return bar;
    }

    private void resumeSession(PlaybackSession.Session session, Song song) {
        if (!isBound || musicService == null) return;

        MoodColors.MoodTheme mood = MoodColors.findByName(session.mood);
        List<Song> songs = MusicRepository.getSongsForMood(this, session.mood);
        int index = -1;
        for (int i = 0; i < songs.size(); i++) {
            if (songs.get(i).getId() == session.songId) {
                index = i;
                break;
            }
        }
        if (index < 0) {
            // No longer part of that mood's list (moved/reclassified) - just play it on its own.
            songs = new ArrayList<>();
            songs.add(song);
            index = 0;
        }

        Intent serviceIntent = new Intent(this, MusicService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent);
        } else {
            startService(serviceIntent);
        }

        musicService.setMoodContext(mood.name, mood.primaryColor);
        musicService.loadPlaylist(songs, index, session.positionMs);
        hideResumeBanner();
        refreshAll();
    }
}
