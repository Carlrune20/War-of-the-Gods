package com.warofthegods.replay;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

class ReplayDeltaTest {

    private static JsonObject json(String text) {
        return new JsonParser().parse(text)
            .getAsJsonObject();
    }

    @Test
    void applyingTheDiffGivesTheNewState() {
        JsonObject before = json(
            "{\"elapsed\":10,\"seeAll\":true,\"units\":[{\"id\":\"a\",\"x\":1},{\"id\":\"b\",\"x\":2}],"
                + "\"buildings\":[{\"id\":5,\"health\":100}],\"trees\":[{\"x\":1,\"y\":2,\"z\":3,\"wood\":9}]}");
        JsonObject after = json(
            "{\"elapsed\":11,\"winners\":[\"red\"],\"units\":[{\"id\":\"a\",\"x\":1},{\"id\":\"c\",\"x\":3}],"
                + "\"buildings\":[{\"id\":5,\"health\":90}],\"trees\":[{\"x\":1,\"y\":2,\"z\":3,\"wood\":5}]}");

        JsonObject delta = ReplayDelta.diff(before, after);
        JsonObject state = json(before.toString());
        ReplayDelta.apply(state, delta);

        assertEquals(after.get("elapsed"), state.get("elapsed"));
        assertEquals(after.get("winners"), state.get("winners"));
        assertFalse(state.has("seeAll"));
        assertEquals(after.get("buildings"), state.get("buildings"));
        assertEquals(after.get("trees"), state.get("trees"));
        assertEquals(
            2,
            state.getAsJsonArray("units")
                .size());
        assertEquals(
            "a",
            state.getAsJsonArray("units")
                .get(0)
                .getAsJsonObject()
                .get("id")
                .getAsString());
        assertEquals(
            "c",
            state.getAsJsonArray("units")
                .get(1)
                .getAsJsonObject()
                .get("id")
                .getAsString());
    }

    @Test
    void onlyChangedThingsAreSent() {
        JsonObject before = json("{\"units\":[{\"id\":\"a\",\"x\":1},{\"id\":\"b\",\"x\":2}]}");
        JsonObject after = json("{\"units\":[{\"id\":\"a\",\"x\":1},{\"id\":\"b\",\"x\":4}]}");

        JsonObject delta = ReplayDelta.diff(before, after);

        assertEquals(
            json("{\"p\":[{\"id\":\"b\",\"x\":4}]}"),
            delta.getAsJsonObject("a")
                .getAsJsonObject("units"));
        assertFalse(delta.has("s"));
    }

    @Test
    void changedThingsCarryOnlyWhatChanged() {
        JsonObject before = json("{\"units\":[{\"id\":\"a\",\"x\":1,\"z\":5,\"fighting\":true,\"kind\":\"archer\"}]}");
        JsonObject after = json("{\"units\":[{\"id\":\"a\",\"x\":2,\"z\":5,\"kind\":\"archer\"}]}");
        JsonObject kept = json(before.toString());

        JsonObject delta = ReplayDelta.diff(before, after);
        ReplayDelta.apply(before, delta);

        assertEquals(
            json("{\"p\":[{\"id\":\"a\",\"x\":2,\"-\":[\"fighting\"]}]}"),
            delta.getAsJsonObject("a")
                .getAsJsonObject("units"));
        assertEquals(after, before);
        assertEquals(json("{\"units\":[{\"id\":\"a\",\"x\":1,\"z\":5,\"fighting\":true,\"kind\":\"archer\"}]}"), kept);
    }

    @Test
    void noChangeIsAnEmptyDelta() {
        JsonObject state = json("{\"elapsed\":3,\"units\":[{\"id\":\"a\",\"x\":1}]}");

        assertTrue(ReplayDelta.isEmpty(ReplayDelta.diff(state, json(state.toString()))));
    }

    @Test
    void diffFromNothingHoldsEverything() {
        JsonObject after = json("{\"elapsed\":3,\"units\":[{\"id\":\"a\",\"x\":1}],\"mobs\":[]}");
        JsonObject state = new JsonObject();

        ReplayDelta.apply(state, ReplayDelta.diff(null, after));

        assertEquals(after, state);
    }
}
