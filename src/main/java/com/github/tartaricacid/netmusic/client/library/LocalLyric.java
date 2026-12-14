package com.github.tartaricacid.netmusic.client.library;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class LocalLyric {
    public static final LocalLyric NONE = new LocalLyric(List.of());

    private static final Pattern TIME_TAG = Pattern.compile("\\[(\\d+):(\\d+)(?:[.:](\\d+))?](.*)");
    private static final int MAX_BYTES = 1024 * 1024;

    private final List<Line> lines;

    private LocalLyric(List<Line> lines) {
        this.lines = lines;
    }

    public boolean isEmpty() {
        return this.lines.isEmpty();
    }

    public String lineAt(int timeMs) {
        if (this.lines.isEmpty()) {
            return "";
        }
        int low = 0;
        int high = this.lines.size() - 1;
        int found = -1;
        while (low <= high) {
            int mid = (low + high) >>> 1;
            if (this.lines.get(mid).timeMs <= timeMs) {
                found = mid;
                low = mid + 1;
            } else {
                high = mid - 1;
            }
        }
        return found < 0 ? "" : this.lines.get(found).text;
    }

    public static LocalLyric load(Path audioFile) {
        if (audioFile == null) {
            return NONE;
        }
        String fileName = audioFile.getFileName().toString();
        int dot = fileName.lastIndexOf('.');
        String base = dot > 0 ? fileName.substring(0, dot) : fileName;
        Path lyricFile = audioFile.resolveSibling(base + ".lrc");
        if (!Files.isRegularFile(lyricFile)) {
            return NONE;
        }
        try {
            if (Files.size(lyricFile) > MAX_BYTES) {
                return NONE;
            }
            return parse(decode(Files.readAllBytes(lyricFile)));
        } catch (IOException ignored) {
            return NONE;
        }
    }

    private static LocalLyric parse(String content) {
        TreeMap<Integer, String> map = new TreeMap<>();
        for (String rawLine : content.split("\\R")) {
            String line = rawLine.trim();
            if (line.isEmpty() || !line.startsWith("[")) {
                continue;
            }
            List<Integer> times = new ArrayList<>();
            String text = line;
            while (text.startsWith("[")) {
                Matcher matcher = TIME_TAG.matcher(text);
                if (!matcher.matches() && !matcher.find(0)) {
                    break;
                }
                if (matcher.start() != 0) {
                    break;
                }
                times.add(toMillis(matcher.group(1), matcher.group(2), matcher.group(3)));
                text = matcher.group(4);
            }
            if (times.isEmpty()) {
                continue;
            }
            String lyric = text.trim();
            for (int time : times) {
                map.put(time, lyric);
            }
        }
        if (map.isEmpty()) {
            return NONE;
        }
        List<Line> lines = new ArrayList<>(map.size());
        map.forEach((time, text) -> lines.add(new Line(time, text)));
        return new LocalLyric(List.copyOf(lines));
    }

    private static int toMillis(String minutes, String seconds, String fraction) {
        int minuteValue = Integer.parseInt(minutes);
        int secondValue = Integer.parseInt(seconds);
        int millis = 0;
        if (fraction != null && !fraction.isEmpty()) {
            String padded = (fraction + "000").substring(0, 3);
            millis = Integer.parseInt(padded);
        }
        return (minuteValue * 60 + secondValue) * 1000 + millis;
    }

    private static String decode(byte[] bytes) {
        if (bytes.length >= 3 && (bytes[0] & 0xFF) == 0xEF && (bytes[1] & 0xFF) == 0xBB && (bytes[2] & 0xFF) == 0xBF) {
            return new String(bytes, 3, bytes.length - 3, StandardCharsets.UTF_8);
        }
        CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        try {
            return decoder.decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException ignored) {
            try {
                return new String(bytes, Charset.forName("GBK"));
            } catch (Exception fallback) {
                return new String(bytes, StandardCharsets.UTF_8);
            }
        }
    }

    private record Line(int timeMs, String text) {
    }
}
