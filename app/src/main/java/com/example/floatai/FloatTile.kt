package com.example.floatai

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** Ubin Pengaturan Cepat: nyalakan/matikan tombol melayang dari panel notifikasi. */
class FloatTile : TileService() {
    override fun onStartListening() { refresh() }

    private fun refresh() {
        val t = qsTile ?: return
        t.state = if (OverlayService.running) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        t.label = "FloatAI"; t.updateTile()
    }

    override fun onClick() {
        val svc = Intent(this, OverlayService::class.java)
        if (OverlayService.running) stopService(svc)
        else if (Settings.canDrawOverlays(this)) startForegroundService(svc)
        else {
            val i = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE))
            else @Suppress("DEPRECATION") startActivityAndCollapse(i)
        }
        Handler(Looper.getMainLooper()).postDelayed({ refresh() }, 600)
    }
}
