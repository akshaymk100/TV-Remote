package com.akshaymk100.tvremote.protocol

import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/** The TV, as far as opening apps is concerned. */
interface LaunchTarget {
    val isConnected: Boolean

    /** The package the TV says is open, or an empty string if it doesn't say. */
    val currentApp: String

    fun open(link: String)
}

/**
 * Opens an app by trying its links until one works. Use it from one thread.
 *
 * A TV that can't open a link sends an error and then hangs up, so a launch has to continue on the
 * next connection. A website that no app handles gets no reaction at all.
 */
class AppLauncher {
    enum class Outcome {
        OPENED,

        /** Nothing went wrong, but this TV doesn't say which app is open. */
        UNCONFIRMED,

        /** None of the links worked, so the app's Play Store page is open instead. It has an Open button. */
        STORE_PAGE,
        FAILED,
    }

    private var wasRejected = false

    /** Call when the TV reports an error or the connection is lost. */
    fun linkRejected() {
        wasRejected = true
    }

    suspend fun launch(target: String, tv: LaunchTarget): Outcome {
        val app = AppLinks.of(target)
        val before = tv.currentApp
        for (link in app.links) {
            val outcome = attempt(link, tv) { app.isOpen(before, it) }
            if (outcome != Outcome.FAILED) return outcome
        }
        val storeLink = app.storeLink ?: return Outcome.FAILED
        val outcome = attempt(storeLink, tv) { it == AppLinks.PLAY_STORE }
        return if (outcome == Outcome.OPENED) Outcome.STORE_PAGE else outcome
    }

    private suspend fun attempt(link: String, tv: LaunchTarget, isOpen: (String) -> Boolean): Outcome {
        if (!waitFor(RECONNECT) { tv.isConnected }) return Outcome.FAILED
        val reportsApps = tv.currentApp.isNotEmpty()
        wasRejected = false
        tv.open(link)
        waitFor(if (reportsApps) CONFIRM else ERROR) { isOpen(tv.currentApp) || wasRejected }

        if (wasRejected && !isOpen(tv.currentApp)) {
            // Some TVs also hang up after opening an app, so see what is open before going on.
            waitFor(SETTLE) { !tv.isConnected }
            waitFor(RECONNECT) { tv.isConnected }
            waitFor(SETTLE) { isOpen(tv.currentApp) }
        }
        return when {
            isOpen(tv.currentApp) -> Outcome.OPENED
            reportsApps || wasRejected -> Outcome.FAILED
            else -> Outcome.UNCONFIRMED
        }
    }

    /** Returns whether the condition became true in time. */
    private suspend fun waitFor(time: Duration, condition: () -> Boolean): Boolean =
        withTimeoutOrNull(time) {
            while (!condition()) delay(50.milliseconds)
            true
        } ?: false

    private companion object {
        /** Apps that weren't running can take this long to be reported. */
        val CONFIRM = 8.seconds

        /** How long to look out for an error from a TV that doesn't report apps. */
        val ERROR = 3.seconds
        val RECONNECT = 10.seconds

        /** How long the TV takes to hang up after an error, or to report the open app after reconnecting. */
        val SETTLE = 1.5.seconds
    }
}
