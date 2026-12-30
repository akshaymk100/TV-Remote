package com.akshaymk100.tvremote

import android.app.Application
import com.akshaymk100.tvremote.connection.LocalNetwork
import com.akshaymk100.tvremote.connection.TVController
import com.akshaymk100.tvremote.connection.TVDiscovery
import com.akshaymk100.tvremote.model.AppSettings

/** Holds what has to outlive the activity, which Android recreates at will. */
class TVRemoteApp : Application() {
    val settings by lazy { AppSettings(this) }
    val network by lazy { LocalNetwork(this) }
    val discovery by lazy { TVDiscovery(this) }
    val tv by lazy { TVController(this, settings, network, discovery) }
}
