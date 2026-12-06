package com.warofthegods.web;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.warofthegods.replay.ReplayFile;
import com.warofthegods.replay.ReplayRecorder;
import com.warofthegods.replay.ReplayStats;

/** The replays the web map can play: listed for the page, and read out to it whole. */
final class ReplayFiles {

    /** Replays listed at most, newest first. */
    private static final int LISTED = 50;

    private ReplayFiles() {}

    /** {"replays": [{"name", "about"}]}, newest first, about saying who played and won. */
    static JsonObject list() {
        JsonArray replays = new JsonArray();
        List<File> files = ReplayFile.list(ReplayRecorder.folder());
        for (File file : files.subList(0, Math.min(LISTED, files.size()))) {
            JsonObject json = new JsonObject();
            json.addProperty("name", ReplayFile.baseName(file));
            String about;
            try {
                List<String> lines = ReplayStats.lines(ReplayFile.summary(file));
                about = lines.get(0) + ", " + lines.get(1);
            } catch (IOException | RuntimeException e) {
                about = "";
            }
            json.addProperty("about", about);
            replays.add(json);
        }
        JsonObject result = new JsonObject();
        result.add("replays", replays);
        return result;
    }

    /** The replay's file as saved, or null for no such replay. */
    static byte[] read(String name) {
        File file = ReplayFile.find(ReplayRecorder.folder(), name);
        if (file == null) {
            return null;
        }
        try {
            return Files.readAllBytes(file.toPath());
        } catch (IOException e) {
            return null;
        }
    }
}
