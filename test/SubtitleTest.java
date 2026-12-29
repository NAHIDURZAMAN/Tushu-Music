package my.simple.music;

public class SubtitleTest {
    static void is(Object a, Object b) { if (!a.equals(b)) throw new AssertionError(a + " is not " + b); }
    public static void main(String[] x) {
        Subtitles s = Subtitles.read(("\uFEFF1\r\n00:00:01,000 --> 00:00:02,500\r\n<i>Hello</i>\r\nthere\r\n\r\n"
                + "2\r\n01:00:00,000 --> 01:00:01,000\r\n{\\an8}Later\r\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        is(s.size(), 2); is(s.at(999), ""); is(s.at(1000), "Hello\nthere"); is(s.at(2500), ""); is(s.at(3600500), "Later");
        Subtitles v = Subtitles.read("WEBVTT\n\n00:05.000 --> 00:06.000 align:start\nShort\n".getBytes());
        is(v.at(5500), "Short");
        is(Subtitles.read("not a subtitle".getBytes()).size(), 0);
        is(Subtitles.read("1\n00:00:00,000 --> 00:00:01,000\ncaf\u00e9\n".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1)).at(0), "caf\u00e9");
        System.out.println("subtitle tests passed");
    }
}
