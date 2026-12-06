package com.warofthegods.replay;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

/**
 * Sums up a game for balancing, from the live states a replay records: who won and how long it took, which gods
 * played, and for each team the units it trained and lost, the resources it gathered and spent, and the buildings it
 * raised and lost.
 *
 * <p>
 * It is read off the states, half a second apart, rather than counted where things happen in the game: a unit that
 * shows up is trained (or spawned), one that is gone has died, and resources that go up were gathered (or traded or
 * prayed for) while those that go down were spent. A unit trained and killed within one half second is missed, and
 * gathering and spending in the same half second cancel out; neither changes the picture over a game.
 */
public final class ReplayStats {

    private static final class TeamStats {

        String name = "";
        String color = "";
        String faction = "";
        String ai = "";
        int age = 1;
        boolean defeated;
        int peakUnits;
        int finalUnits;
        long defeatedAt = -1;
        final Map<String, Long> gathered = new LinkedHashMap<>();
        final Map<String, Long> spent = new LinkedHashMap<>();
        final Map<String, Long> last = new HashMap<>();
        final Map<String, Long> finalResources = new LinkedHashMap<>();
        final Map<String, int[]> units = new TreeMap<>();
        final Map<String, int[]> buildings = new TreeMap<>();
        final java.util.List<String> upgrades = new java.util.ArrayList<>();
        /** Resources that went into units trained, units lost and buildings laid out, by what they cost. */
        final Map<String, Long> unitValue = new LinkedHashMap<>();
        final Map<String, Long> lostValue = new LinkedHashMap<>();
        final Map<String, Long> buildingValue = new LinkedHashMap<>();
    }

    /** Indexes into the counts of units: present at the start, trained, lost. */
    private static final int STARTING = 0, TRAINED = 1, LOST = 2;
    /** Indexes into the counts of buildings: standing at the start, laid out, finished, destroyed. */
    private static final int STANDING = 0, LAID_OUT = 1, FINISHED = 2, DESTROYED = 3;

    private final Map<String, TeamStats> teams = new LinkedHashMap<>();
    /** Each unit seen in the last state: id to {team, kind}. */
    private Map<String, String[]> units = new HashMap<>();
    /** Each building seen in the last state: id to {team, type, complete}. */
    private Map<String, String[]> buildings = new HashMap<>();
    private boolean first = true;
    private long firstElapsed = -1;
    private long lastElapsed;
    private JsonArray winners;
    /** What units and buildings cost, as the recording's header has it, or null. */
    private JsonObject costs;
    private boolean deathmatch;
    /** Whether the game was over by the last state. */
    private boolean over;

    /** What each unit and building costs, from the replay's header, for the value of what teams made and lost. */
    public void setCosts(JsonObject costs) {
        this.costs = costs;
    }

    /** Adds what one of the kind of thing costs to the totals. */
    private void addCost(Map<String, Long> totals, String group, String kind) {
        if (costs == null || !costs.has(group)) {
            return;
        }
        JsonElement cost = costs.getAsJsonObject(group)
            .get(kind);
        if (cost == null || !cost.isJsonObject()) {
            return;
        }
        for (Map.Entry<String, JsonElement> entry : cost.getAsJsonObject()
            .entrySet()) {
            totals.merge(
                entry.getKey(),
                entry.getValue()
                    .getAsLong(),
                Long::sum);
        }
    }

    /** Takes in the next state. */
    public void add(JsonObject state) {
        long elapsed = state.has("elapsed") ? state.get("elapsed")
            .getAsLong() : lastElapsed;
        if (firstElapsed < 0) {
            firstElapsed = elapsed;
        }
        lastElapsed = elapsed;
        if (state.has("winners")) {
            winners = state.getAsJsonArray("winners");
        }
        // In a deathmatch resources are endless and what teams hold means nothing, so it is not counted.
        boolean endless = state.has("deathmatch") && state.get("deathmatch")
            .getAsBoolean();
        deathmatch |= endless;
        for (JsonElement element : array(state, "teams")) {
            JsonObject json = element.getAsJsonObject();
            TeamStats team = team(string(json, "id"));
            team.name = string(json, "name");
            team.color = string(json, "color");
            team.faction = string(json, "faction");
            team.ai = string(json, "ai");
            team.age = json.has("age") ? json.get("age")
                .getAsInt() : team.age;
            if (json.has("defeated") && !team.defeated) {
                team.defeated = true;
                team.defeatedAt = elapsed;
            }
            team.upgrades.clear();
            for (JsonElement upgrade : array(json, "upgrades")) {
                team.upgrades.add(upgrade.getAsString());
            }
            if (json.has("resources")) {
                for (Map.Entry<String, JsonElement> entry : json.getAsJsonObject("resources")
                    .entrySet()) {
                    String resource = entry.getKey();
                    long amount = entry.getValue()
                        .getAsLong();
                    Long before = team.last.put(resource, amount);
                    team.finalResources.put(resource, amount);
                    team.gathered.putIfAbsent(resource, 0L);
                    team.spent.putIfAbsent(resource, 0L);
                    if (endless) {
                        continue;
                    }
                    if (before != null && amount > before) {
                        team.gathered.put(resource, team.gathered.get(resource) + amount - before);
                    } else if (before != null && amount < before) {
                        team.spent.put(resource, team.spent.get(resource) + before - amount);
                    }
                }
            }
        }

        // Once the game is over its units and buildings are cleared away; that is not fighting, so it is not counted.
        if (over) {
            return;
        }
        over = winners != null;

        Map<String, String[]> nowUnits = new HashMap<>();
        Map<String, Integer> counts = new HashMap<>();
        for (JsonElement element : array(state, "units")) {
            JsonObject json = element.getAsJsonObject();
            String id = string(json, "id");
            String[] unit = { string(json, "team"), string(json, "kind") };
            nowUnits.put(id, unit);
            counts.merge(unit[0], 1, Integer::sum);
            if (!units.containsKey(id)) {
                count(team(unit[0]).units, unit[1], first ? STARTING : TRAINED, 3);
                if (!first) {
                    addCost(team(unit[0]).unitValue, "units", unit[1]);
                }
            }
        }
        for (Map.Entry<String, String[]> entry : units.entrySet()) {
            if (!nowUnits.containsKey(entry.getKey())) {
                String[] unit = entry.getValue();
                count(team(unit[0]).units, unit[1], LOST, 3);
                addCost(team(unit[0]).lostValue, "units", unit[1]);
            }
        }
        units = nowUnits;
        for (Map.Entry<String, TeamStats> entry : teams.entrySet()) {
            int count = counts.getOrDefault(entry.getKey(), 0);
            entry.getValue().finalUnits = count;
            entry.getValue().peakUnits = Math.max(entry.getValue().peakUnits, count);
        }

        Map<String, String[]> nowBuildings = new HashMap<>();
        for (JsonElement element : array(state, "buildings")) {
            JsonObject json = element.getAsJsonObject();
            String id = string(json, "id");
            boolean complete = json.has("complete") && json.get("complete")
                .getAsBoolean();
            String[] building = { string(json, "team"), string(json, "type"), complete ? "1" : "0" };
            nowBuildings.put(id, building);
            String[] before = buildings.get(id);
            Map<String, int[]> counts2 = team(building[0]).buildings;
            if (before == null) {
                count(counts2, building[1], first ? STANDING : LAID_OUT, 4);
                if (!first) {
                    addCost(team(building[0]).buildingValue, "buildings", building[1]);
                }
                if (complete && !first) {
                    count(counts2, building[1], FINISHED, 4);
                }
            } else if (complete && "0".equals(before[2])) {
                count(counts2, building[1], FINISHED, 4);
            }
        }
        for (Map.Entry<String, String[]> entry : buildings.entrySet()) {
            if (!nowBuildings.containsKey(entry.getKey())) {
                String[] building = entry.getValue();
                count(team(building[0]).buildings, building[1], DESTROYED, 4);
            }
        }
        buildings = nowBuildings;
        first = false;
    }

    /** Seconds of game time seen. */
    public long seconds() {
        return firstElapsed < 0 ? 0 : lastElapsed;
    }

    /** The summary as JSON, for tools that compare many games. */
    public JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("seconds", seconds());
        json.addProperty("over", winners != null);
        json.add("winners", winners == null ? new JsonArray() : winners);
        if (deathmatch) {
            json.addProperty("deathmatch", true);
        }
        JsonArray matchup = new JsonArray();
        JsonObject teamsJson = new JsonObject();
        for (Map.Entry<String, TeamStats> entry : teams.entrySet()) {
            TeamStats team = entry.getValue();
            matchup.add(new JsonPrimitive(team.name + " (" + team.faction + ")"));
            JsonObject t = new JsonObject();
            t.addProperty("name", team.name);
            t.addProperty("color", team.color);
            t.addProperty("faction", team.faction);
            if (!team.ai.isEmpty()) {
                t.addProperty("ai", team.ai);
            }
            t.addProperty("tier", team.age);
            t.addProperty("defeated", team.defeated);
            if (team.defeatedAt >= 0) {
                t.addProperty("defeatedAt", team.defeatedAt);
            }
            t.addProperty("peakUnits", team.peakUnits);
            t.addProperty("finalUnits", team.finalUnits);
            t.add("gathered", longs(team.gathered));
            t.add("spent", longs(team.spent));
            t.add("finalResources", longs(team.finalResources));
            if (costs != null) {
                JsonObject value = new JsonObject();
                value.add("unitsTrained", longs(team.unitValue));
                value.add("unitsLost", longs(team.lostValue));
                value.add("buildings", longs(team.buildingValue));
                t.add("value", value);
            }
            JsonObject unitsJson = new JsonObject();
            for (Map.Entry<String, int[]> unit : team.units.entrySet()) {
                JsonObject u = new JsonObject();
                u.addProperty("starting", unit.getValue()[STARTING]);
                u.addProperty("trained", unit.getValue()[TRAINED]);
                u.addProperty("lost", unit.getValue()[LOST]);
                unitsJson.add(unit.getKey(), u);
            }
            t.add("units", unitsJson);
            JsonObject buildingsJson = new JsonObject();
            for (Map.Entry<String, int[]> building : team.buildings.entrySet()) {
                JsonObject b = new JsonObject();
                b.addProperty("standing", building.getValue()[STANDING]);
                b.addProperty("laidOut", building.getValue()[LAID_OUT]);
                b.addProperty("finished", building.getValue()[FINISHED]);
                b.addProperty("destroyed", building.getValue()[DESTROYED]);
                buildingsJson.add(building.getKey(), b);
            }
            t.add("buildings", buildingsJson);
            JsonArray upgrades = new JsonArray();
            for (String upgrade : team.upgrades) {
                upgrades.add(new JsonPrimitive(upgrade));
            }
            t.add("upgrades", upgrades);
            teamsJson.add(entry.getKey(), t);
        }
        json.add("matchup", matchup);
        json.add("teams", teamsJson);
        return json;
    }

    /** The summary as a few lines of text, for chat and for reading. */
    public static java.util.List<String> lines(JsonObject summary) {
        java.util.List<String> lines = new java.util.ArrayList<>();
        JsonObject teams = summary.getAsJsonObject("teams");
        StringBuilder winners = new StringBuilder();
        for (JsonElement winner : summary.getAsJsonArray("winners")) {
            JsonObject team = teams.has(winner.getAsString()) ? teams.getAsJsonObject(winner.getAsString()) : null;
            if (winners.length() > 0) {
                winners.append(", ");
            }
            winners.append(team == null ? winner.getAsString() : string(team, "name"));
        }
        StringBuilder matchup = new StringBuilder();
        for (JsonElement side : summary.getAsJsonArray("matchup")) {
            matchup.append(matchup.length() > 0 ? " vs " : "")
                .append(side.getAsString());
        }
        lines.add(matchup.toString());
        long seconds = summary.get("seconds")
            .getAsLong();
        lines.add(
            (summary.get("over")
                .getAsBoolean() ? "Won by " + winners : "Not finished") + " after " + clock(seconds));
        for (Map.Entry<String, JsonElement> entry : teams.entrySet()) {
            JsonObject team = entry.getValue()
                .getAsJsonObject();
            StringBuilder line = new StringBuilder();
            line.append(string(team, "name"))
                .append(": tier ")
                .append(
                    team.get("tier")
                        .getAsInt())
                .append(", peak ")
                .append(
                    team.get("peakUnits")
                        .getAsInt())
                .append(" units");
            if (team.get("defeated")
                .getAsBoolean()) {
                line.append(", defeated")
                    .append(
                        team.has("defeatedAt") ? " at " + clock(
                            team.get("defeatedAt")
                                .getAsLong())
                            : "");
            }
            lines.add(line.toString());
            if (summary.has("deathmatch")) {
                lines.add("  resources: unlimited (deathmatch)");
            } else {
                lines.add("  gathered " + resources(team.getAsJsonObject("gathered")));
                lines.add("  spent " + resources(team.getAsJsonObject("spent")));
            }
            if (team.has("value")) {
                JsonObject value = team.getAsJsonObject("value");
                lines.add(
                    "  worth of units trained " + total(value.getAsJsonObject("unitsTrained"))
                        + ", units lost "
                        + total(value.getAsJsonObject("unitsLost"))
                        + ", buildings "
                        + total(value.getAsJsonObject("buildings"))
                        + " (resources)");
            }
            StringBuilder trained = new StringBuilder();
            for (Map.Entry<String, JsonElement> unit : team.getAsJsonObject("units")
                .entrySet()) {
                JsonObject u = unit.getValue()
                    .getAsJsonObject();
                int made = u.get("starting")
                    .getAsInt()
                    + u.get("trained")
                        .getAsInt();
                trained.append(trained.length() > 0 ? ", " : "")
                    .append(unit.getKey())
                    .append(' ')
                    .append(made)
                    .append('/')
                    .append(
                        u.get("lost")
                            .getAsInt());
            }
            lines.add("  units made/lost: " + (trained.length() == 0 ? "none" : trained));
            StringBuilder built = new StringBuilder();
            for (Map.Entry<String, JsonElement> building : team.getAsJsonObject("buildings")
                .entrySet()) {
                JsonObject b = building.getValue()
                    .getAsJsonObject();
                int made = b.get("standing")
                    .getAsInt()
                    + b.get("finished")
                        .getAsInt();
                built.append(built.length() > 0 ? ", " : "")
                    .append(building.getKey())
                    .append(' ')
                    .append(made)
                    .append('/')
                    .append(
                        b.get("destroyed")
                            .getAsInt());
            }
            lines.add("  buildings up/lost: " + (built.length() == 0 ? "none" : built));
        }
        return lines;
    }

    /** Seconds as m:ss, or h:mm:ss from an hour. */
    public static String clock(long seconds) {
        long hours = seconds / 3600;
        long minutes = seconds / 60 % 60;
        long secs = seconds % 60;
        return hours > 0 ? String.format("%d:%02d:%02d", hours, minutes, secs)
            : String.format("%d:%02d", minutes, secs);
    }

    /** The amounts added up, all resources alike. */
    private static long total(JsonObject amounts) {
        long sum = 0;
        for (Map.Entry<String, JsonElement> entry : amounts.entrySet()) {
            sum += entry.getValue()
                .getAsLong();
        }
        return sum;
    }

    private static String resources(JsonObject amounts) {
        StringBuilder text = new StringBuilder();
        for (Map.Entry<String, JsonElement> entry : amounts.entrySet()) {
            text.append(text.length() > 0 ? ", " : "")
                .append(
                    entry.getValue()
                        .getAsLong())
                .append(' ')
                .append(entry.getKey());
        }
        return text.length() == 0 ? "nothing" : text.toString();
    }

    private TeamStats team(String id) {
        return teams.computeIfAbsent(id, key -> new TeamStats());
    }

    private static void count(Map<String, int[]> counts, String key, int index, int size) {
        counts.computeIfAbsent(key, k -> new int[size])[index]++;
    }

    private static JsonObject longs(Map<String, Long> values) {
        JsonObject json = new JsonObject();
        for (Map.Entry<String, Long> entry : values.entrySet()) {
            json.addProperty(entry.getKey(), entry.getValue());
        }
        return json;
    }

    private static JsonArray array(JsonObject json, String key) {
        JsonElement element = json.get(key);
        return element != null && element.isJsonArray() ? element.getAsJsonArray() : new JsonArray();
    }

    private static String string(JsonObject json, String key) {
        JsonElement element = json.get(key);
        return element == null || element.isJsonNull() ? "" : element.getAsString();
    }
}
