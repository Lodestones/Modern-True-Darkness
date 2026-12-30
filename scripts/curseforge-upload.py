#!/usr/bin/env python3
"""Uploads every jar in build/libs/<mod version>/ to CurseForge.

Usage: curseforge-upload.py [--dry-run]     (needs CURSEFORGE_TOKEN)

The project id comes from gradle.properties, and the Minecraft versions for each jar from
mod.mc_targets in versions/<mc>/gradle.properties. A dry run resolves everything but uploads nothing.
"""
import json
import os
import sys
import urllib.error
import urllib.request
import uuid
from pathlib import Path

API = "https://minecraft.curseforge.com/api"
TOKEN = os.environ["CURSEFORGE_TOKEN"]


def properties(path):
    lines = Path(path).read_text().splitlines()
    return dict(line.split("=", 1) for line in lines if "=" in line and not line.startswith("#"))


def call(path, data=None, content_type=None):
    headers = {"X-Api-Token": TOKEN}
    if content_type:
        headers["Content-Type"] = content_type
    request = urllib.request.Request(API + path, data=data, headers=headers)
    try:
        with urllib.request.urlopen(request, timeout=300) as response:
            return json.load(response)
    except urllib.error.HTTPError as e:
        sys.exit(f"CurseForge said {e.code} for {path}: {e.read().decode()[:1000]}")


def main():
    dry_run = "--dry-run" in sys.argv
    root = properties("gradle.properties")
    version, project = root["mod.version"], root["publish.curseforge"]
    changelog = Path(f"changelogs/v{version}.md").read_text()

    types = {t["id"]: t["name"] for t in call("/game/version-types")}
    known = call("/game/versions")

    def ids(name, type_matches):
        candidates = [(v["id"], types.get(v["gameVersionTypeID"], "")) for v in known if v["name"] == name]
        found = [i for i, type_name in candidates if type_matches(type_name.lower())]
        if len(found) != 1:
            sys.exit(f"expected one CurseForge id for {name}, got {found} out of {candidates}")
        return found

    # Version names repeat under types mod projects can't use (Addons and so on). The right type is
    # named for the major version: "Minecraft 1.21" for 1.21.11, plain "26.4" for 26.4.1.
    def minecraft_ids(name):
        return ids(name, lambda t: t and f"{name}.".startswith(t.removeprefix("minecraft ") + "."))

    shared = (ids("Fabric", lambda t: t.startswith("modloader"))
              + ids("Client", lambda t: t.startswith("environment"))
              + ids("Server", lambda t: t.startswith("environment")))

    # Work out every upload first, so a bad version stops the run before anything is public
    uploads = []
    for jar in sorted(Path(f"build/libs/{version}").glob("*.jar")):
        minecraft = jar.stem.split("+mc")[1]
        target = properties(f"versions/{minecraft}/gradle.properties")
        game_versions = [i for name in target["mod.mc_targets"].split() for i in minecraft_ids(name)]
        uploads.append((jar, {
            "changelog": changelog,
            "changelogType": "markdown",
            "displayName": f"v{version} for Fabric {target['mod.mc_title']}",
            "gameVersions": game_versions + shared,
            "releaseType": "release",
            "relations": {"projects": [
                {"slug": "fabric-api", "type": "requiredDependency"},
                {"slug": "modmenu", "type": "optionalDependency"},
            ]},
        }))
    if not uploads:
        sys.exit(f"no jars in build/libs/{version}")

    for jar, metadata in uploads:
        print(jar.name, metadata["displayName"], metadata["gameVersions"], flush=True)
        if dry_run:
            continue
        boundary = uuid.uuid4().hex
        body = (
            f'--{boundary}\r\nContent-Disposition: form-data; name="metadata"\r\n\r\n{json.dumps(metadata)}\r\n'
            f'--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="{jar.name}"\r\n'
            "Content-Type: application/java-archive\r\n\r\n"
        ).encode() + jar.read_bytes() + f"\r\n--{boundary}--\r\n".encode()
        print("uploaded", call(f"/projects/{project}/upload-file", body, f"multipart/form-data; boundary={boundary}"), flush=True)


main()
