#!/usr/bin/env python3
"""Downloads the lists of cosmetics, emotes, sprays and badges Lunar ships: catalog.py <catalog.json>

Writes one JSON object of all their entries, by where they belong, so the patch can put back one Lunar stops shipping:

  cosmetics/<id>, badges/<id>, sprays/<id>, emotes/<id>    the entry, as in Lunar's cosmetics.json and the others
  emotes.meshes/<name>                                     an entry of emotes.json's meshes
  emotes.props/<file>, emotes.actions/<file>               {}: those two only list files
  files/<path>                                             a file those use, from Lunar's indexes: its sha1, size and
                                                           time
"""
import json
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))  # python -I leaves it out
from lunar_client import launch_data, request  # noqa: E402

FOLDER = "assets/lunar/"
LISTS = ("cosmetics", "badges", "sprays")


def lines(index):
    """{path: "<sha1> <size> <time>"}"""
    return dict(line.split(" ", 1) for line in index.decode().splitlines() if line.strip())


def main(out):
    # The same files for every version.
    textures = launch_data("1.21.11-fabric")["textures"]
    shipped = lines(request(textures["indexUrl"]))

    def read(name):
        return json.loads(request(textures["baseUrl"] + shipped[FOLDER + name].split(" ")[0]))

    catalog = {}
    for name in LISTS:
        catalog.update(("%s/%s" % (name, entry["id"]), entry) for entry in read(name + ".json"))
    emotes = read("emotes/emotes.json")
    catalog.update(("emotes/%s" % entry["id"], entry) for entry in emotes["emotes"])
    catalog.update(("emotes.meshes/" + name, entry) for name, entry in emotes["meshes"].items())
    for name in ("props", "actions"):
        catalog.update(("emotes.%s/%s" % (name, file), {}) for file in emotes[name])
    counts = {name: sum(key.startswith(name + "/") for key in catalog) for name in LISTS + ("emotes",)}
    if not all(counts.values()):
        sys.exit("Lunar ships an empty list: %s" % counts)
    for path, line in {**shipped, **lines(request(textures["jitIndexUrl"]))}.items():
        if any(path.startswith(FOLDER + name + "/") for name in LISTS + ("emotes",)):
            sha1, size, time = line.split(" ")
            catalog["files/" + path] = {"sha1": sha1, "size": int(size), "time": int(time)}
    with open(out, "w", encoding="utf-8") as file:
        json.dump(catalog, file)
    print("Lunar ships " + ", ".join("%d %s" % (count, name) for name, count in counts.items()))


if __name__ == "__main__":
    main(*sys.argv[1:])
