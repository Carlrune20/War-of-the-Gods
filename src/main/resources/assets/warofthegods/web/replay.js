// War of the Gods replays on the web map. A replay (.wotgreplay) is gzipped JSON, one object per line: a header with
// the game message, the map's chunks as the web map draws them, the live state twice a second (whole once a minute,
// as changes in between) and an end line with the game's summary. See ReplayFile.java and ReplayDelta.java.
//
// app.js plays one through the same handle() the live socket feeds, so a replay looks just like the live map. This
// file reads the replay, works out the state and the map at any time, and runs the play bar.
"use strict";

(function () {
    // ------------------------------------------------------------------ reading

    // The text of a gzipped file, as much of it as there is: a replay still being recorded, or cut short by a
    // crash, ends part way through, which the browser counts as an error at the end.
    async function gunzipText(blob) {
        const reader = blob.stream().pipeThrough(new DecompressionStream("gzip")).getReader();
        const decoder = new TextDecoder();
        const parts = [];
        try {
            for (;;) {
                const {done, value} = await reader.read();
                if (done) {
                    break;
                }
                parts.push(decoder.decode(value, {stream: true}));
            }
        } catch (error) {
            if (!parts.length) {
                throw new Error("This is not a War of the Gods replay");
            }
        }
        return parts.join("");
    }

    function base64Bytes(text) {
        const binary = atob(text);
        const bytes = new Uint8Array(binary.length);
        for (let i = 0; i < binary.length; i++) {
            bytes[i] = binary.charCodeAt(i);
        }
        return bytes;
    }

    // What a thing in a list is known by, as in ReplayDelta.key().
    function thingKey(thing, index) {
        if (thing.id !== undefined) {
            return String(thing.id);
        }
        if (thing.uuid !== undefined) {
            return String(thing.uuid);
        }
        if (thing.x !== undefined && thing.y !== undefined && thing.z !== undefined) {
            return thing.x + "," + thing.y + "," + thing.z;
        }
        return "#" + index;
    }

    function applyDelta(state, delta) {
        if (delta.s) {
            Object.assign(state, delta.s);
        }
        if (delta.x) {
            for (const key of delta.x) {
                delete state[key];
            }
        }
        if (delta.a) {
            for (const [key, changes] of Object.entries(delta.a)) {
                const things = new Map();
                (state[key] || []).forEach((thing, i) => things.set(thingKey(thing, i), thing));
                for (const gone of changes.r || []) {
                    things.delete(gone);
                }
                for (const thing of changes.u || []) {
                    things.set(thingKey(thing, things.size), thing);
                }
                // Format 2: changed things carry only the fields that changed, and under "-" the ones they lost.
                for (const patch of changes.p || []) {
                    const key = thingKey(patch, -1);
                    const thing = Object.assign({}, things.get(key), patch);
                    delete thing["-"];
                    for (const lost of patch["-"] || []) {
                        delete thing[lost];
                    }
                    things.set(key, thing);
                }
                state[key] = [...things.values()];
            }
        }
    }

    class Replay {
        constructor(text, name) {
            this.name = name;
            this.header = null;
            this.summary = null;
            this.states = []; // {at, key: state} or {at, delta}
            this.keys = []; // indexes into states of whole states
            this.chunks = new Map(); // "tx,tz" -> [{at, index, bytes}]
            this.length = 0;
            const lines = text.split("\n");
            for (const line of lines) {
                if (!line) {
                    continue;
                }
                let json;
                try {
                    json = JSON.parse(line);
                } catch (error) {
                    // Half a line where a crash cut the file off; it plays up to there.
                    break;
                }
                if (!this.header) {
                    if (json.t !== "header") {
                        throw new Error("This is not a War of the Gods replay");
                    }
                    this.header = json;
                    continue;
                }
                this.length = Math.max(this.length, json.at || 0);
                if (json.t === "key") {
                    this.keys.push(this.states.length);
                    this.states.push({at: json.at, key: json.state});
                } else if (json.t === "delta") {
                    this.states.push({at: json.at, delta: json.d});
                } else if (json.t === "chunks") {
                    const tile = json.tx + "," + json.tz;
                    let list = this.chunks.get(tile);
                    if (!list) {
                        list = [];
                        this.chunks.set(tile, list);
                    }
                    for (const [index, data] of json.c) {
                        list.push({at: json.at, index, data});
                    }
                } else if (json.t === "end") {
                    this.summary = json.summary;
                }
            }
            if (!this.header) {
                throw new Error("This replay is empty");
            }
            if (!this.keys.length) {
                throw new Error("This replay holds no game yet");
            }
            this.mapId = "replay-" + name + "-" + Math.random().toString(36).slice(2);
        }

        static async fromBlob(blob, name) {
            return new Replay(await gunzipText(blob), name);
        }

        gameMessage() {
            return Object.assign({}, this.header.game, {mapId: this.mapId});
        }

        // The tile's version at a time: how many of its chunk versions had been written by then, at least 1, as
        // chunks not drawn yet show as first drawn. Versions only ever go up with time, and differ for different
        // contents, which is all app.js asks of them.
        tileVersion(tile, at) {
            const list = this.chunks.get(tile);
            let count = 0;
            for (const chunk of list) {
                if (chunk.at > at) {
                    break;
                }
                count++;
            }
            return Math.max(1, count);
        }

        // Every tile and its version at a time.
        tileVersions(at) {
            const versions = {};
            for (const tile of this.chunks.keys()) {
                versions[tile] = this.tileVersion(tile, at);
            }
            return versions;
        }

        // The tile as app.js reads a fetched one, inflated: "WOTG", format 1, then 64 chunks each as a u32 length
        // and that many bytes (see MapTiles.java). Each chunk as of the given version.
        tileBuffer(tile, version) {
            const list = this.chunks.get(tile) || [];
            const latest = new Array(64).fill(null);
            for (let i = 0; i < list.length; i++) {
                const chunk = list[i];
                if (i < version || latest[chunk.index] === null) {
                    if (!chunk.bytes) {
                        chunk.bytes = base64Bytes(chunk.data);
                        chunk.data = null;
                    }
                    latest[chunk.index] = chunk.bytes;
                }
            }
            let size = 5;
            for (const bytes of latest) {
                size += 4 + (bytes ? bytes.length : 0);
            }
            const buffer = new ArrayBuffer(size);
            const view = new DataView(buffer);
            const out = new Uint8Array(buffer);
            out.set([0x57, 0x4F, 0x54, 0x47, 1], 0);
            let pos = 5;
            for (const bytes of latest) {
                view.setUint32(pos, bytes ? bytes.length : 0);
                pos += 4;
                if (bytes) {
                    out.set(bytes, pos);
                    pos += bytes.length;
                }
            }
            return buffer;
        }
    }

    // ------------------------------------------------------------------ playing

    const SPEEDS = [0.5, 1, 2, 4, 8, 16, 32];

    function clock(seconds) {
        seconds = Math.max(0, Math.floor(seconds));
        const h = Math.floor(seconds / 3600);
        const m = Math.floor(seconds / 60) % 60;
        const s = seconds % 60;
        return (h ? h + ":" + String(m).padStart(2, "0") : m) + ":" + String(s).padStart(2, "0");
    }

    // Plays a replay into the page: send(message) is app.js's handle().
    class Player {
        constructor(replay, send) {
            this.replay = replay;
            this.send = send;
            this.ticks = 0;
            this.speed = 1;
            this.playing = true;
            this.stateIndex = -1;
            this.state = null;
            this.tiles = {};
            this.bar = null;
        }

        start() {
            this.send({type: "game", game: this.replay.gameMessage()});
            this.seek(0);
            this.buildBar();
            let last = performance.now();
            const step = (now) => {
                const dt = Math.min(0.25, (now - last) / 1000);
                last = now;
                if (this.playing) {
                    this.advance(this.ticks + dt * 20 * this.speed);
                }
                this.updateBar();
                requestAnimationFrame(step);
            };
            requestAnimationFrame(step);
        }

        // Plays on to a later time.
        advance(to) {
            const replay = this.replay;
            if (to >= replay.length) {
                to = replay.length;
                if (this.playing) {
                    this.playing = false;
                    this.showSummary();
                }
            }
            let changed = false;
            while (this.stateIndex + 1 < replay.states.length && replay.states[this.stateIndex + 1].at <= to) {
                this.stateIndex++;
                this.applyState(replay.states[this.stateIndex]);
                changed = true;
            }
            this.ticks = to;
            if (changed) {
                this.sendState();
                this.sendTiles();
            }
        }

        applyState(entry) {
            if (entry.key) {
                this.state = JSON.parse(JSON.stringify(entry.key));
            } else if (this.state) {
                applyDelta(this.state, entry.delta);
            }
        }

        // Skips to a time: from the whole state before it, through the changes since.
        seek(to) {
            const replay = this.replay;
            to = Math.max(0, Math.min(to, replay.length));
            let key = replay.keys[0];
            for (const index of replay.keys) {
                if (replay.states[index].at <= to) {
                    key = index;
                } else {
                    break;
                }
            }
            this.stateIndex = key - 1;
            this.state = null;
            this.ticks = to;
            while (this.stateIndex + 1 < replay.states.length
                && (this.stateIndex < key || replay.states[this.stateIndex + 1].at <= to)) {
                this.stateIndex++;
                this.applyState(replay.states[this.stateIndex]);
            }
            this.sendState();
            this.sendTiles();
        }

        sendState() {
            if (!this.state) {
                return;
            }
            // app.js keeps and marks up what it is sent, so it gets copies.
            const message = {type: "state"};
            for (const [key, value] of Object.entries(this.state)) {
                message[key] = Array.isArray(value) ? value.map((v) => (v && typeof v === "object" ? Object.assign({}, v) : v)) : value;
            }
            message.players = message.players || [];
            this.send(message);
        }

        sendTiles() {
            const versions = this.replay.tileVersions(this.ticks);
            const changed = {};
            let any = false;
            for (const [tile, version] of Object.entries(versions)) {
                if (this.tiles[tile] !== version) {
                    this.tiles[tile] = version;
                    changed[tile] = version;
                    any = true;
                }
            }
            if (any) {
                this.send({type: "tiles", tiles: changed});
            }
        }

        // What app.js fetches a tile through instead of the server.
        tile(x, z, version) {
            return Promise.resolve(this.replay.tileBuffer(x + "," + z, version));
        }

        setSpeed(speed) {
            this.speed = speed;
        }

        toggle() {
            if (!this.playing && this.ticks >= this.replay.length) {
                this.seek(0);
            }
            this.playing = !this.playing;
        }

        // ---------------------------------------------------------- the play bar

        buildBar() {
            const bar = document.createElement("div");
            bar.id = "replay-bar";
            bar.innerHTML =
                "<button type='button' data-act='back' title='Back 30 seconds (left arrow: 10)'>&#x23EA;</button>"
                + "<button type='button' data-act='play' title='Play or pause (space)'>&#x23F8;</button>"
                + "<button type='button' data-act='forward' title='Forward 30 seconds (right arrow: 10)'>&#x23E9;</button>"
                + "<select data-act='speed' title='Speed (+ and -)'></select>"
                + "<input type='range' data-act='seek' min='0' step='1'>"
                + "<span class='replay-time'></span>"
                + "<button type='button' data-act='summary' title='Who won, and what each team made and lost'>Summary</button>";
            document.getElementById("app").appendChild(bar);
            const speed = bar.querySelector("[data-act=speed]");
            for (const option of SPEEDS) {
                const el = document.createElement("option");
                el.value = option;
                el.textContent = option + "x";
                speed.appendChild(el);
            }
            speed.value = String(this.speed);
            speed.addEventListener("change", () => this.setSpeed(Number(speed.value)));
            const seek = bar.querySelector("[data-act=seek]");
            seek.max = String(this.replay.length);
            seek.addEventListener("input", () => this.seek(Number(seek.value)));
            bar.querySelector("[data-act=play]").addEventListener("click", () => this.toggle());
            bar.querySelector("[data-act=back]").addEventListener("click", () => this.seek(this.ticks - 600));
            bar.querySelector("[data-act=forward]").addEventListener("click", () => this.seek(this.ticks + 600));
            bar.querySelector("[data-act=summary]").addEventListener("click", () => this.showSummary());
            document.addEventListener("keydown", (event) => {
                if (event.target instanceof HTMLInputElement && event.target.type !== "range"
                    || event.target instanceof HTMLSelectElement) {
                    return;
                }
                if (event.key === " ") {
                    this.toggle();
                    event.preventDefault();
                } else if (event.key === "ArrowLeft") {
                    this.seek(this.ticks - 200);
                    event.preventDefault();
                } else if (event.key === "ArrowRight") {
                    this.seek(this.ticks + 200);
                    event.preventDefault();
                } else if (event.key === "+" || event.key === "=" || event.key === "-") {
                    const i = SPEEDS.indexOf(this.speed) + (event.key === "-" ? -1 : 1);
                    this.setSpeed(SPEEDS[Math.max(0, Math.min(SPEEDS.length - 1, i))]);
                    speed.value = String(this.speed);
                }
            });
            this.bar = bar;
        }

        updateBar() {
            if (!this.bar) {
                return;
            }
            const seek = this.bar.querySelector("[data-act=seek]");
            if (document.activeElement !== seek) {
                seek.value = String(Math.floor(this.ticks));
            }
            this.bar.querySelector("[data-act=play]").innerHTML = this.playing ? "&#x23F8;" : "&#x25B6;";
            this.bar.querySelector(".replay-time").textContent =
                clock(this.ticks / 20) + " / " + clock(this.replay.length / 20);
        }

        showSummary() {
            let box = document.getElementById("replay-summary");
            if (box) {
                box.remove();
                return;
            }
            box = document.createElement("div");
            box.id = "replay-summary";
            box.appendChild(summaryTable(this.replay));
            const close = document.createElement("button");
            close.type = "button";
            close.textContent = "Close";
            close.addEventListener("click", () => box.remove());
            box.appendChild(close);
            document.getElementById("app").appendChild(box);
        }
    }

    function text(tag, content, className) {
        const el = document.createElement(tag);
        el.textContent = content;
        if (className) {
            el.className = className;
        }
        return el;
    }

    function amounts(object) {
        return Object.entries(object || {}).filter(([, v]) => v).map(([k, v]) => v + " " + k).join(", ") || "none";
    }

    // The game's summary: who played and won, and per team what it gathered, spent, made and lost.
    function summaryTable(replay) {
        const box = document.createElement("div");
        const summary = replay.summary;
        box.appendChild(text("h2", replay.name));
        if (!summary) {
            box.appendChild(text("p", "This replay was cut short, so it has no summary."));
            return box;
        }
        const teams = summary.teams || {};
        const winners = (summary.winners || []).map((id) => (teams[id] ? teams[id].name : id));
        box.appendChild(text("p", (summary.matchup || []).join(" vs ")));
        box.appendChild(text("p", (summary.over ? "Won by " + winners.join(", ") : "Not finished") + " after "
            + clock(summary.seconds), "replay-result"));
        for (const team of Object.values(teams)) {
            const section = document.createElement("section");
            const head = text("h3", team.name + " (" + team.faction + ")" + (team.defeated ? " - defeated"
                + (team.defeatedAt !== undefined ? " at " + clock(team.defeatedAt) : "") : ""));
            head.style.color = team.color;
            section.appendChild(head);
            section.appendChild(text("p", "Tier " + team.tier + ", peak " + team.peakUnits + " units"));
            if (summary.deathmatch) {
                section.appendChild(text("p", "Resources: unlimited (deathmatch)"));
            } else {
                section.appendChild(text("p", "Gathered: " + amounts(team.gathered)));
                section.appendChild(text("p", "Spent: " + amounts(team.spent)));
            }
            if (team.value) {
                const total = (amounts) => Object.values(amounts || {}).reduce((sum, n) => sum + n, 0);
                section.appendChild(text("p", "Worth of units trained " + total(team.value.unitsTrained)
                    + ", units lost " + total(team.value.unitsLost) + ", buildings " + total(team.value.buildings)));
            }
            const table = document.createElement("table");
            const head2 = document.createElement("tr");
            for (const label of ["Unit", "Made", "Lost"]) {
                head2.appendChild(text("th", label));
            }
            table.appendChild(head2);
            for (const [kind, counts] of Object.entries(team.units || {})) {
                const row = document.createElement("tr");
                row.appendChild(text("td", (replay.header.game.unitKinds[kind] || {name: kind}).name));
                row.appendChild(text("td", String(counts.starting + counts.trained)));
                row.appendChild(text("td", String(counts.lost)));
                table.appendChild(row);
            }
            section.appendChild(table);
            const built = Object.entries(team.buildings || {}).map(([type, b]) =>
                (replay.header.game.buildingTypes[type] || {name: type}).name + " " + (b.standing + b.finished)
                + (b.destroyed ? " (" + b.destroyed + " lost)" : "")).join(", ");
            section.appendChild(text("p", "Buildings: " + (built || "none")));
            box.appendChild(section);
        }
        return box;
    }

    window.WotgReplay = {Replay, Player, clock};
})();
