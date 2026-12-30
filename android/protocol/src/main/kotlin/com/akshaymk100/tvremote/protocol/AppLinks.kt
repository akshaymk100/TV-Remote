package com.akshaymk100.tvremote.protocol

/**
 * How to open an app on the TV.
 *
 * The TV only takes links. `market://launch?id=<package>` is meant to open any app, but a change to
 * the Play Store broke it for many, so it is only used for apps whose own links aren't known.
 *
 * Keep the list of known apps the same as in the iPhone app's AppLinks.swift.
 */
class AppLinks private constructor(
    /** What to try, best first. */
    val links: List<String>,
    /** The names the TV may report once the app is open. */
    private val packages: Set<String>,
    /** The app's page in the Play Store, as a last resort. */
    val storeLink: String? = null,
) {
    /** Whether the app has opened, judging by what the TV showed before and shows now. */
    fun isOpen(before: String, now: String) = now in packages || (now != before && now !in NOT_APPS)

    companion object {
        const val PLAY_STORE = "com.android.vending"

        /** System screens that can come up when a link does not open its app. */
        private val NOT_APPS = setOf("", "android", PLAY_STORE)

        private val KNOWN = listOf(
            AppLinks(listOf("netflix://", "https://www.netflix.com/title"), setOf("com.netflix.ninja")),
            AppLinks(listOf("https://www.youtube.com", "vnd.youtube://"), setOf("com.google.android.youtube.tv")),
            AppLinks(listOf("https://app.primevideo.com"), setOf("com.amazon.amazonvideo.livingroom")),
            AppLinks(
                listOf("hotstar://", "https://www.hotstar.com"),
                setOf("in.startv.hotstar", "in.startv.hotstar.dplus.tv"),
            ),
            AppLinks(listOf("https://www.disneyplus.com"), setOf("com.disney.disneyplus")),
            AppLinks(listOf("https://tv.apple.com"), setOf("com.apple.atve.androidtv.appletv")),
            AppLinks(listOf("spotify://"), setOf("com.spotify.tv.android")),
            AppLinks(listOf("plex://"), setOf("com.plexapp.android")),
            AppLinks(listOf("twitch://home"), setOf("tv.twitch.android.app")),
        )

        /** [target] is a link, or an Android package name. */
        fun of(target: String): AppLinks {
            if (':' in target) return AppLinks(listOf(target), emptySet())
            val own = KNOWN.find { target in it.packages }
            return AppLinks(
                own?.links ?: listOf("market://launch?id=$target"),
                own?.packages ?: setOf(target),
                storeLink = "https://play.google.com/store/apps/details?id=$target",
            )
        }
    }
}
