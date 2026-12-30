package com.akshaymk100.tvremote

import android.Manifest
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import com.akshaymk100.tvremote.ui.TVRemoteUI

class MainActivity : ComponentActivity() {
    private val tv get() = (application as TVRemoteApp).tv

    private val askForMicrophone = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        tv.microphoneAnswered(isAllowed = it)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        val app = application as TVRemoteApp
        setContent {
            TVRemoteUI(app) { askForMicrophone.launch(Manifest.permission.RECORD_AUDIO) }
        }
    }

    override fun onStart() {
        super.onStart()
        tv.activate()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) tv.deactivate()
    }
}
