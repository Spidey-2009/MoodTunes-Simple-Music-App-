package com.gck.moodtunes;

/**
 * Defines every mood MoodTunes supports: its display name, the folder on the
 * device it pulls songs from, and the color palette the whole app switches to
 * once that mood is picked.
 *
 * To add a new mood: add one more MoodTheme entry to getAllMoods() and create
 * a matching folder (e.g. /Music/Focus/) on the phone with mp3s in it.
 */
public class MoodColors {

    /** Name of the special "everything, unsorted by mood" entry. */
    public static final String ALL_SONGS_NAME = "All Songs";

    /** Name of the special "songs I've hearted" entry. */
    public static final String FAVORITES_NAME = "Favorites";

    public static class MoodTheme {
        public final String name;
        public final String folder;
        public final int primaryColor;
        public final int darkColor;
        public final int lightColor;
        public final String emoji;

        MoodTheme(String name, String folder, int primaryColor, int darkColor, int lightColor, String emoji) {
            this.name = name;
            this.folder = folder;
            this.primaryColor = primaryColor;
            this.darkColor = darkColor;
            this.lightColor = lightColor;
            this.emoji = emoji;
        }
    }

    /** The "All Songs" pseudo-mood: violet, and not tied to any folder. */
    public static MoodTheme getAllSongsTheme() {
        return new MoodTheme(ALL_SONGS_NAME, "", 0xFF7C4DFF, 0xFF5E35B1, 0xFFD1C4E9, "\uD83C\uDFB5");
    }

    public static boolean isAllSongs(String name) {
        return ALL_SONGS_NAME.equalsIgnoreCase(name);
    }

    /** The "Favorites" pseudo-mood: pink/red heart theme, not tied to any folder. */
    public static MoodTheme getFavoritesTheme() {
        return new MoodTheme(FAVORITES_NAME, "", 0xFFE91E63, 0xFFAD1457, 0xFFF8BBD0, "\u2764\uFE0F");
    }

    public static boolean isFavorites(String name) {
        return FAVORITES_NAME.equalsIgnoreCase(name);
    }

    public static MoodTheme[] getAllMoods() {
        return new MoodTheme[]{
                new MoodTheme("Happy", "Happy", 0xFFFFB300, 0xFFFF8F00, 0xFFFFECB3, "\uD83D\uDE0A"),
                new MoodTheme("Sad", "Sad", 0xFF5C6BC0, 0xFF3949AB, 0xFFC5CAE9, "\uD83D\uDE22"),
                new MoodTheme("Calm", "Calm", 0xFF26A69A, 0xFF00796B, 0xFFB2DFDB, "\u2601\uFE0F"),
                new MoodTheme("Energetic", "Energetic", 0xFFFF7043, 0xFFE64A19, 0xFFFFCCBC, "\u26A1"),
                new MoodTheme("Romantic", "Romantic", 0xFFEC407A, 0xFFAD1457, 0xFFF8BBD0, "\u2764\uFE0F"),
                new MoodTheme("Angry", "Angry", 0xFFE53935, 0xFFB71C1C, 0xFFFFCDD2, "\uD83D\uDD25")
        };
    }

    public static MoodTheme findByName(String name) {
        if (isAllSongs(name)) return getAllSongsTheme();
        if (isFavorites(name)) return getFavoritesTheme();
        for (MoodTheme m : getAllMoods()) {
            if (m.name.equalsIgnoreCase(name)) return m;
        }
        return getAllMoods()[0];
    }
}
