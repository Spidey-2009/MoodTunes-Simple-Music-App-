package com.gck.moodtunes;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentSender;
import android.content.ServiceConnection;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.view.View;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import java.util.Locale;

/**
 * The full-screen "big player": large album art, waveform scrubber, and
 * transport controls, styled after the reference mockup. Opens assuming
 * something is already playing via MusicService - it displays/controls
 * that rather than starting new playback itself.
 */
public class NowPlayingActivity extends AppCompatActivity implements MusicService.PlayerCallback {

    private static final int DELETE_REQUEST_CODE = 7002;

    private MusicService musicService;
    private boolean isBound = false;

    private TextView npTitle, npArtist, npTimeElapsed, npTimeTotal, npLyricsBody;
    private ImageView npArt, npNoteIcon;
    private WaveformSeekBar npWaveform;
    private ImageButton playPauseBtn, prevBtn, nextBtn, shuffleBtn, repeatBtn, queueBtn;
    private ImageButton favoriteBtn, moreBtn, castBtn, lyricsToggleBtn;
    private LinearLayout lyricsPanel;
    private View rootLayout;

    private long boundArtSongId = -1;
    private Song pendingDeleteSong;

    /** True when this screen was opened by tapping the mini player inside an already-open song list. */
    private boolean fromList = false;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable progressRunnable = new Runnable() {
        @Override
        public void run() {
            if (isBound && musicService != null && musicService.isPlaying() && !npWaveform.isUserTouching()) {
                updateProgress();
            }
            handler.postDelayed(this, 250);
        }
    };

    private final ServiceConnection connection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            musicService = ((MusicService.LocalBinder) service).getService();
            isBound = true;
            musicService.addCallback(NowPlayingActivity.this);
            renderForCurrentSong();
            updateShuffleRepeatIcons();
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
        setContentView(R.layout.activity_now_playing);
        fromList = getIntent().getBooleanExtra("FROM_LIST", false);
        bindViews();
        setupControls();

        Intent serviceIntent = new Intent(this, MusicService.class);
        bindService(serviceIntent, connection, Context.BIND_AUTO_CREATE);
    }

    private void bindViews() {
        rootLayout = findViewById(R.id.nowPlayingRoot);
        npTitle = findViewById(R.id.npTitle);
        npArtist = findViewById(R.id.npArtist);
        npArt = findViewById(R.id.npArt);
        npNoteIcon = findViewById(R.id.npNoteIcon);
        npWaveform = findViewById(R.id.npWaveform);
        npTimeElapsed = findViewById(R.id.npTimeElapsed);
        npTimeTotal = findViewById(R.id.npTimeTotal);
        playPauseBtn = findViewById(R.id.npPlayPauseBtn);
        prevBtn = findViewById(R.id.npPrevBtn);
        nextBtn = findViewById(R.id.npNextBtn);
        shuffleBtn = findViewById(R.id.npShuffleBtn);
        repeatBtn = findViewById(R.id.npRepeatBtn);
        queueBtn = findViewById(R.id.npQueueBtn);
        favoriteBtn = findViewById(R.id.npFavoriteBtn);
        moreBtn = findViewById(R.id.npMoreBtn);
        castBtn = findViewById(R.id.npCastBtn);
        lyricsToggleBtn = findViewById(R.id.npLyricsToggleBtn);
        lyricsPanel = findViewById(R.id.npLyricsPanel);
        npLyricsBody = findViewById(R.id.npLyricsBody);

        findViewById(R.id.collapseBtn).setOnClickListener(v -> finish());
    }

    private void setupControls() {
        playPauseBtn.setOnClickListener(v -> {
            if (isBound) musicService.togglePlayPause();
        });
        nextBtn.setOnClickListener(v -> {
            if (isBound) musicService.next();
        });
        prevBtn.setOnClickListener(v -> {
            if (isBound) musicService.previous();
        });
        shuffleBtn.setOnClickListener(v -> {
            if (isBound) {
                musicService.toggleShuffle();
                updateShuffleRepeatIcons();
            }
        });
        repeatBtn.setOnClickListener(v -> {
            if (isBound) {
                musicService.cycleRepeatMode();
                updateShuffleRepeatIcons();
            }
        });

        // The queue icon is the doorway into the browsable song list - the
        // big player itself stays focused purely on what's playing right now.
        queueBtn.setOnClickListener(v -> {
            if (fromList) {
                // A song list is already sitting underneath us on the back
                // stack - just collapse back down to it instead of pushing
                // a second, duplicate list screen on top.
                finish();
                return;
            }
            if (isBound && musicService.getCurrentMood() != null) {
                Intent intent = new Intent(this, PlayerActivity.class);
                intent.putExtra("MOOD", musicService.getCurrentMood());
                intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
                startActivity(intent);
                finish();
            }
        });

        castBtn.setOnClickListener(v ->
                Toast.makeText(this, "Casting isn't available yet", Toast.LENGTH_SHORT).show());

        lyricsToggleBtn.setOnClickListener(v -> {
            boolean showing = lyricsPanel.getVisibility() == View.VISIBLE;
            lyricsPanel.setVisibility(showing ? View.GONE : View.VISIBLE);
        });

        favoriteBtn.setOnClickListener(v -> {
            Song song = isBound ? musicService.getCurrentSong() : null;
            if (song == null) return;
            boolean nowFavorite = Favorites.toggle(this, song.getId());
            favoriteBtn.setImageResource(nowFavorite ? R.drawable.ic_favorite_filled : R.drawable.ic_favorite_border);
        });

        moreBtn.setOnClickListener(this::showOverflowMenu);

        npWaveform.setOnSeekListener(progressMs -> {
            if (isBound) musicService.seekTo(progressMs);
            npTimeElapsed.setText(formatTime(progressMs));
        });
    }

    /** Combines move-to-mood, delete, and share into one overflow menu. */
    private void showOverflowMenu(View anchor) {
        Song song = isBound ? musicService.getCurrentSong() : null;
        if (song == null) return;

        PopupMenu popup = new PopupMenu(this, anchor);
        popup.getMenu().add("Share");
        popup.getMenu().add("Delete permanently");
        popup.getMenu().add("Move to mood:");
        popup.getMenu().getItem(2).setEnabled(false);
        for (MoodColors.MoodTheme candidate : MoodColors.getAllMoods()) {
            popup.getMenu().add(candidate.name);
        }

        popup.setOnMenuItemClickListener(item -> {
            String title = item.getTitle().toString();
            if ("Share".equals(title)) {
                shareSong(song);
                return true;
            }
            if ("Delete permanently".equals(title)) {
                confirmDelete(song);
                return true;
            }
            MoodClassifier.setOverride(this, song.getId(), title);
            Toast.makeText(this, "Moved \"" + song.getTitle() + "\" to " + title, Toast.LENGTH_SHORT).show();
            return true;
        });
        popup.show();
    }

    private void shareSong(Song song) {
        Intent share = new Intent(Intent.ACTION_SEND);
        share.setType("text/plain");
        String artist = song.getArtist() == null ? "Unknown Artist" : song.getArtist();
        share.putExtra(Intent.EXTRA_TEXT, "Listening to \"" + song.getTitle() + "\" by " + artist);
        startActivity(Intent.createChooser(share, "Share song"));
    }

    private void confirmDelete(Song song) {
        new AlertDialog.Builder(this)
                .setTitle("Delete \"" + song.getTitle() + "\"?")
                .setMessage("This permanently deletes the file from your device. This can't be undone.")
                .setPositiveButton("Delete", (dialog, which) -> performDelete(song))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void performDelete(Song song) {
        if (isBound) musicService.pause();
        MusicRepository.DeleteResult result = MusicRepository.deleteSong(this, song);
        if (result.pendingConfirmation != null) {
            pendingDeleteSong = song;
            try {
                startIntentSenderForResult(result.pendingConfirmation, DELETE_REQUEST_CODE, null, 0, 0, 0, null);
            } catch (IntentSender.SendIntentException e) {
                Toast.makeText(this, "Couldn't delete \"" + song.getTitle() + "\"", Toast.LENGTH_SHORT).show();
                pendingDeleteSong = null;
            }
        } else if (result.success) {
            Toast.makeText(this, "Deleted \"" + song.getTitle() + "\"", Toast.LENGTH_SHORT).show();
            if (isBound) musicService.next();
        } else {
            Toast.makeText(this, "Couldn't delete \"" + song.getTitle() + "\"", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == DELETE_REQUEST_CODE) {
            if (resultCode == RESULT_OK && pendingDeleteSong != null) {
                Toast.makeText(this, "Deleted \"" + pendingDeleteSong.getTitle() + "\"", Toast.LENGTH_SHORT).show();
                if (isBound) musicService.next();
            } else if (pendingDeleteSong != null) {
                Toast.makeText(this, "Delete cancelled", Toast.LENGTH_SHORT).show();
            }
            pendingDeleteSong = null;
        }
    }

    private void updateShuffleRepeatIcons() {
        if (!isBound) return;
        shuffleBtn.setAlpha(musicService.isShuffleOn() ? 1f : 0.4f);

        switch (musicService.getRepeatMode()) {
            case OFF:
                repeatBtn.setAlpha(0.4f);
                repeatBtn.setImageResource(R.drawable.ic_repeat);
                break;
            case ALL:
                repeatBtn.setAlpha(1f);
                repeatBtn.setImageResource(R.drawable.ic_repeat);
                break;
            case ONE:
                repeatBtn.setAlpha(1f);
                repeatBtn.setImageResource(R.drawable.ic_repeat_one);
                break;
        }
    }

    private void updateProgress() {
        int current = musicService.getCurrentPosition();
        int total = musicService.getDuration();
        if (total > 0) {
            npWaveform.setMax(total);
            npWaveform.setProgress(current);
            npTimeElapsed.setText(formatTime(current));
            npTimeTotal.setText(formatTime(total));
        }
    }

    private String formatTime(int millis) {
        int totalSeconds = millis / 1000;
        int minutes = totalSeconds / 60;
        int seconds = totalSeconds % 60;
        return String.format(Locale.getDefault(), "%d:%02d", minutes, seconds);
    }

    /** Applies the current mood's palette to the background and waveform, and fills in song details. */
    private void renderForCurrentSong() {
        MoodColors.MoodTheme mood = MoodColors.findByName(isBound ? musicService.getCurrentMood() : null);

        GradientDrawable gradient = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{mood.darkColor, mood.primaryColor, mood.lightColor});
        rootLayout.setBackground(gradient);
        npWaveform.setColors(0xFFFFFFFF, 0x40FFFFFF);

        Song song = isBound ? musicService.getCurrentSong() : null;
        if (song == null) {
            npTitle.setText("Nothing playing");
            npArtist.setText("Pick a song to start");
            npNoteIcon.setVisibility(View.VISIBLE);
            npArt.setImageDrawable(null);
            return;
        }

        npTitle.setText(song.getTitle());
        npArtist.setText(song.getArtist() == null ? "Unknown Artist" : song.getArtist());
        favoriteBtn.setImageResource(Favorites.isFavorite(this, song.getId())
                ? R.drawable.ic_favorite_filled : R.drawable.ic_favorite_border);
        playPauseBtn.setImageResource(musicService.isPlaying() ? R.drawable.ic_pause : R.drawable.ic_play);
        lyricsPanel.setVisibility(View.GONE);
        loadArt(song);
    }

    private void loadArt(Song song) {
        boundArtSongId = song.getId();
        npNoteIcon.setVisibility(View.VISIBLE);
        AlbumArtLoader.load(this, song, bitmap -> {
            if (song.getId() != boundArtSongId) return; // song changed while loading
            if (bitmap != null) {
                npArt.setImageBitmap(bitmap);
                npNoteIcon.setVisibility(View.GONE);
            } else {
                npArt.setImageDrawable(null);
                npNoteIcon.setVisibility(View.VISIBLE);
            }
        });
    }

    @Override
    public void onSongChanged(Song song, int position) {
        runOnUiThread(this::renderForCurrentSong);
    }

    @Override
    public void onPlaybackStateChanged(boolean isPlaying) {
        runOnUiThread(() -> playPauseBtn.setImageResource(isPlaying ? R.drawable.ic_pause : R.drawable.ic_play));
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
        // Deliberately not stopping the service - playback keeps going after
        // you leave this screen.
    }
}
