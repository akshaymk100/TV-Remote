# TV Remote

An ad-free iPhone remote for Android TV and Google TV (Sony, TCL, Xiaomi, OnePlus, Hisense, Philips, Chromecast with Google TV and others). It talks to the TV directly over your Wi-Fi: no account, no server, no tracking and no third-party code.

- Touchpad: each swipe moves one step, tap to select, hold for a long press. Tap the second dot for arrow buttons.
- Volume with the TV's real level, mute, channels, home, back and power
- App shortcuts you can edit, reorder and add to
- Phone keyboard for text fields on the TV, number pad, and play, rewind and fast forward
- Voice search through the phone's microphone, on TVs that support it
- Several TVs, found automatically

## Put it on your iPhone

You need a Mac with Xcode 16 or later and an iPhone with iOS 17 or later.

1. Open `TVRemote.xcodeproj`.
2. Select the **TVRemote** target, open **Signing & Capabilities**, and choose your Apple ID under **Team**. If Xcode says the bundle identifier is taken, change it to something of your own.
3. Connect the iPhone, pick it at the top of the window, and press **Run** (⌘R).
4. The first time, the iPhone asks you to turn on **Developer Mode** (Settings › Privacy & Security) and to trust your certificate (Settings › General › VPN & Device Management).

With a free Apple ID the app stops opening after 7 days; press Run again to renew it. With a paid Apple Developer account it lasts a year, and you can also use TestFlight.

## Pair it with your TV

1. Turn the TV on and make sure the phone is on the same Wi-Fi.
2. Tap **Add a TV**, allow Local Network access, and choose your TV.
3. Enter the 6-character code the TV shows.

If the TV doesn't appear, enter its IP address. Guest networks and "AP isolation" on the router keep phones and TVs apart.

### If something doesn't work

- **A shortcut doesn't open its app:** the well-known apps are opened with their own links. Others are opened by package name, which a Play Store change broke on many TVs. If only its Play Store page opens, select **Open** there, or go to Settings › the shortcut in the remote and enter the app's website or link.
- **The remote can't turn the TV on:** some TVs switch off Wi-Fi in standby. Look for a setting such as *Network standby*, *Remote start* or *Quick start* on the TV.
- **Commands do nothing although it is connected:** on the TV, clear the data of the *Android TV Remote Service* system app, then pair again.

## How it works

`AndroidTVKit` is the Android TV Remote v2 protocol without any networking: pairing on port 6467, control on port 6466, both protobuf messages over TLS with a certificate for each side. `TVRemote` adds the connection (Network framework), the keychain and the SwiftUI interface.

```sh
swift test --package-path AndroidTVKit   # protocol tests, on macOS or Linux
python tools/mock_tv.py                  # a pretend TV; needs androidtvremote2 and pyopenssl
```

With the mock TV running, the UI tests in Xcode pair the app with it and use the remote. CI does this on every push, and also leaves screenshots and an unsigned IPA on the run's page.

The protocol tests compare against [androidtvremote2](https://github.com/tronikos/androidtvremote2), the library that Home Assistant uses.
