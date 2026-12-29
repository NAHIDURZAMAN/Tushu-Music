package my.simple.music;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The lines of a subtitle file (.srt or .vtt) and the line that belongs to a moment of the video. */
final class Subtitles {
    private static final Pattern TIMES = Pattern.compile(
            "(?:(\\d+):)?(\\d{1,2}):(\\d{2})[,.](\\d{1,3})\\s*-->\\s*(?:(\\d+):)?(\\d{1,2}):(\\d{2})[,.](\\d{1,3})");

    private static final class Line {
        final int from, to;
        final String text;
        Line(int from, int to, String text) { this.from = from; this.to = to; this.text = text; }
    }

    private final ArrayList<Line> lines = new ArrayList<>();

    int size() { return lines.size(); }

    static Subtitles read(byte[] file) {
        Subtitles s = new Subtitles();
        String[] rows = decode(file).split("\r\n|\r|\n");
        for (int i = 0; i < rows.length; i++) {
            Matcher m = TIMES.matcher(rows[i]);
            if (!m.find()) continue;
            StringBuilder text = new StringBuilder();
            while (i + 1 < rows.length && !rows[i + 1].trim().isEmpty() && !TIMES.matcher(rows[i + 1]).find()) {
                // Only the words: no <i> or {\an8} marks.
                String row = rows[++i].replaceAll("<[^>]*>|\\{[^}]*\\}", "").trim();
                if (row.isEmpty()) continue;
                if (text.length() > 0) text.append('\n');
                text.append(row);
            }
            if (text.length() > 0) s.lines.add(new Line(ms(m, 1), ms(m, 5), text.toString()));
        }
        return s;
    }

    /** What is said at this moment, or "" between the lines. */
    String at(int ms) {
        StringBuilder now = new StringBuilder();
        for (Line l : lines) {
            if (ms < l.from || ms >= l.to) continue;
            if (now.length() > 0) now.append('\n');
            now.append(l.text);
        }
        return now.toString();
    }

    private static int ms(Matcher m, int g) {
        int hours = m.group(g) == null ? 0 : Integer.parseInt(m.group(g));
        String part = (m.group(g + 3) + "00").substring(0, 3);
        return ((hours * 60 + Integer.parseInt(m.group(g + 1))) * 60 + Integer.parseInt(m.group(g + 2))) * 1000 + Integer.parseInt(part);
    }

    private static String decode(byte[] b) {
        if (b.length >= 2 && (b[0] == (byte) 0xFF && b[1] == (byte) 0xFE || b[0] == (byte) 0xFE && b[1] == (byte) 0xFF))
            return new String(b, StandardCharsets.UTF_16);
        try {
            String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(b)).toString();
            return text.startsWith("\uFEFF") ? text.substring(1) : text;
        } catch (CharacterCodingException e) {
            return new String(b, Charset.forName("windows-1252"));
        }
    }
}
