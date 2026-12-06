package com.warofthegods.replay;

import java.io.BufferedReader;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.zip.GZIPInputStream;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

/**
 * Reading replay files. A replay is gzipped JSON, one object per line, each with its kind under "t":
 * <ul>
 * <li>"header", first: format, mod version, when it was made, the game's number, map, seed and size, its teams, the
 * game message the web map gets (unit kinds, building types...) under "game", and block ids to names under
 * "blocks".</li>
 * <li>"chunks": chunks of one map tile as the web map draws them (see MapTiles), "tx" and "tz" the tile, "c" a list of
 * [index within the tile, base64 of the chunk's data].</li>
 * <li>"key": a whole live state under "state".</li>
 * <li>"delta": the changes since the last state under "d", see {@link ReplayDelta}.</li>
 * <li>"end", last: the game's summary under "summary", see {@link ReplayStats}.</li>
 * </ul>
 * Every line but the header has "at", the ticks since recording began. A replay cut short, by a crash, has no end
 * line and may end in half a line; it plays up to there.
 */
public final class ReplayFile {

    public static final String EXTENSION = ".wotgreplay";
    public static final int FORMAT = 2;

    /** One line of a replay, kept as text until it is wanted. */
    public static final class Line {

        public final String type;
        public final long at;
        /** The line as UTF-8, half what it takes as a String: a long game's replay holds a lot of them. */
        private final byte[] text;

        Line(String type, long at, String text) {
            this.type = type;
            this.at = at;
            this.text = text.getBytes(StandardCharsets.UTF_8);
        }

        public JsonObject json() {
            return new JsonParser().parse(new String(text, StandardCharsets.UTF_8))
                .getAsJsonObject();
        }
    }

    public final File file;
    public final JsonObject header;
    /** Every line after the header, in order. */
    public final List<Line> lines;
    /** The summary from the end line, or null for a replay cut short. */
    public final JsonObject summary;

    private ReplayFile(File file, JsonObject header, List<Line> lines, JsonObject summary) {
        this.file = file;
        this.header = header;
        this.lines = lines;
        this.summary = summary;
    }

    /** Ticks from the first line to the last. */
    public long length() {
        return lines.isEmpty() ? 0 : lines.get(lines.size() - 1).at;
    }

    /** Reads a whole replay. */
    public static ReplayFile read(File file) throws IOException {
        JsonObject header = null;
        List<Line> lines = new ArrayList<>();
        JsonObject summary = null;
        JsonParser parser = new JsonParser();
        try (BufferedReader in = reader(file)) {
            for (String text; (text = readLine(in)) != null;) {
                if (text.isEmpty()) {
                    continue;
                }
                JsonObject json;
                try {
                    json = parser.parse(text)
                        .getAsJsonObject();
                } catch (JsonParseException | IllegalStateException e) {
                    // Half a line where a crash cut the file off.
                    break;
                }
                String type = json.has("t") ? json.get("t")
                    .getAsString() : "";
                if (header == null) {
                    if (!"header".equals(type)) {
                        throw new IOException(file.getName() + " is not a replay");
                    }
                    header = json;
                    continue;
                }
                long at = json.has("at") ? json.get("at")
                    .getAsLong() : 0;
                if ("end".equals(type)) {
                    summary = json.getAsJsonObject("summary");
                }
                // Chunks and states are kept as text, which takes far less memory than parsed JSON.
                lines.add(new Line(type, at, "end".equals(type) ? "{}" : text));
            }
        }
        if (header == null) {
            throw new IOException(file.getName() + " is empty");
        }
        return new ReplayFile(file, header, lines, summary);
    }

    private static BufferedReader reader(File file) throws IOException {
        return new BufferedReader(
            new InputStreamReader(new GZIPInputStream(new FileInputStream(file), 1 << 16), StandardCharsets.UTF_8),
            1 << 16);
    }

    /** The next line, or null at the end, including an end where a crash cut the file off. */
    private static String readLine(BufferedReader in) throws IOException {
        try {
            return in.readLine();
        } catch (EOFException e) {
            return null;
        }
    }

    /**
     * The replay's summary: written beside it when it was finished, else worked out again from its states, as for a
     * replay cut short.
     */
    public static JsonObject summary(File file) throws IOException {
        return summary(file, false);
    }

    /** Works the replay's summary out again from its states and writes it beside it, as after the summing changed. */
    public static JsonObject resummarize(File file) throws IOException {
        JsonObject summary = summary(file, true);
        writeSummary(file, summary);
        return summary;
    }

    private static JsonObject summary(File file, boolean again) throws IOException {
        File saved = summaryFile(file);
        if (!again && saved.isFile()) {
            try (BufferedReader in = new BufferedReader(
                new InputStreamReader(new FileInputStream(saved), StandardCharsets.UTF_8))) {
                return new JsonParser().parse(in)
                    .getAsJsonObject();
            } catch (JsonParseException | IllegalStateException e) {
                // Worked out again below.
            }
        }
        ReplayFile replay = read(file);
        if (replay.summary != null && !again) {
            return replay.summary;
        }
        ReplayStats stats = new ReplayStats();
        stats.setCosts(replay.header.getAsJsonObject("costs"));
        JsonObject state = null;
        for (Line line : replay.lines) {
            if ("key".equals(line.type)) {
                state = line.json()
                    .getAsJsonObject("state");
            } else if ("delta".equals(line.type) && state != null) {
                ReplayDelta.apply(
                    state,
                    line.json()
                        .getAsJsonObject("d"));
            } else {
                continue;
            }
            stats.add(state);
        }
        return stats.toJson();
    }

    /** Where a replay's summary is written: beside it, as .summary.json, with a .summary.txt to read. */
    public static File summaryFile(File replay) {
        return new File(replay.getParentFile(), baseName(replay) + ".summary.json");
    }

    static void writeSummary(File replay, JsonObject summary) throws IOException {
        try (Writer out = new OutputStreamWriter(new FileOutputStream(summaryFile(replay)), StandardCharsets.UTF_8)) {
            out.write(
                new GsonBuilder().setPrettyPrinting()
                    .create()
                    .toJson(summary));
            out.write('\n');
        }
        try (Writer out = new OutputStreamWriter(
            new FileOutputStream(new File(replay.getParentFile(), baseName(replay) + ".summary.txt")),
            StandardCharsets.UTF_8)) {
            out.write(replay.getName() + "\n");
            for (String line : ReplayStats.lines(summary)) {
                out.write(line);
                out.write('\n');
            }
        }
    }

    /** The replay's name without its extension, as players type it. */
    public static String baseName(File replay) {
        String name = replay.getName();
        return name.endsWith(EXTENSION) ? name.substring(0, name.length() - EXTENSION.length()) : name;
    }

    /** The replays in a folder, newest first. */
    public static List<File> list(File folder) {
        File[] files = folder.listFiles((dir, name) -> name.endsWith(EXTENSION));
        if (files == null) {
            return Collections.emptyList();
        }
        List<File> replays = new ArrayList<>(Arrays.asList(files));
        replays.sort((a, b) -> {
            int byTime = Long.compare(b.lastModified(), a.lastModified());
            return byTime != 0 ? byTime
                : b.getName()
                    .compareTo(a.getName());
        });
        return replays;
    }

    /**
     * The replay in the folder a player means by name: the whole name, with or without the extension, else the
     * newest one whose name starts with it, so "game-3" finds game 3's latest replay. Null if none matches, or the
     * name tries to reach outside the folder.
     */
    public static File find(File folder, String name) {
        if (name.contains("/") || name.contains("\\") || name.contains("..")) {
            return null;
        }
        String base = name.endsWith(EXTENSION) ? name.substring(0, name.length() - EXTENSION.length()) : name;
        List<File> replays = list(folder);
        for (File replay : replays) {
            if (baseName(replay).equalsIgnoreCase(base)) {
                return replay;
            }
        }
        for (File replay : replays) {
            if (baseName(replay).toLowerCase()
                .startsWith(base.toLowerCase() + "-")) {
                return replay;
            }
        }
        return null;
    }
}
