package com.gck.moodtunes;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.List;
import java.util.Locale;

public class SongAdapter extends RecyclerView.Adapter<SongAdapter.SongViewHolder> {

    public interface OnSongClickListener {
        void onSongClick(int position);
    }

    public interface OnSongMenuClickListener {
        void onSongMenuClick(int position, View anchor);
    }

    private final Context context;
    private final List<Song> songs;
    private final OnSongClickListener listener;
    private final OnSongMenuClickListener menuListener;
    private final int accentColor;
    private int playingPosition = -1;

    public SongAdapter(Context context, List<Song> songs, int accentColor,
                        OnSongClickListener listener, OnSongMenuClickListener menuListener) {
        this.context = context;
        this.songs = songs;
        this.accentColor = accentColor;
        this.listener = listener;
        this.menuListener = menuListener;
    }

    public void setPlayingPosition(int position) {
        int old = playingPosition;
        playingPosition = position;
        if (old >= 0) notifyItemChanged(old);
        if (playingPosition >= 0) notifyItemChanged(playingPosition);
    }

    /** Returns the current playing song's stable id, so it can be re-found after a filter. */
    public long getPlayingSongId() {
        if (playingPosition < 0 || playingPosition >= songs.size()) return -1;
        return songs.get(playingPosition).getId();
    }

    public void setPlayingPositionForSongId(long songId) {
        for (int i = 0; i < songs.size(); i++) {
            if (songs.get(i).getId() == songId) {
                setPlayingPosition(i);
                return;
            }
        }
        setPlayingPosition(-1);
    }

    @NonNull
    @Override
    public SongViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(context).inflate(R.layout.item_song, parent, false);
        return new SongViewHolder(v);
    }

    @Override
    public void onBindViewHolder(@NonNull SongViewHolder holder, int position) {
        Song song = songs.get(position);
        holder.index.setText(String.valueOf(position + 1));
        holder.title.setText(song.getTitle());
        holder.artist.setText(song.getArtist() == null ? "Unknown Artist" : song.getArtist());
        holder.duration.setText(formatDuration(song.getDuration()));

        boolean isPlaying = position == playingPosition;
        holder.title.setTextColor(isPlaying ? accentColor : 0xFF212121);

        GradientDrawable iconBg = (GradientDrawable) holder.noteIconBg.getBackground().mutate();
        iconBg.setColor(isPlaying ? accentColor : 0xFF7C4DFF);

        // Reset to the placeholder note icon immediately - views get recycled,
        // so we don't want to briefly show the previous row's album art.
        holder.albumArt.setVisibility(View.GONE);
        holder.noteIcon.setVisibility(View.VISIBLE);
        holder.boundSongId = song.getId();

        AlbumArtLoader.load(context, song, bitmap -> {
            // The view may have been recycled for a different song by the
            // time this returns - only apply it if it's still the same row.
            if (holder.boundSongId != song.getId()) return;
            if (bitmap != null) {
                holder.albumArt.setImageBitmap(bitmap);
                holder.albumArt.setVisibility(View.VISIBLE);
                holder.noteIcon.setVisibility(View.GONE);
            } else {
                holder.albumArt.setVisibility(View.GONE);
                holder.noteIcon.setVisibility(View.VISIBLE);
            }
        });

        holder.itemView.setOnClickListener(v -> {
            if (listener != null) listener.onSongClick(holder.getBindingAdapterPosition());
        });
        holder.menuBtn.setOnClickListener(v -> {
            if (menuListener != null) menuListener.onSongMenuClick(holder.getBindingAdapterPosition(), v);
        });
    }

    @Override
    public int getItemCount() {
        return songs.size();
    }

    private String formatDuration(long millis) {
        long totalSeconds = millis / 1000;
        long minutes = totalSeconds / 60;
        long seconds = totalSeconds % 60;
        return String.format(Locale.getDefault(), "%d:%02d", minutes, seconds);
    }

    static class SongViewHolder extends RecyclerView.ViewHolder {
        TextView title, artist, duration, index;
        View noteIconBg;
        ImageView albumArt, noteIcon;
        ImageButton menuBtn;
        long boundSongId = -1;

        SongViewHolder(@NonNull View itemView) {
            super(itemView);
            index = itemView.findViewById(R.id.songIndex);
            title = itemView.findViewById(R.id.songTitle);
            artist = itemView.findViewById(R.id.songArtist);
            duration = itemView.findViewById(R.id.songDuration);
            noteIconBg = itemView.findViewById(R.id.noteIconBg);
            albumArt = itemView.findViewById(R.id.albumArt);
            noteIcon = itemView.findViewById(R.id.noteIcon);
            menuBtn = itemView.findViewById(R.id.songMenuBtn);
        }
    }
}
