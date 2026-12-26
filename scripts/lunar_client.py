#!/usr/bin/env python3
"""Lunar Client without its launcher, for CI: downloads it, for Verity to run as prepared clients. The record workflow
runs it here, and publishes it with the recording for the patch's CI.

  targets                       print, as JSON, every Minecraft version and loader the patch can run in: Lunar's Forge and
                                Fabric modules (the others load no mods), releases only
  fetch <dir> <target>...       ask Lunar's launch API for each target's build (1.8.9-forge) and download it into <dir>,
                                and write <dir>/<target>.json, the client file Verity starts it from (Verity's README,
                                "Prepared clients")
  jar <file>                    download only lunar.jar, the same for every version, to compile against

Each target has its own data folder, <dir>/<target>/ (-Dlunar.dataDir): the jars and external files in offline/multiver/,
where Lunar looks for them, natives/ and textures/ (the cosmetic, emote, spray and badge lists are there). Files the
targets share are downloaded once, into <dir>/files/, and linked; so is Lunar's Java, in <dir>/jre/.

The games start with lunar-replay's Launch and look every server up in <dir>/setup/, so <dir> also needs lunar-replay.jar
and the setup folder that lunar-replay's serve or record writes (--setup).

Nothing in ~/.lunarclient is read or written. Only the standard library.
"""
import hashlib
import json
import os
import platform
import shutil
import sys
import tarfile
import time
import urllib.request
import uuid
import zipfile
from concurrent.futures import ThreadPoolExecutor

LAUNCH_API = "https://api.lunarclientprod.com/launcher/launch"
VERSIONS_API = "https://api.lunarclientprod.com/launcher/metadata/versions/lunar?branch=master"
MOD_LOADERS = ("forge", "fabric")
LAUNCHER_VERSION = "3.8.5"
USER_AGENT = "Lunar Client Launcher v" + LAUNCHER_VERSION
MAIN_CLASS = "ing.prometheusreengineer.minecraft.lunar.replay.Launch"
REPLAY = "lunar-replay.jar"
RELEASE = "no-canary"
# During a rollout every installation gets either the new build or, with this prefix, the release it's compared against.
CONTROL = "control:"


def request(url, data=None):
    headers = {"User-Agent": USER_AGENT}
    if data is not None:
        headers["Content-Type"] = "application/json"
        data = json.dumps(data).encode()
    for attempt in range(5):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, data, headers), timeout=120) as response:
                return response.read()
        except OSError as error:
            if attempt == 4:
                raise SystemExit("cannot download %s: %s" % (url, error))
            time.sleep(5 * (attempt + 1))


def save(url, sha1, target):
    """Downloads to target unless it's there with that sha1 already."""
    if os.path.isfile(target):
        with open(target, "rb") as existing:
            if hashlib.sha1(existing.read()).hexdigest() == sha1:
                return target
    data = request(url)
    actual = hashlib.sha1(data).hexdigest()
    if sha1 and actual != sha1:
        raise SystemExit("%s: sha1 %s, expected %s" % (url, actual, sha1))
    os.makedirs(os.path.dirname(os.path.abspath(target)), exist_ok=True)
    with open(target + ".part", "wb") as out:
        out.write(data)
    os.replace(target + ".part", target)
    return target


def save_all(root, wanted):
    """Each {target: (url, sha1)}, downloaded once per sha1 and linked."""
    def cached(sha1):
        return os.path.join(root, "files", sha1[:2], sha1)

    with ThreadPoolExecutor(16) as pool:
        list(pool.map(lambda item: save(item[1], item[0], cached(item[0])),
                      {sha1: url for url, sha1 in wanted.values()}.items()))
    for target, (_, sha1) in wanted.items():
        os.makedirs(os.path.dirname(target), exist_ok=True)
        if os.path.lexists(target):
            os.remove(target)
        try:
            os.link(cached(sha1), target)
        except OSError:  # another drive, or too many links
            shutil.copyfile(cached(sha1), target)


def launch_data(target):
    """A fresh, random installation every time: nothing ties a CI run to anyone. Some are given a canary build: asked
    again, for what players run."""
    version, _, module = target.rpartition("-")
    if module not in MOD_LOADERS:
        raise SystemExit("%s: the loader must be one of %s" % (target, ", ".join(MOD_LOADERS)))
    for _ in range(20):
        data = json.loads(request(LAUNCH_API, {
            "hwid": str(uuid.uuid4()), "hwid_private": str(uuid.uuid4()), "installation_id": str(uuid.uuid4()),
            "os": sys.platform if sys.platform in ("win32", "darwin") else "linux", "os_release": platform.release(),
            "arch": "x64", "launcher_version": LAUNCHER_VERSION, "version": version, "branch": "master",
            "launch_type": "OFFLINE", "module": module,
        }))
        if not data.get("success"):
            raise SystemExit("Lunar's launch API refused %s: %s" % (target, json.dumps(data)[:500]))
        token = data.get("canaryToken", RELEASE)
        if token == RELEASE or token.startswith(CONTROL):
            return data
    raise SystemExit("Lunar's launch API only gave canary builds of " + target)


def targets():
    """What Lunar's launcher offers: each Minecraft version's modules, without release candidates, pre-releases and
    snapshots ("26.4-rc-1")."""
    found = []
    for major in json.loads(request(VERSIONS_API))["versions"]:
        for version in major["subversions"]:
            if all(part.isdigit() for part in version["id"].split(".")):
                found += [{"minecraft": version["id"], "loader": module["id"]} for module in version.get("modules", [])
                          if module["id"] in MOD_LOADERS]
    if not found:
        raise SystemExit("Lunar's versions metadata lists no Forge or Fabric version")
    found.sort(key=lambda target: ([int(part) for part in target["minecraft"].split(".")], target["loader"]))
    print(json.dumps(found))


def java_runtime(root, jre):
    """Lunar's own Java for the version, unpacked once; its java, relative to root."""
    download = jre["download"]
    name = os.path.basename(download["url"])[:-len(download["extension"]) - 1]
    folder = os.path.join(root, "jre", name)
    if not os.path.isdir(folder):
        archive = os.path.join(root, "jre", name + "." + download["extension"])
        save(download["url"], None, archive)
        partial = folder + ".part"
        shutil.rmtree(partial, ignore_errors=True)
        if download["extension"] == "zip":
            with zipfile.ZipFile(archive) as zipped:
                zipped.extractall(partial)
        else:
            with tarfile.open(archive) as tarred:
                tarred.extractall(partial)
        os.replace(partial, folder)
        os.remove(archive)
    java = os.path.join(folder, *jre["executablePathInArchive"])
    # java.exe, not javaw.exe: the game's output goes to the console.
    if sys.platform == "win32":
        java = os.path.join(os.path.dirname(java), "java.exe")
    os.chmod(java, 0o755)
    return os.path.relpath(java, root).replace(os.sep, "/")


def fetch(target, root):
    data = launch_data(target)
    version, _, module = target.rpartition("-")
    folder = os.path.join(root, target)
    multiver = os.path.join(folder, "offline", "multiver")
    natives = os.path.join(folder, "natives")
    artifacts = data["launchTypeData"]["artifacts"]
    wanted, native_zips = {}, []
    for artifact in artifacts:
        path = os.path.join(multiver, *artifact["name"].split("/"))
        if artifact["type"] == "NATIVES":
            path = os.path.join(folder, "native-zips", artifact["name"])
            native_zips.append(path)
        wanted[path] = (artifact["url"], artifact["sha1"])

    # One "<path> <sha1> <size> <time>" line per file. The JIT index lists the ones Lunar downloads when it needs them.
    textures = data["textures"]
    assets = os.path.join(folder, "textures")
    index = save(textures["indexUrl"], textures["indexSha1"], os.path.join(root, "files", "index-" + target))
    with open(index, encoding="utf-8") as lines:
        for line in lines:
            if line.strip():
                path, sha1 = line.split(" ")[:2]
                wanted[os.path.join(assets, *path.split("/"))] = (textures["baseUrl"] + sha1, sha1)
    wanted[os.path.join(assets, "assets", "lunar", "jit_index")] = (textures["jitIndexUrl"], textures["jitIndexSha1"])
    save_all(root, wanted)

    os.makedirs(natives, exist_ok=True)
    for archive in native_zips:
        with zipfile.ZipFile(archive) as zipped:
            zipped.extractall(natives)
    for name in os.listdir(natives):
        if os.path.isfile(os.path.join(natives, name)):
            os.chmod(os.path.join(natives, name), 0o755)

    class_path = [artifact["name"] for artifact in artifacts if artifact["type"] == "CLASS_PATH"]
    external = [artifact["name"] for artifact in artifacts if artifact["type"] == "EXTERNAL_FILE"]
    here = "${client_directory}/" + target
    client_file = {
        "id": version, "type": "release", "mainClass": MAIN_CLASS,
        "assetIndex": {"id": ".".join(version.split(".")[:2])},
        "java": java_runtime(root, data["jre"]),
        "classpath": [REPLAY] + ["%s/offline/multiver/%s" % (target, name) for name in class_path],
        "mods": "mods/%s-%s" % (module, version),
        "arguments": {
            "jvm": data["jre"].get("extraArguments", []) + [
                "-Djdk.net.hosts.file=${client_directory}/setup/hosts",
                "-Djavax.net.ssl.trustStore=${client_directory}/setup/trust.p12",
                "-Djavax.net.ssl.trustStorePassword=changeit",
                "-Djavax.net.ssl.trustStoreType=PKCS12",
                "-Dlunar.dataDir=" + here,
                "-Dichor.fabric.localModPath=${game_directory}/mods",
                "-Djava.library.path=%s/natives" % here,
                "-Dichor.logsFile=${game_directory}/ichor-boot.log",
                "-cp", "${classpath}",
            ],
            "game": [
                "--version", version,
                "--username", "${auth_player_name}", "--uuid", "${auth_uuid}", "--accessToken", "${auth_access_token}",
                "--userProperties", "{}",
                "--assetIndex", "${assets_index_name}",
                "--gameDir", "${game_directory}",
                "--texturesDir", here + "/textures",
                "--uiDir", here + "/ui",
                "--webosrDir", here + "/natives",
                "--launcherVersion", LAUNCHER_VERSION,
                "--hwid", str(uuid.uuid4()),
                "--installationId", str(uuid.uuid4()),
                "--width", "854", "--height", "480",
                "--workingDirectory", here + "/offline/multiver",
                "--classpathDir", here + "/offline/multiver",
                "--ichorClassPath", ",".join(class_path),
                "--ichorExternalFiles", ",".join(external),
            ],
        },
    }
    with open(os.path.join(root, target + ".json"), "w", encoding="utf-8") as out:
        json.dump(client_file, out, indent=1)
    print("Lunar %s: %d files" % (target, len(wanted)))


def jar(target):
    for artifact in launch_data("1.8.9-forge")["launchTypeData"]["artifacts"]:
        if artifact["name"] == "lunar.jar":
            save(artifact["url"], artifact["sha1"], target)
            return
    raise SystemExit("Lunar 1.8.9 has no lunar.jar")


def main(argv):
    if argv == ["targets"]:
        targets()
    elif len(argv) >= 3 and argv[0] == "fetch":
        for target in argv[2:]:
            fetch(target, os.path.abspath(argv[1]))
    elif len(argv) == 2 and argv[0] == "jar":
        jar(argv[1])
    else:
        raise SystemExit(__doc__)


if __name__ == "__main__":
    main(sys.argv[1:])
