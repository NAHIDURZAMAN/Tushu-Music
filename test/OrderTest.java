package my.simple.music;
import java.util.*;
public class OrderTest {
    static ArrayList<Song> songs(int n) throws Exception {
        java.lang.reflect.Constructor<?> c = Song.class.getDeclaredConstructors()[0]; c.setAccessible(true);
        ArrayList<Song> l = new ArrayList<>(); for (int i = 1; i <= n; i++) l.add((Song) c.newInstance((long) i, "s" + i, "", 1000, 0L)); return l;
    }
    static int ok; static void is(Object a, Object b, String what) { if (!Objects.equals(a, b)) throw new AssertionError(what + ": " + a + " is not " + b); ok++; }
    public static void main(String[] x) throws Exception {
        ArrayList<Song> all = songs(7); PlayOrder o = new PlayOrder();
        // the user's example: 2, then 7, then 3; back gives 7, back again 2, and next goes 7, 3 again
        o.start(all, 2, true, ""); o.start(all, 7, true, o.heard()); o.start(all, 3, true, o.heard()); is(o.heard(), "2,7,3", "tapped songs");
        o.previous(); is(o.current().id, 7L, "back 1"); o.previous(); is(o.current().id, 2L, "back 2"); is(o.previous(), false, "first song"); is(o.current().id, 2L, "stays");
        o.next(); is(o.current().id, 7L, "next 1"); o.next(); is(o.current().id, 3L, "next 2");
        // after the player was closed
        String saved = o.heard(); PlayOrder p = new PlayOrder(); p.start(all, 3, true, saved); p.previous(); is(p.current().id, 7L, "after closing"); is(p.heard(), "2,7", "saved again");
        // deleted song 7 is left out; no songs at all
        ArrayList<Song> less = new ArrayList<>(all); less.remove(6); p.start(less, 3, true, "2,7,3"); p.previous(); is(p.current().id, 2L, "deleted song");
        p.start(new ArrayList<>(), 3, true, "2,7"); is(p.current(), null, "empty"); p.next(); is(p.previous(), false, "empty back"); is(p.heard(), "", "empty heard");
        // list order as before
        p.start(all, 6, false, "2,3"); p.next(); is(p.current().id, 7L, "list next"); p.next(); is(p.current().id, 1L, "list wraps"); p.previous(); is(p.current().id, 7L, "list back wraps"); is(p.heard(), "", "list heard");
        // long random plays with every size: back returns exactly what was heard, no song twice in a row, all songs in each round
        Random r = new Random(5);
        for (int n = 1; n <= 40; n++) for (int run = 0; run < 25; run++) {
            all = songs(n); o.start(all, 1 + r.nextInt(n), true, ""); ArrayList<Long> heard = new ArrayList<>(); heard.add(o.current().id);
            HashSet<Long> round = new HashSet<>(heard);
            for (int k = 1; k < n; k++) { o.next(); heard.add(o.current().id); round.add(o.current().id); } is(round.size(), n, "all songs once");
            for (int k = 0; k < 2 * n + 3; k++) { long was = o.current().id; o.next(); if (n > 1 && o.current().id == was) throw new AssertionError("same twice"); heard.add(o.current().id); }
            String[] h = o.heard().split(","); is(h.length, Math.min(50, heard.size()), "remember 50");
            for (int k = heard.size() - 2; k >= 0; k--) { is(o.previous(), true, "can go back"); is(o.current().id, heard.get(k), "back order"); } is(o.previous(), false, "start reached");
        }
        System.out.println("order tests passed: " + ok);
    }
}
