#!/usr/bin/env python3
"""Makes a replay into one web page that plays it, for watching without a server: open the page in a browser.

    python3 tools/replay/viewer.py run/server/replays/game-3-20261206-120000.wotgreplay [-o game-3.html]
    python3 tools/replay/viewer.py --empty -o replay-viewer.html

The page is the web map (src/main/resources/assets/warofthegods/web) with its scripts, styles and icons inlined and
the replay inside it. With --empty it holds no replay and asks for a .wotgreplay file to be opened or dropped on it.
With --link it fetches the replay from beside it instead of holding it, for hosting the two files together.
"""

import argparse
import base64
import json
import os
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
ASSETS = os.path.join(ROOT, "src", "main", "resources", "assets", "warofthegods")
WEB = os.path.join(ASSETS, "web")
GUI = os.path.join(ASSETS, "textures", "gui")


def read(path, mode="r"):
    with open(path, mode, **({} if "b" in mode else {"encoding": "utf-8"})) as f:
        return f.read()


def data_uri(path, mime):
    return "data:" + mime + ";base64," + base64.b64encode(read(path, "rb")).decode("ascii")


def script(text):
    # A script holding "</script>" would end early.
    return "<script>" + text.replace("</script", "<\\/script") + "</script>"


def page(replay_path, name, link):
    html = read(os.path.join(WEB, "index.html"))
    css = read(os.path.join(WEB, "style.css"))
    css = css.replace("url(icons.png)", "url(" + data_uri(os.path.join(GUI, "icons.png"), "image/png") + ")")
    css = css.replace("url(actions.png)", "url(" + data_uri(os.path.join(GUI, "actions.png"), "image/png") + ")")
    html = html.replace('<link rel="stylesheet" href="style.css">', "<style>" + css + "</style>")
    actions = read(os.path.join(GUI, "actions.json"))
    app = read(os.path.join(WEB, "app.js")).replace(
        'fetch("actions.json")',
        "Promise.resolve(new Response(" + json.dumps(actions) + "))")
    setup = ""
    if replay_path:
        replay = {"name": name}
        if link:
            replay["url"] = os.path.basename(replay_path)
        else:
            replay["base64"] = base64.b64encode(read(replay_path, "rb")).decode("ascii")
        setup = script("window.WOTG_REPLAY = " + json.dumps(replay) + ";")
    for file_name in ["blocks.js", "render.js", "replay.js"]:
        html = html.replace('<script src="' + file_name + '"></script>', script(read(os.path.join(WEB, file_name))))
    html = html.replace('<script src="app.js"></script>', setup + script(app))
    title = "War of the Gods replay" + (" - " + name if name else "")
    return html.replace("<title>War of the Gods</title>", "<title>" + title + "</title>")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("replay", nargs="?", help="the .wotgreplay file")
    parser.add_argument("-o", "--output", help="the page to write; by default the replay's name with .html")
    parser.add_argument("--empty", action="store_true", help="make a page that opens replays rather than holding one")
    parser.add_argument("--link", action="store_true", help="fetch the replay from beside the page")
    args = parser.parse_args()
    if not args.replay and not args.empty:
        parser.error("give a replay, or --empty")
    name = ""
    if args.replay:
        name = os.path.basename(args.replay)
        if name.endswith(".wotgreplay"):
            name = name[: -len(".wotgreplay")]
    output = args.output or ((os.path.splitext(args.replay)[0] if args.replay else "replay-viewer") + ".html")
    with open(output, "w", encoding="utf-8") as f:
        f.write(page(None if args.empty else args.replay, name, args.link))
    print("Wrote " + output)


if __name__ == "__main__":
    sys.exit(main())
