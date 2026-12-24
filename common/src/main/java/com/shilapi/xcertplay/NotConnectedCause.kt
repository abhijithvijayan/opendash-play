package com.shilapi.xcertplay

/**
 * What the CarPlay screen says when nothing has connected about 30 s after a start: the one likely cause, with one
 * button for it. A missing pairing comes first, because nothing else can work without it.
 */
internal enum class NotConnectedCause {
    /** No paired iPhone: the button opens Bluetooth. */
    PAIR_IPHONE,
    /** The Wi-Fi Direct group is stuck: the button resets CarPlay Wi-Fi. */
    RESET_WIFI,
    /** The iPhone connected but sent no picture: the button tries again. */
    NO_PICTURE,
    /** Nothing more is known: keep the iPhone ready, and the button tries again. */
    KEEP_IPHONE_READY;

    companion object {
        const val AFTER_MILLIS = 30_000L

        fun of(pairedIphone: Boolean, wifiResetRequired: Boolean, noPicture: Boolean): NotConnectedCause = when {
            !pairedIphone -> PAIR_IPHONE
            wifiResetRequired -> RESET_WIFI
            noPicture -> NO_PICTURE
            else -> KEEP_IPHONE_READY
        }
    }
}
