#!/usr/bin/env python3
"""Keeps the plugin version the same in every file that repeats it.

    python3 scripts/version.py check        fail if any file disagrees with the root pom.xml
    python3 scripts/version.py set 1.2.3    write a new version into all of them

Covers the tracked pom.xml, MANIFEST.MF and feature.xml files. Standard library only.
"""
import re
import subprocess
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
GROUP = "ru.jimmo.edt.sonarq"
POM = "{http://maven.apache.org/POM/4.0.0}"


def version_files():
    listed = subprocess.run(["git", "-C", str(ROOT), "ls-files", "-z"],
                            check=True, capture_output=True, text=True).stdout
    names = ("pom.xml", "MANIFEST.MF", "feature.xml")
    return [ROOT / name for name in listed.split("\0") if Path(name).name in names]


def versions_in(path):
    """Yields (what, value, suffix the value must carry) for each own version in the file."""
    if path.name == "pom.xml":
        project = ET.parse(path).getroot()
        own = project.find(POM + "version")
        if own is not None:
            yield "project version", own.text, "-SNAPSHOT"
        # Parent, target-definition artifact and any dependency on a module of this build.
        for element in project.iter():
            if element is not project and element.findtext(POM + "groupId") == GROUP:
                value = element.findtext(POM + "version")
                if value is not None and not value.startswith("${"):
                    tag = element.tag.removeprefix(POM)
                    yield f"{tag} {element.findtext(POM + 'artifactId')}", value, "-SNAPSHOT"
    elif path.name == "MANIFEST.MF":
        for value in re.findall(r"^Bundle-Version:\s*(\S+)", path.read_text(encoding="utf-8"), re.M):
            yield "Bundle-Version", value, ".qualifier"
    else:
        feature = ET.parse(path).getroot()
        yield "feature version", feature.get("version"), ".qualifier"
        for plugin in feature.iter("plugin"):
            if plugin.get("id", "").startswith(GROUP):
                yield f"plugin {plugin.get('id')}", plugin.get("version"), ".qualifier"


def current_version():
    value = ET.parse(ROOT / "pom.xml").getroot().findtext(POM + "version")
    return value.removesuffix("-SNAPSHOT")


def check():
    expected = current_version()
    problems = []
    count = 0
    files = version_files()
    for path in files:
        name = path.relative_to(ROOT)
        found = list(versions_in(path))
        if not found:
            problems.append(f"{name}: no version found")
        for what, value, suffix in found:
            count += 1
            if value != expected + suffix:
                problems.append(f"{name}: {what} is {value}, expected {expected + suffix}")
    if problems:
        print("\n".join(problems), file=sys.stderr)
        return 1
    print(f"Version {expected}: {count} entries in {len(files)} files agree.")
    return 0


def set_version(new):
    if not re.fullmatch(r"\d+\.\d+\.\d+", new):
        print(f"Not a major.minor.micro version: {new}", file=sys.stderr)
        return 2
    if check() != 0:
        print("Fix the mismatch above first; nothing was changed.", file=sys.stderr)
        return 1
    old = current_version()
    for path in version_files():
        # Bytes, so that line endings stay as they are.
        text = path.read_bytes().decode("utf-8")
        if path.name == "pom.xml":
            text = text.replace(f"<version>{old}-SNAPSHOT</version>", f"<version>{new}-SNAPSHOT</version>")
        elif path.name == "MANIFEST.MF":
            text = re.sub(rf"^(Bundle-Version:\s*){re.escape(old)}\.qualifier", rf"\g<1>{new}.qualifier",
                          text, flags=re.M)
        else:
            text = text.replace(f'version="{old}.qualifier"', f'version="{new}.qualifier"')
        path.write_bytes(text.encode("utf-8"))
    return check()


def main(args):
    if args == ["check"]:
        return check()
    if len(args) == 2 and args[0] == "set":
        return set_version(args[1])
    print(__doc__, file=sys.stderr)
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
