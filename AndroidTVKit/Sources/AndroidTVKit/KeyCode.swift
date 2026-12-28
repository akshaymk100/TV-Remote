/// Android key codes (`android.view.KeyEvent`) that the remote sends.
public enum KeyCode: Int, Sendable {
    case home = 3
    case back = 4
    case digit0 = 7, digit1, digit2, digit3, digit4, digit5, digit6, digit7, digit8, digit9
    case dpadUp = 19, dpadDown, dpadLeft, dpadRight, dpadCenter
    case volumeUp = 24
    case volumeDown = 25
    case power = 26
    case enter = 66
    case delete = 67
    case menu = 82
    case search = 84
    case playPause = 85
    case rewind = 89
    case fastForward = 90
    case volumeMute = 164
    case channelUp = 166
    case channelDown = 167
    case settings = 176
    case tvInput = 178

    public static func digit(_ value: Int) -> KeyCode? {
        (0...9).contains(value) ? KeyCode(rawValue: 7 + value) : nil
    }
}

public enum KeyDirection: Int, Sendable {
    case startLong = 1
    case endLong = 2
    case short = 3
}
