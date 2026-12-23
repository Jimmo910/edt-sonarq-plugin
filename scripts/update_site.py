#!/usr/bin/env python3
"""Assembles the p2 update site that GitHub Pages serves, from the zips of the published releases.

    python3 scripts/update_site.py <directory> [--repo owner/name]

Nothing is published: the script only fills the directory, which must be new or empty. It gets a composite
repository with one simple repository per release in releases/<version>, and the index page. Needs the gh
command line tool, signed in or with GH_TOKEN set. Standard library only.
"""
import argparse
import hashlib
import json
import lzma
import os
import re
import shutil
import subprocess
import sys
import tempfile
import time
import xml.etree.ElementTree as ET
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
NAME = "SonarQ in EDT"
FEATURE = "ru.jimmo.edt.sonarq.feature"
ASSET = "ru.jimmo.edt.sonarq.repository-{}.zip"
KEPT_RELEASES = 5
# Artifact classifier -> folder of a simple p2 repository.
FOLDERS = {"osgi.bundle": "plugins", "org.eclipse.update.feature": "features"}
# File name, processing instruction, repository type and the p2.index key of the two composite halves.
COMPOSITES = (
    ("compositeContent.xml", "compositeMetadataRepository",
     "org.eclipse.equinox.internal.p2.metadata.repository.CompositeMetadataRepository",
     "metadata.repository.factory.order"),
    ("compositeArtifacts.xml", "compositeArtifactRepository",
     "org.eclipse.equinox.internal.p2.artifact.repository.CompositeArtifactRepository",
     "artifact.repository.factory.order"),
)


class SiteError(Exception):
    pass


def gh(*args):
    return subprocess.run(["gh", *args], check=True, capture_output=True, text=True).stdout


def latest_releases(repo):
    """The newest published releases as (version, tag, asset), the highest version first."""
    found = []
    for release in json.loads(gh("api", f"repos/{repo}/releases?per_page=100")):
        match = re.fullmatch(r"v(\d+\.\d+\.\d+)", release["tag_name"])
        if match and not release["draft"] and not release["prerelease"]:
            found.append((match.group(1), release))
    found.sort(key=lambda item: [int(part) for part in item[0].split(".")], reverse=True)
    if not found:
        raise SiteError(f"{repo} has no published release tagged vX.Y.Z")
    latest = []
    for version, release in found[:KEPT_RELEASES]:
        name = ASSET.format(version)
        asset = next((item for item in release["assets"] if item["name"] == name), None)
        if asset is None:
            raise SiteError(f"Release {release['tag_name']} has no {name}")
        latest.append((version, release["tag_name"], asset))
    return latest


def unpack_release(repo, tag, asset, target):
    with tempfile.TemporaryDirectory() as download:
        gh("release", "download", tag, "--repo", repo, "--pattern", asset["name"], "--dir", download)
        archive = Path(download) / asset["name"]
        verify_digest(archive, asset.get("digest"))
        with zipfile.ZipFile(archive) as content:
            content.extractall(target)


def verify_digest(archive, digest):
    """Compares the file with the checksum GitHub publishes for the asset, as "sha256:<hex>"."""
    if not digest:
        print(f"::warning::{archive.name} has no published checksum")
        return
    algorithm, expected = digest.split(":", 1)
    actual = hashlib.new(algorithm, archive.read_bytes()).hexdigest()
    if actual != expected:
        raise SiteError(f"{archive.name}: {algorithm} is {actual}, published {expected}")


def write_composite(site, versions):
    timestamp = str(int(time.time() * 1000))
    index = ["version=1"]
    for file_name, instruction, kind, key in COMPOSITES:
        repository = ET.Element("repository", name=NAME, type=kind, version="1.0.0")
        properties = ET.SubElement(repository, "properties", size="1")
        ET.SubElement(properties, "property", name="p2.timestamp", value=timestamp)
        children = ET.SubElement(repository, "children", size=str(len(versions)))
        for version in versions:
            ET.SubElement(children, "child", location=f"releases/{version}")
        ET.indent(repository)
        header = f"<?xml version='1.0' encoding='UTF-8'?>\n<?{instruction} version='1.0.0'?>\n"
        (site / file_name).write_text(header + ET.tostring(repository, encoding="unicode") + "\n",
                                      encoding="utf-8")
        index.append(f"{key}={file_name},\\!")
    (site / "p2.index").write_text("\n".join(index) + "\n", encoding="utf-8")


def read_xz(path):
    return ET.fromstring(lzma.decompress(path.read_bytes()))


def check_release(folder, version):
    """A release folder must hold the feature of its version and every artifact it lists, unchanged."""
    if not (folder / "p2.index").is_file():
        raise SiteError(f"{folder.name}: no p2.index")
    units = [unit.get("version") for unit in read_xz(folder / "content.xml.xz").iter("unit")
             if unit.get("id") == FEATURE + ".feature.group"]
    if len(units) != 1 or not units[0].startswith(version + "."):
        raise SiteError(f"{folder.name}: expected {FEATURE} {version}, found {units}")
    for artifact in read_xz(folder / "artifacts.xml.xz").iter("artifact"):
        name = f"{artifact.get('id')}_{artifact.get('version')}.jar"
        path = folder / FOLDERS[artifact.get("classifier")] / name
        if not path.is_file():
            raise SiteError(f"{folder.name}: no {name}")
        for entry in artifact.iter("property"):
            if (entry.get("name") == "download.checksum.sha-256"
                    and hashlib.sha256(path.read_bytes()).hexdigest() != entry.get("value")):
                raise SiteError(f"{folder.name}: {name} does not match its checksum")


def check_site(site, versions):
    """Reads the assembled site the way p2 does: p2.index, the composite files, then their children."""
    index = (site / "p2.index").read_text(encoding="utf-8").splitlines()
    for file_name, _, _, key in COMPOSITES:
        if f"{key}={file_name},\\!" not in index:
            raise SiteError(f"p2.index does not name {file_name}")
        children = [child.get("location") for child in ET.parse(site / file_name).getroot().iter("child")]
        if children != [f"releases/{version}" for version in versions]:
            raise SiteError(f"{file_name}: unexpected children {children}")
    for version in versions:
        check_release(site / "releases" / version, version)


def assemble(site, repo):
    if site.exists() and any(site.iterdir()):
        raise SiteError(f"{site} is not empty")
    releases = latest_releases(repo)
    versions = [version for version, _, _ in releases]
    site.mkdir(parents=True, exist_ok=True)
    for version, tag, asset in releases:
        unpack_release(repo, tag, asset, site / "releases" / version)
    write_composite(site, versions)
    shutil.copyfile(ROOT / "site" / "index.html", site / "index.html")
    check_site(site, versions)
    print(f"Update site with {', '.join(versions)} in {site}")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("directory", type=Path)
    parser.add_argument("--repo", default=os.environ.get("GITHUB_REPOSITORY", "Jimmo910/edt-sonarq-plugin"))
    args = parser.parse_args()
    try:
        assemble(args.directory, args.repo)
    except SiteError as error:
        print(f"::error::{error}", file=sys.stderr)
        return 1
    except subprocess.CalledProcessError as error:
        print(f"::error::{' '.join(error.cmd)}: {error.stderr.strip()}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
