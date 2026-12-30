# TV Remote

An ad-free iPhone and Android remote for Android TV and Google TV (Sony, TCL, Xiaomi, OnePlus, Hisense, Philips, Chromecast with Google TV and others). It talks to the TV directly over your Wi-Fi: no account, no server, no tracking and no third-party code.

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

## Put it on your Android phone

You need a phone with Android 8 or later, and the app as an APK file. To build that, install [Android Studio](https://developer.android.com/studio), open the `android` folder in it once so that it sets itself up, and run:

```sh
cd android && ./gradlew :app:assembleRelease   # makes app/build/outputs/apk/release/app-release.apk
```

Send the APK to the phone, open it there, and allow installing from that source when Android asks. Play Protect may warn that it doesn't know the developer. The app doesn't expire.

The APK is signed with the debug key in `~/.android` of the computer that built it. An update only installs over the app if it was built on the same computer, or with a copy of that key; otherwise uninstall the app first. The Play Store needs a key of your own.

## Pair it with your TV

1. Turn the TV on and make sure the phone is on the same Wi-Fi.
2. Tap **Add a TV**, allow Local Network access if the iPhone asks, and choose your TV.
3. Enter the 6-character code the TV shows.

If the TV doesn't appear, enter its IP address. Guest networks and "AP isolation" on the router keep phones and TVs apart.

### If something doesn't work

- **A shortcut doesn't open its app:** the well-known apps are opened with their own links. Others are opened by package name, which a Play Store change broke on many TVs. If only its Play Store page opens, select **Open** there, or go to Settings › the shortcut in the remote and enter the app's website or link.
- **Pairing one phone unpairs another:** update the app on every phone to 1.3 or later and pair each of them once more. Before that, all phones had the same name, and TVs can take the second one for a replacement of the first.
- **The remote can't turn the TV on:** some TVs switch off Wi-Fi in standby. Look for a setting such as *Network standby*, *Remote start* or *Quick start* on the TV.
- **Commands do nothing although it is connected:** on the TV, clear the data of the *Android TV Remote Service* system app, then pair again.

## How it works

`AndroidTVKit` is the Android TV Remote v2 protocol without any networking: pairing on port 6467, control on port 6466, both protobuf messages over TLS with a certificate for each side. `TVRemote` adds the connection (Network framework), the keychain and the SwiftUI interface.

`android` is the same app in Kotlin: `protocol` is the counterpart of `AndroidTVKit`, and `app` has the connection and the Compose interface. A change to the protocol or to the list of known apps has to be made in both.

```sh
swift test --package-path AndroidTVKit   # protocol tests, on macOS or Linux
(cd android && ./gradlew :protocol:test)  # the same for the Android app
python tools/mock_tv.py                  # a pretend TV; needs androidtvremote2 and pyopenssl
```

With the mock TV running, the UI tests in Xcode pair the app with it and use the remote. CI does this on every push, and also leaves screenshots and an unsigned IPA on the run's page. `tools/try_android.py` does the same with an Android emulator, but isn't part of CI.

The protocol tests compare against [androidtvremote2](https://github.com/tronikos/androidtvremote2), the library that Home Assistant uses.
