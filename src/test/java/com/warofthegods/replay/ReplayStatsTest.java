package com.warofthegods.replay;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

class ReplayStatsTest {

    private static JsonObject state(long elapsed, long food, String units, String buildings, String extra) {
        return new JsonParser().parse(
            "{\"elapsed\":" + elapsed
                + extra
                + ",\"teams\":[{\"id\":\"red\",\"name\":\"Red\",\"color\":\"#ff5555\",\"faction\":\"zamorak\","
                + "\"age\":1,\"units\":1,\"resources\":{\"food\":"
                + food
                + ",\"wood\":100}},{\"id\":\"blue\",\"name\":\"Blue\",\"color\":\"#5555ff\",\"faction\":\"saradomin\","
                + "\"age\":2,\"units\":0,\"resources\":{\"food\":0,\"wood\":0}}],\"units\":["
                + units
                + "],\"buildings\":["
                + buildings
                + "]}")
            .getAsJsonObject();
    }

    @Test
    void countsUnitsBuildingsAndResources() {
        ReplayStats stats = new ReplayStats();
        String hall = "{\"id\":1,\"team\":\"red\",\"type\":\"town_hall\",\"complete\":true}";
        stats.add(state(0, 200, "{\"id\":\"w1\",\"team\":\"red\",\"kind\":\"worker\"}", hall, ""));
        stats.add(
            state(
                5,
                150,
                "{\"id\":\"w1\",\"team\":\"red\",\"kind\":\"worker\"},{\"id\":\"w2\",\"team\":\"red\",\"kind\":\"worker\"}",
                hall + ",{\"id\":2,\"team\":\"red\",\"type\":\"farm\",\"complete\":false}",
                ""));
        stats.add(
            state(
                9,
                190,
                "{\"id\":\"w2\",\"team\":\"red\",\"kind\":\"worker\"}",
                hall + ",{\"id\":2,\"team\":\"red\",\"type\":\"farm\",\"complete\":true}",
                ",\"winners\":[\"red\"]"));

        JsonObject summary = stats.toJson();
        JsonObject red = summary.getAsJsonObject("teams")
            .getAsJsonObject("red");
        JsonObject workers = red.getAsJsonObject("units")
            .getAsJsonObject("worker");

        assertEquals(
            9,
            summary.get("seconds")
                .getAsLong());
        assertTrue(
            summary.get("over")
                .getAsBoolean());
        assertEquals(
            1,
            workers.get("starting")
                .getAsInt());
        assertEquals(
            1,
            workers.get("trained")
                .getAsInt());
        assertEquals(
            1,
            workers.get("lost")
                .getAsInt());
        assertEquals(
            50,
            red.getAsJsonObject("spent")
                .get("food")
                .getAsLong());
        assertEquals(
            40,
            red.getAsJsonObject("gathered")
                .get("food")
                .getAsLong());
        JsonObject farm = red.getAsJsonObject("buildings")
            .getAsJsonObject("farm");
        assertEquals(
            1,
            farm.get("laidOut")
                .getAsInt());
        assertEquals(
            1,
            farm.get("finished")
                .getAsInt());
        assertEquals(
            1,
            red.getAsJsonObject("buildings")
                .getAsJsonObject("town_hall")
                .get("standing")
                .getAsInt());
        assertEquals(
            2,
            red.get("peakUnits")
                .getAsInt());

        List<String> lines = ReplayStats.lines(summary);
        assertEquals("Red (zamorak) vs Blue (saradomin)", lines.get(0));
        assertEquals("Won by Red after 0:09", lines.get(1));
    }

    @Test
    void clockShowsMinutesAndHours() {
        assertEquals("0:05", ReplayStats.clock(5));
        assertEquals("12:30", ReplayStats.clock(750));
        assertEquals("1:02:03", ReplayStats.clock(3723));
    }
}
