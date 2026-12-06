package com.warofthegods.replay;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

/**
 * The changes from one live state message (see WebMap) to the next, which is most of what a replay holds: a state
 * holds every unit and building, but from half a second to the next only some of them move or change.
 *
 * <p>
 * A delta is {"s": {key: value}, "x": [key], "a": {key: {"u": [object], "r": [id]}}}. "s" holds the top-level values
 * that are new or changed, and "x" the ones that are gone. "a" holds, for each list of things (units, buildings,
 * teams...), the things that are new or changed, whole, under "u", and the ids of the ones that are gone under "r".
 * A thing is known by its "id", else its "uuid", else its "x", "y" and "z" (trees), else its place in the list. Any of
 * the three may be missing when empty. The viewer in app.js applies deltas the same way, in applyDelta().
 */
public final class ReplayDelta {

    private ReplayDelta() {}

    /** The changes that turn before into after; before may be null, for everything in after. */
    public static JsonObject diff(JsonObject before, JsonObject after) {
        JsonObject delta = new JsonObject();
        JsonObject set = new JsonObject();
        JsonArray removed = new JsonArray();
        JsonObject arrays = new JsonObject();
        for (Map.Entry<String, JsonElement> entry : after.entrySet()) {
            String key = entry.getKey();
            JsonElement value = entry.getValue();
            JsonElement old = before == null ? null : before.get(key);
            if (value != null && value.isJsonArray() && isList(value.getAsJsonArray())) {
                JsonObject changes = diffList(
                    old != null && old.isJsonArray() ? old.getAsJsonArray() : null,
                    value.getAsJsonArray());
                if (changes != null) {
                    arrays.add(key, changes);
                }
            } else if (old == null || !old.equals(value)) {
                set.add(key, value);
            }
        }
        if (before != null) {
            for (Map.Entry<String, JsonElement> entry : before.entrySet()) {
                if (!after.has(entry.getKey())) {
                    removed.add(new JsonPrimitive(entry.getKey()));
                }
            }
        }
        if (!set.entrySet()
            .isEmpty()) {
            delta.add("s", set);
        }
        if (removed.size() > 0) {
            delta.add("x", removed);
        }
        if (!arrays.entrySet()
            .isEmpty()) {
            delta.add("a", arrays);
        }
        return delta;
    }

    /** Applies a delta to a state, changing it in place. */
    public static void apply(JsonObject state, JsonObject delta) {
        if (delta.has("s")) {
            for (Map.Entry<String, JsonElement> entry : delta.getAsJsonObject("s")
                .entrySet()) {
                state.add(entry.getKey(), entry.getValue());
            }
        }
        if (delta.has("x")) {
            for (JsonElement key : delta.getAsJsonArray("x")) {
                state.remove(key.getAsString());
            }
        }
        if (delta.has("a")) {
            for (Map.Entry<String, JsonElement> entry : delta.getAsJsonObject("a")
                .entrySet()) {
                JsonElement old = state.get(entry.getKey());
                JsonArray list = old != null && old.isJsonArray() ? old.getAsJsonArray() : new JsonArray();
                state.add(
                    entry.getKey(),
                    applyList(
                        list,
                        entry.getValue()
                            .getAsJsonObject()));
            }
        }
    }

    /** Whether the delta changes nothing. */
    public static boolean isEmpty(JsonObject delta) {
        return delta.entrySet()
            .isEmpty();
    }

    /** A list of things, diffed thing by thing: one that is empty or holds only objects. */
    private static boolean isList(JsonArray array) {
        for (JsonElement element : array) {
            if (!element.isJsonObject()) {
                return false;
            }
        }
        return true;
    }

    private static JsonObject diffList(JsonArray before, JsonArray after) {
        Map<String, JsonElement> old = before == null ? new HashMap<>() : byKey(before);
        Map<String, JsonElement> now = byKey(after);
        JsonArray updated = new JsonArray();
        JsonArray removed = new JsonArray();
        for (Map.Entry<String, JsonElement> entry : now.entrySet()) {
            JsonElement was = old.get(entry.getKey());
            if (was == null || !was.equals(entry.getValue())) {
                updated.add(entry.getValue());
            }
        }
        for (String key : old.keySet()) {
            if (!now.containsKey(key)) {
                removed.add(new JsonPrimitive(key));
            }
        }
        if (updated.size() == 0 && removed.size() == 0 && before != null) {
            return null;
        }
        JsonObject changes = new JsonObject();
        if (updated.size() > 0) {
            changes.add("u", updated);
        }
        if (removed.size() > 0) {
            changes.add("r", removed);
        }
        return changes;
    }

    private static JsonArray applyList(JsonArray list, JsonObject changes) {
        Map<String, JsonElement> things = byKey(list);
        if (changes.has("r")) {
            for (JsonElement key : changes.getAsJsonArray("r")) {
                things.remove(key.getAsString());
            }
        }
        if (changes.has("u")) {
            JsonArray updated = changes.getAsJsonArray("u");
            for (int i = 0; i < updated.size(); i++) {
                JsonObject thing = updated.get(i)
                    .getAsJsonObject();
                things.put(key(thing, things.size()), thing);
            }
        }
        JsonArray result = new JsonArray();
        for (JsonElement thing : things.values()) {
            result.add(thing);
        }
        return result;
    }

    private static Map<String, JsonElement> byKey(JsonArray array) {
        Map<String, JsonElement> result = new LinkedHashMap<>();
        for (int i = 0; i < array.size(); i++) {
            JsonElement element = array.get(i);
            result.put(key(element.getAsJsonObject(), i), element);
        }
        return result;
    }

    /** What a thing in a list is known by, the same for it in every state. */
    static String key(JsonObject thing, int index) {
        if (thing.has("id")) {
            return thing.get("id")
                .getAsString();
        }
        if (thing.has("uuid")) {
            return thing.get("uuid")
                .getAsString();
        }
        if (thing.has("x") && thing.has("y") && thing.has("z")) {
            return thing.get("x")
                .getAsString() + ","
                + thing.get("y")
                    .getAsString()
                + ","
                + thing.get("z")
                    .getAsString();
        }
        return "#" + index;
    }
}
