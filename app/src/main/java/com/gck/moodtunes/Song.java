package com.gck.moodtunes;

public class Song {
    private final long id;
    private final String title;
    private final String artist;
    private final String album;
    private final String path;
    private final long duration;
    private final long albumId;
    private final String genre;

    public Song(long id, String title, String artist, String album, String path, long duration, long albumId, String genre) {
        this.id = id;
        this.title = title;
        this.artist = artist;
        this.album = album;
        this.path = path;
        this.duration = duration;
        this.albumId = albumId;
        this.genre = genre;
    }

    public long getId() {
        return id;
    }

    public String getTitle() {
        return title;
    }

    public String getArtist() {
        return artist;
    }

    public String getAlbum() {
        return album;
    }

    public String getPath() {
        return path;
    }

    public long getDuration() {
        return duration;
    }

    public long getAlbumId() {
        return albumId;
    }

    public String getGenre() {
        return genre;
    }
}
