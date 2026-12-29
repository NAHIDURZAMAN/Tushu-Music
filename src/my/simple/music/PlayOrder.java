package my.simple.music;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;

/**
 * Which song comes next, and which one was before. In random play the songs before the current one are always
 * the ones that were really heard, in that order, so "previous" goes back through them.
 */
final class PlayOrder {
    private static final int REMEMBER = 50;

    private final ArrayList<Song> queue = new ArrayList<>();
    private List<Song> songs = Collections.emptyList();
    private int at = -1;
    private boolean random;

    Song current() { return at < 0 ? null : queue.get(at); }

    int size() { return songs.size(); }

    boolean last() { return at == queue.size() - 1; }

    /** Starts with the song id. "heard" is the text from heard(), so random play can still go back to those songs. */
    void start(List<Song> all, long id, boolean random, String heard) {
        this.random = random;
        songs = all;
        queue.clear();
        at = -1;
        if (all.isEmpty()) return;
        HashMap<Long, Song> byId = new HashMap<>();
        for (Song s : all) byId.put(s.id, s);
        Song first = byId.containsKey(id) ? byId.get(id) : all.get(0);
        if (!random) {
            queue.addAll(all);
            at = all.indexOf(first);
            return;
        }
        for (String h : heard.split(",")) {
            Song s = h.isEmpty() ? null : byId.get(Long.parseLong(h));
            if (s != null) queue.add(s); // null: the song was deleted
        }
        // It goes on with the same song.
        if (!queue.isEmpty() && queue.get(queue.size() - 1) == first) queue.remove(queue.size() - 1);
        ArrayList<Song> rest = new ArrayList<>(all);
        rest.removeAll(queue);
        rest.remove(first);
        Collections.shuffle(rest);
        queue.add(first);
        at = queue.size() - 1;
        queue.addAll(rest);
    }

    void next() {
        if (at < 0) return;
        if (at + 1 == queue.size()) {
            if (!random) { at = 0; return; }
            // Every song was played: mix again, but do not start with the song that just ended.
            ArrayList<Song> again = new ArrayList<>(songs);
            Collections.shuffle(again);
            if (again.get(0) == current()) Collections.swap(again, 0, again.size() - 1);
            queue.addAll(again);
        }
        at++;
    }

    /** Goes to the song before. False if there is none, because this is the first song of random play. */
    boolean previous() {
        if (at < 0 || random && at == 0) return false;
        at = (at + queue.size() - 1) % queue.size();
        return true;
    }

    /** The last songs of random play up to the current one, to be saved. */
    String heard() {
        StringBuilder ids = new StringBuilder();
        for (int i = Math.max(0, at - REMEMBER + 1); random && i <= at; i++)
            ids.append(ids.length() == 0 ? "" : ",").append(queue.get(i).id);
        return ids.toString();
    }
}
