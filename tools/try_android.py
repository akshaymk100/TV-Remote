"""Pairs the real Android app with tools/mock_tv.py over the real protocol, then uses it.

    python tools/mock_tv.py &
    python3 tools/try_android.py android/app/build/outputs/apk/release/app-release.apk

Needs one running emulator, where the Mac is at 10.0.2.2. It reinstalls the app there, and saves
screenshots in the mock TV's state directory. Pass --state if that isn't /tmp/mock_tv.
"""

import argparse
import re
import subprocess
import time
import xml.etree.ElementTree as ElementTree
from pathlib import Path

parser = argparse.ArgumentParser()
parser.add_argument("apk")
parser.add_argument("--state", type=Path, default=Path("/tmp/mock_tv"))
options = parser.parse_args()

APP = "com.akshaymk100.tvremote"


def adb(*arguments, binary=False):
    # -e: only ever an emulator, never a phone that happens to be plugged in.
    result = subprocess.run(["adb", "-e", *arguments], capture_output=True, check=True)
    return result.stdout if binary else result.stdout.decode()


def shell(command):
    return adb("shell", command)


def nodes():
    # uiautomator gives up while something on the screen is moving.
    for _ in range(5):
        output = adb("exec-out", "uiautomator", "dump", "/dev/tty")
        if "<hierarchy" in output:
            xml = output[output.index("<?xml"): output.rindex(">") + 1]
            return list(ElementTree.fromstring(xml).iter("node"))
    raise AssertionError("Couldn't read the screen")


def find(name, timeout=15, kind=None):
    """The centre and size of the first element with this text or description."""
    deadline = time.time() + timeout
    while True:
        seen = nodes()
        for node in seen:
            labels = node.get("text"), node.get("content-desc")
            if (name in labels if name else True) and (kind is None or node.get("class").endswith(kind)):
                left, top, right, bottom = map(int, re.findall(r"\d+", node.get("bounds")))
                return (left + right) // 2, (top + bottom) // 2, right - left, bottom - top
        if time.time() > deadline:
            raise AssertionError(f"{name or kind} isn't on the screen: {[n.get('text') or n.get('content-desc') for n in seen]}")


def tap(name, **search):
    x, y, _, _ = find(name, **search)
    shell(f"input tap {x} {y}")


def events():
    return (options.state / "events.txt").read_text().splitlines()


def expect(event, action, count=None):
    """Does the action, then waits for the TV to be told this. With count, it has to be told exactly that often."""
    before = events().count(event)
    action()
    deadline = time.time() + 12
    while events().count(event) == before:
        if time.time() > deadline:
            raise AssertionError(f"The TV never got {event!r}. It got: {events()}")
        time.sleep(0.05)
    if count is not None:
        time.sleep(0.5)
        assert events().count(event) - before == count, f"{event} came {events().count(event) - before} times"
    print("ok ", event, flush=True)


def capture(name):
    (options.state / f"{name}.png").write_bytes(adb("exec-out", "screencap", "-p", binary=True))


def start():
    shell(f"am start -W -n {APP}/.MainActivity")


subprocess.run(["adb", "-e", "uninstall", APP], capture_output=True)
adb("install", "-r", options.apk)
start()

# Pair
find("Add your TV to get started.")
capture("1 No TV")
tap("Add a TV")
tap(None, kind="EditText")
shell("input text 10.0.2.2")
tap("Connect")
find("Enter the 6-character code shown on the TV.")
code = (options.state / "code.txt").read_text()
assert len(code) == 6
# A mistyped code can be corrected without starting over.
shell(f"input text {('1' if code[0] == '0' else '0') + code[1:]}")
find("That code doesn't match the one on the TV. Check it and try again.")
capture("2 Pairing")
shell("input keyevent " + "KEYCODE_DEL " * 6)
expect("paired", lambda: shell(f"input text {code}"))

# Control
find("13")
expect("KEYCODE_VOLUME_UP SHORT", lambda: tap("Volume up"), count=1)
find("14")
for button, event in [
    ("Home", "KEYCODE_HOME SHORT"), ("Back", "KEYCODE_BACK SHORT"), ("Channel down", "KEYCODE_CHANNEL_DOWN SHORT"),
    ("Mute", "KEYCODE_VOLUME_MUTE SHORT"), ("Unmute", "KEYCODE_VOLUME_MUTE SHORT"),
    ("Netflix", "launch netflix://"),
    # The mock TV rejects this app's first link and hangs up, so the second one has to be tried.
    ("JioHotstar", "launch https://www.hotstar.com"),
]:
    expect(event, lambda: tap(button), count=1)

x, y, width, height = find("Touchpad")
expect("KEYCODE_DPAD_CENTER SHORT", lambda: shell(f"input tap {x} {y}"), count=1)
for dx, dy, key in [(-1, 0, "LEFT"), (1, 0, "RIGHT"), (0, -1, "UP"), (0, 1, "DOWN")]:
    swipe = f"input swipe {x} {y} {x + dx * width // 3} {y + dy * height // 3} 200"
    expect(f"KEYCODE_DPAD_{key} SHORT", lambda: shell(swipe), count=1)
expect("KEYCODE_DPAD_CENTER START_LONG", lambda: shell(f"input swipe {x} {y} {x} {y} 1000"), count=1)
assert "KEYCODE_DPAD_CENTER END_LONG" in events()
capture("3 Remote")

x, y, _, _ = find("Volume down")
before = events().count("KEYCODE_VOLUME_DOWN SHORT")
shell(f"input swipe {x} {y} {x} {y} 1000")
time.sleep(0.5)
repeats = events().count("KEYCODE_VOLUME_DOWN SHORT") - before
assert 4 <= repeats <= 7, f"Holding volume down for a second sent it {repeats} times"
print("ok  holding repeats")

shell(f"pm grant {APP} android.permission.RECORD_AUDIO")
x, y, _, _ = find("Voice search")
expect("remote_voice_payload", lambda: shell(f"input tap {x} {y}"))
expect("remote_voice_end", lambda: shell(f"input tap {x} {y}"), count=1)
find("Voice search")

tap("Show arrow buttons")
expect("KEYCODE_DPAD_RIGHT SHORT", lambda: tap("Right"), count=1)
expect("KEYCODE_DPAD_CENTER SHORT", lambda: tap("OK"), count=1)
capture("4 Arrows")

tap("Number pad")
expect("KEYCODE_7 SHORT", lambda: tap("7"), count=1)
capture("5 Numbers")
shell("input keyevent KEYCODE_BACK")

tap("Keyboard")
find("Text for the TV")
shell("input text cricket")
capture("6 Keyboard")
expect("text 3 4 cricket", lambda: tap("Send"), count=1)
shell("input keyevent KEYCODE_BACK KEYCODE_BACK")

# The pairing has to survive a restart.
shell(f"am force-stop {APP}")
start()
find("Volume up")
time.sleep(2)
expect("KEYCODE_POWER SHORT", lambda: tap("Power"), count=1)

tap("Settings")
find("App shortcuts")
capture("7 Settings")
print("All good")
