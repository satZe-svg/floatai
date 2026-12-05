package com.example.floatai

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Bundle

/** Activity transparan untuk dialog izin (rekam layar & mikrofon) yang hanya bisa diminta dari Activity. */
class HelperActivity : Activity() {
    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        when (intent.getStringExtra("mode")) {
            "capture" -> {
                val m = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                startActivityForResult(m.createScreenCaptureIntent(), 7)
            }
            "mic" -> {
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) { reply(true); finish() }
                else requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 8)
            }
            else -> finish()
        }
    }

    private fun svc() = Intent(this, OverlayService::class.java)

    private fun reply(ok: Boolean) { startService(svc().setAction(OverlayService.A_MIC).putExtra("ok", ok)) }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(rq: Int, rc: Int, d: Intent?) {
        super.onActivityResult(rq, rc, d)
        val i = svc().setAction(OverlayService.A_PROJ).putExtra("rc", rc)
        if (rc == RESULT_OK && d != null) i.putExtra("data", d)
        startService(i); finish()
    }

    override fun onRequestPermissionsResult(rq: Int, p: Array<out String>, r: IntArray) {
        super.onRequestPermissionsResult(rq, p, r)
        reply(r.isNotEmpty() && r[0] == PackageManager.PERMISSION_GRANTED); finish()
    }
}
