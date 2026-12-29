package my.simple.music;

import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.MediaStore;
import android.provider.MediaStore.Audio.Media;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

final class Song {
    final long id;
    final String title, artist;
    final int ms;
    final long added;
    /** A video has its folder name in "artist". */
    final boolean video;
    final String folder;
    final long size;

    private Song(long id, String title, String artist, int ms, long added) {
        this(id, title, artist, ms, added, false, "", 0);
    }

    private Song(long id, String title, String artist, int ms, long added, boolean video, String folder, long size) {
        this.id = id; this.title = title; this.artist = artist; this.ms = ms; this.added = added;
        this.video = video; this.folder = folder; this.size = size;
    }

    Uri uri() {
        return ContentUris.withAppendedId(video ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI : Media.EXTERNAL_CONTENT_URI, id);
    }

    static ArrayList<Song> loadVideos(Context c) {
        ArrayList<Song> out = new ArrayList<>();
        String[] cols = {"_id", "_display_name", "duration", "date_added", "_data", "_size"};
        try (Cursor q = c.getContentResolver().query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cols, null, null, null)) {
            while (q != null && q.moveToNext()) {
                String path = q.getString(4);
                if (path == null) continue;
                File dir = new File(path).getParentFile();
                String name = q.getString(1) == null ? new File(path).getName() : q.getString(1);
                String folder = dir.getPath();
                String label = folder.equals("/storage/emulated/0") ? "Phone storage" : dir.getName();
                out.add(new Song(q.getLong(0), name.replaceAll("\\.[A-Za-z0-9]{2,4}$", ""), label, q.getInt(2), q.getLong(3),
                        true, folder, q.getLong(5)));
            }
        }
        return out;
    }

    /** All songs of 30 seconds or more. WhatsApp voice clips are left out. */
    static ArrayList<Song> loadAll(Context c) {
        ArrayList<Song> out = new ArrayList<>();
        String[] cols = {Media._ID, Media.TITLE, Media.ARTIST, Media.DURATION, Media.DATA, Media.DATE_ADDED};
        try (Cursor q = c.getContentResolver().query(Media.EXTERNAL_CONTENT_URI, cols,
                Media.IS_MUSIC + "!=0 AND " + Media.DURATION + ">=30000", null, null)) {
            while (q != null && q.moveToNext()) {
                String path = q.getString(4);
                if (path != null && path.contains("/com.whatsapp")) continue;
                String t = q.getString(1), a = q.getString(2);
                if (t == null) t = "Unknown song";
                t = t.replaceAll("(?i)[ _]*\\((mp3|m4a|aac)[ _]?\\d*k?\\)$", "").trim();
                if (a == null || a.equals("<unknown>")) a = "";
                t = c.getSharedPreferences("names", Context.MODE_PRIVATE).getString("" + q.getLong(0), t); // renamed here
                out.add(new Song(q.getLong(0), t, a, q.getInt(3), q.getLong(5)));
            }
        }
        return out;
    }

    static final String[] SORTS = {"Newest first", "Oldest first", "Name A to Z", "Artist A to Z", "Longest first", "Shortest first"};

    static void sort(List<Song> songs, int how) {
        Comparator<Song> newest = (a, b) -> a.added != b.added ? Long.compare(b.added, a.added) : Long.compare(b.id, a.id);
        Comparator<Song> name = (a, b) -> a.title.compareToIgnoreCase(b.title);
        Comparator<Song> by;
        switch (how) {
            case 1: by = newest.reversed(); break;
            case 2: by = name; break;
            // Songs without an artist go to the end.
            case 3: by = (a, b) -> a.artist.isEmpty() != b.artist.isEmpty() ? (a.artist.isEmpty() ? 1 : -1) : a.artist.compareToIgnoreCase(b.artist);
                    by = by.thenComparing(name); break;
            case 4: by = (a, b) -> Integer.compare(b.ms, a.ms); break;
            case 5: by = (a, b) -> Integer.compare(a.ms, b.ms); break;
            default: by = newest;
        }
        Collections.sort(songs, by.thenComparing(newest));
    }

    static String time(int ms) {
        int s = Math.max(0, ms / 1000);
        return s >= 3600 ? String.format("%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String.format("%d:%02d", s / 60, s % 60);
    }
}
