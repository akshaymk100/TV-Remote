"""Finds out which links open apps on a real TV, without involving the iPhone app.

    pip install androidtvremote2 zeroconf
    python tools/try_links.py [the TV's IP address]

The first run pairs this computer with the TV. Type the code the TV shows or, if this runs without
a terminal, write it to /tmp/tv_code.txt. The TV goes to its home screen before every attempt.
"""

import asyncio
import socket
import sys
from pathlib import Path

from androidtvremote2 import AndroidTVRemote, CannotConnect, ConnectionClosed, InvalidAuth

CODE_FILE = Path("/tmp/tv_code.txt")
KEYS = Path.home() / ".cache" / "tv-remote"
IGNORED = {"", "android", "com.android.vending"}
APPS = {
    "Netflix": (["netflix://", "https://www.netflix.com/title"], ["com.netflix.ninja"]),
    "YouTube": (["https://www.youtube.com", "vnd.youtube://"], ["com.google.android.youtube.tv"]),
    "Prime Video": (["https://app.primevideo.com"], ["com.amazon.amazonvideo.livingroom"]),
    "JioHotstar": (
        ["hotstar://", "https://www.hotstar.com", "https://www.apps.disneyplus.com"],
        ["in.startv.hotstar", "in.startv.hotstar.dplus.tv"],
    ),
}


async def find_tv():
    from zeroconf import ServiceStateChange
    from zeroconf.asyncio import AsyncServiceBrowser, AsyncServiceInfo, AsyncZeroconf

    names = set()

    def changed(zeroconf, service_type, name, state_change):
        if state_change is ServiceStateChange.Added:
            names.add(name)

    service = "_androidtvremote2._tcp.local."
    async with AsyncZeroconf() as zeroconf:
        browser = AsyncServiceBrowser(zeroconf.zeroconf, service, handlers=[changed])
        await asyncio.sleep(5)
        found = []
        for name in sorted(names):
            info = AsyncServiceInfo(service, name)
            if await info.async_request(zeroconf.zeroconf, 3000) and info.addresses_by_version:
                found += [(name.split(".")[0], socket.inet_ntoa(a)) for a in info.addresses if len(a) == 4]
        await browser.async_cancel()
    for name, address in found:
        print(f"Found {name} at {address}", flush=True)
    if len(found) != 1:
        sys.exit("Run this again with the TV's IP address." if found else "No TV found. Give its IP address.")
    return found[0][1]


async def read_code():
    if sys.stdin.isatty():
        return (await asyncio.to_thread(input, "Code on the TV: ")).strip()
    CODE_FILE.unlink(missing_ok=True)
    print(f"The TV is showing a code. Write it to {CODE_FILE}", flush=True)
    for _ in range(300):
        if CODE_FILE.exists() and (code := CODE_FILE.read_text().strip()):
            return code
        await asyncio.sleep(1)
    sys.exit("No code after 5 minutes.")


async def connect(host):
    KEYS.mkdir(parents=True, exist_ok=True)
    tv = AndroidTVRemote("TV link test", str(KEYS / "cert.pem"), str(KEYS / "key.pem"), host)
    try:
        if not await tv.async_generate_cert_if_missing():
            await tv.async_connect()
            return tv
    except (InvalidAuth, ConnectionClosed):
        pass
    await tv.async_start_pairing()
    await tv.async_finish_pairing(await read_code())
    await tv.async_connect()
    return tv


async def opens(tv, available, link, packages):
    """Tries one link. A TV that can't open it usually hangs up, so this may wait for a new connection."""
    await asyncio.wait_for(available.wait(), 30)
    tv.send_key_command("HOME")
    await asyncio.sleep(3)
    before = now = tv.current_app
    tv.send_launch_app_command(link)
    hung_up = False
    for _ in range(80):
        await asyncio.sleep(0.1)
        if not available.is_set():
            hung_up = True
            await asyncio.wait_for(available.wait(), 30)
            await asyncio.sleep(1)
        now = tv.current_app
        if hung_up or now in packages or (now != before and now not in IGNORED):
            break
    opened = now in packages or (now != before and now not in IGNORED)
    return ("OPENED " if opened else "nothing") + (" (hung up)" if hung_up else ""), before, now


async def main():
    host = sys.argv[1] if len(sys.argv) > 1 else await find_tv()
    try:
        tv = await connect(host)
    except CannotConnect:
        sys.exit(f"Couldn't reach {host}. Is the TV on, and on the same network as this computer?")
    available = asyncio.Event()
    available.set()
    tv.add_is_available_updated_callback(lambda up: available.set() if up else available.clear())
    tv.keep_reconnecting()
    await asyncio.sleep(2)
    print(f"TV: {tv.device_info}")
    # The library has no public way to tell what the TV supports.
    features = getattr(tv._remote_message_protocol, "_active_features", None)
    print(f"Features: {features!r}")
    if features is not None and not features & 512:
        print("THE TV DOES NOT SUPPORT OPENING APPS BY LINK (APP_LINK is missing)")
    print(f"On: {tv.is_on}, showing: {tv.current_app or 'the TV does not say'}\n", flush=True)
    for app, (links, packages) in APPS.items():
        for link in links + [f"market://launch?id={packages[0]}"]:
            result, before, now = await opens(tv, available, link, packages)
            print(f"{result:18} {app:12} {link:55} {before} -> {now}", flush=True)
    tv.send_key_command("HOME")
    await asyncio.sleep(0.5)
    tv.disconnect()


asyncio.run(main())
