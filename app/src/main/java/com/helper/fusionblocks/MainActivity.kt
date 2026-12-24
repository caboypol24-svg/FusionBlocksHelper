package com.helper.fusionblocks

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private lateinit var tvStatus: TextView

    private val screenCaptureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val svcIntent = Intent(this, OverlaySidebarService::class.java).apply {
                action = OverlaySidebarService.ACTION_START
                putExtra(OverlaySidebarService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(OverlaySidebarService.EXTRA_RESULT_DATA, result.data)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(svcIntent)
            } else {
                startService(svcIntent)
            }
            tvStatus.text = "স্ট্যাটাস: সাইডবার চালু! এখন গেমটি খুলুন।"
            launchFusionBlocks()
        } else {
            tvStatus.text = "স্ট্যাটাস: স্ক্রিন ক্যাপচার পারমিশন দেওয়া হয়নি।"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvStatus = findViewById(R.id.tvStatus)

        findViewById<Button>(R.id.btnOverlayPermission).setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                startActivity(intent)
            } else {
                Toast.makeText(this, "ওভারলে পারমিশন আগেই দেওয়া আছে!", Toast.LENGTH_SHORT).show()
            }
        }

        findViewById<Button>(R.id.btnStartHelper).setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "আগে ওভারলে পারমিশন দিন", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            screenCaptureLauncher.launch(mpm.createScreenCaptureIntent())
        }

        findViewById<Button>(R.id.btnLaunchGame).setOnClickListener {
            launchFusionBlocks()
        }

        findViewById<Button>(R.id.btnStopHelper).setOnClickListener {
            startService(Intent(this, OverlaySidebarService::class.java).apply {
                action = OverlaySidebarService.ACTION_STOP
            })
            tvStatus.text = "স্ট্যাটাস: সাইডবার বন্ধ করা হয়েছে।"
        }
    }

    override fun onResume() {
        super.onResume()
        val hasOverlay = Settings.canDrawOverlays(this)
        tvStatus.text = if (hasOverlay) {
            "স্ট্যাটাস: ওভারলে প্রস্তুত — এখন ধাপ ২ চালু করুন"
        } else {
            "স্ট্যাটাস: প্রথমে ধাপ ১-এ ওভারলে পারমিশন দিন"
        }
    }

    private fun launchFusionBlocks() {
        val pkg = "com.fusion.block.puzzle"
        val launchIntent = packageManager.getLaunchIntentForPackage(pkg)
        if (launchIntent != null) {
            startActivity(launchIntent)
        } else {
            Toast.makeText(this, "ফোনে Fusion Blocks গেমটি পাওয়া যায়নি!", Toast.LENGTH_LONG).show()
        }
    }
}
