package com.akshaymk100.tvremote.protocol

/** Android key codes (`android.view.KeyEvent`) that the remote sends. */
enum class KeyCode(val value: Int) {
    HOME(3),
    BACK(4),
    DIGIT_0(7),
    DIGIT_1(8),
    DIGIT_2(9),
    DIGIT_3(10),
    DIGIT_4(11),
    DIGIT_5(12),
    DIGIT_6(13),
    DIGIT_7(14),
    DIGIT_8(15),
    DIGIT_9(16),
    DPAD_UP(19),
    DPAD_DOWN(20),
    DPAD_LEFT(21),
    DPAD_RIGHT(22),
    DPAD_CENTER(23),
    VOLUME_UP(24),
    VOLUME_DOWN(25),
    POWER(26),
    ENTER(66),
    DELETE(67),
    SEARCH(84),
    PLAY_PAUSE(85),
    REWIND(89),
    FAST_FORWARD(90),
    VOLUME_MUTE(164),
    CHANNEL_UP(166),
    CHANNEL_DOWN(167),
    TV_INPUT(178);

    companion object {
        fun digit(value: Int): KeyCode {
            require(value in 0..9)
            return entries.first { it.value == DIGIT_0.value + value }
        }
    }
}

enum class KeyDirection(val value: Int) {
    START_LONG(1),
    END_LONG(2),
    SHORT(3),
}
