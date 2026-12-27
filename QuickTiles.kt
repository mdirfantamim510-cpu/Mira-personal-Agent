package com.example.mira

import android.content.Intent
import android.service.quicksettings.TileService

// Quick Settings tile: opens Mira and starts listening
class VoiceTile : TileService() {
    override fun onClick() {
        val i = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("listen", true)
        startActivityAndCollapse(i)
    }
}

// Quick Settings tile: opens Mira and starts the camera scan
class ScanTile : TileService() {
    override fun onClick() {
        val i = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("scan", true)
        startActivityAndCollapse(i)
    }
}
