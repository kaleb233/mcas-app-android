#!/usr/bin/env python3
"""Installs this version of the app over the previous one on an emulator: the standalone data must still be there.

Usage: python3 scripts/update_test.py <previous checkout> <this checkout>
(both built with `./gradlew :app:assemblePreview`, one emulator running, adb in the PATH)

- The previous version starts from scratch: standalone mode, one drink. This version is installed over it, as an
  update on a phone, and must show and open that drink.
- Then the same from this version to itself. The next update starts from here: this version has to set up and keep
  its data too, and this script has to know its way through it.

The preview APK is built like the release (R8), so there is no way in for test code: the script reads the screen and
taps, as a person would. The texts to look for come from the strings.xml of each checkout. After a failure,
build/update-test/ holds the screen and the log.
"""
import json
import re
import subprocess
import sys
import time
from pathlib import Path
from typing import Callable
from xml.etree import ElementTree

ACTIVITY = "io.github.kaleb233.mcas.MainActivity"
TIMEOUT = 120
AMOUNT = "333"
REPORT = Path("build/update-test")
SCREEN = "/sdcard/update-test.xml"

Node = ElementTree.Element


class Failure(Exception):
    pass


class Version:
    """A built checkout: its preview APK and its English texts."""

    def __init__(self, checkout: Path):
        folder = checkout / "app/build/outputs/apk/preview"
        metadata = json.loads((folder / "output-metadata.json").read_text())
        self.application_id = metadata["applicationId"]
        self.name = metadata["elements"][0]["versionName"]
        self.apk = folder / metadata["elements"][0]["outputFile"]
        strings = ElementTree.parse(checkout / "app/src/main/res/values/strings.xml")
        self.texts = {string.get("name"): string.text for string in strings.iter("string")}


def adb(*args: str) -> str:
    result = subprocess.run(["adb", *args], capture_output=True, text=True)
    if result.returncode != 0:
        raise Failure(f"adb {' '.join(args)}: {result.stdout.strip()} {result.stderr.strip()}")
    return result.stdout


def screen() -> list[Node]:
    """The elements on the screen, top to bottom; nothing while the screen is still changing."""
    try:
        # Without the rm, a dump that gives up would leave the last screen's file behind.
        adb("shell", f"rm -f {SCREEN}; uiautomator dump {SCREEN}")
        return list(ElementTree.fromstring(adb("exec-out", "cat", SCREEN)).iter("node"))
    except (Failure, ElementTree.ParseError):
        return []


def texts_on(nodes: list[Node]) -> str:
    return " | ".join(node.get("text") for node in nodes if node.get("text")) or "nothing"


def find(what: str, matches: Callable[[Node], bool]) -> Node:
    """The first element that matches; scrolls down as long as there is none."""
    width, height = map(int, re.findall(r"\d+", adb("shell", "wm", "size"))[-2:])
    deadline = time.monotonic() + TIMEOUT
    while True:
        nodes = screen()
        for node in nodes:
            if matches(node):
                return node
        if time.monotonic() > deadline:
            raise Failure(f"no {what} within {TIMEOUT} s, the screen shows: {texts_on(nodes)}")
        # “… isn't responding”: an emulator that has just started says so about its own launcher, on top of the app.
        # After “Wait”, Android brings the message back every five seconds, and it swallows the tap it meets.
        close = [node for node in nodes if node.get("resource-id") == "android:id/aerr_close"]
        if close:
            print(f"Closing a message on top of the app: {texts_on(nodes)}")
            tap(close[0])
        elif nodes:
            adb("shell", f"input swipe {width // 2} {height * 7 // 10} {width // 2} {height * 4 // 10} 500")


def find_text(text: str) -> Node:
    return find(f"“{text}”", lambda node: node.get("text") == text)


def tap(node: Node) -> None:
    left, top, right, bottom = map(int, re.findall(r"\d+", node.get("bounds")))
    adb("shell", f"input tap {(left + right) // 2} {(top + bottom) // 2}")


def start(version: Version) -> None:
    adb("shell", f"am start -W -n {version.application_id}/{ACTIVITY}")


def find_drink(version: Version) -> Node:
    """The entry in the timeline; the day's total above it reads the same, but only the entry opens."""
    text = version.texts["unit_ml"].replace("%1$s", AMOUNT)
    return find(
        f"entry “{text}”",
        lambda node: node.get("clickable") == "true" and any(part.get("text") == text for part in node.iter("node")),
    )


def set_up(version: Version) -> None:
    """From scratch: standalone mode and one drink."""
    subprocess.run(["adb", "uninstall", version.application_id], capture_output=True)  # fails when there is none yet
    adb("install", str(version.apk))
    start(version)
    for step in ("setup_mode_standalone", "action_continue", "standalone_new", "action_later", "kind_drink"):
        tap(find_text(version.texts[step]))
    find_text(version.texts["drink_volume"])  # the sheet is open: Today has text fields of its own
    tap(find("text field", lambda node: node.get("class") == "android.widget.EditText"))
    adb("shell", f"input text {AMOUNT}")
    tap(find_text(version.texts["action_save"]))
    find_drink(version)


def update(old: Version, new: Version) -> None:
    if old.application_id != new.application_id:
        raise Failure(f"{new.application_id} does not replace {old.application_id}: a second, empty app would appear next to it")
    # -r: keep the app's data, as every update does. Android refuses another signing key or a lower version here.
    adb("install", "-r", str(new.apk))
    start(new)
    # The drink must open as well: its text is there even when the app never gets to draw its window.
    tap(find_drink(new))
    find_text(new.texts["drink_volume"])
    print(f"{old.name} updated to {new.name}: the data is still there")


def save_report() -> None:
    REPORT.mkdir(parents=True, exist_ok=True)
    for name, command in {
        "screen.png": ["exec-out", "screencap", "-p"],
        "screen.xml": ["exec-out", "cat", SCREEN],
        "logcat.txt": ["logcat", "-d"],
    }.items():
        (REPORT / name).write_bytes(subprocess.run(["adb", *command], capture_output=True).stdout)


def main() -> int:
    if len(sys.argv) != 3:
        print(__doc__)
        return 2
    previous, this = Version(Path(sys.argv[1])), Version(Path(sys.argv[2]))
    if not adb("get-serialno").startswith("emulator-"):
        print("Only on an emulator: the test uninstalls the app together with its data.")
        return 2
    try:
        for old in (previous, this):
            set_up(old)
            update(old, this)
    except Failure as failure:
        save_report()
        print(f"Update test failed: {failure}")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
