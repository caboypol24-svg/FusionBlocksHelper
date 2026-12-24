package com.helper.fusionblocks

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import androidx.core.app.NotificationCompat

class OverlaySidebarService : Service() {

    companion object {
        const val ACTION_START = "com.helper.fusionblocks.ACTION_START"
        const val ACTION_STOP = "com.helper.fusionblocks.ACTION_STOP"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
        private const val CHANNEL_ID = "fusion_blocks_overlay_channel"
        private const val NOTIF_ID = 1001
    }

    private lateinit var windowManager: WindowManager
    private lateinit var sidebarView: View
    private lateinit var hintOverlayView: HintOverlayView
    private lateinit var sidebarPanel: LinearLayout
    private lateinit var tvStatus: TextView
    private lateinit var switchHint: Switch
    private lateinit var btnGridSize: Button

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private var bgThread: HandlerThread? = null
    private var bgHandler: Handler? = null

    private val detector = BlockBoardDetector()
    private val solver = BlockPlacementSolver()

    private var cfg: CalibrationConfig = CalibrationConfig.DEFAULT
    private var hintsActive = false
    private var calibrating = false
    private var lastTraySignature = -1L
    private var solvingNow = false

    private var screenW = 1080
    private var screenH = 2400
    private var screenDpi = 420

    private val scanRunnable = object : Runnable {
        override fun run() {
            if (hintsActive && !calibrating && !solvingNow) {
                checkTrayAndSolveIfNeeded()
            }
            bgHandler?.postDelayed(this, 450L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        cfg = CalibrationStore.load(this)
        updateMetrics()
        createNotificationChannel()
        setupOverlayViews()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIF_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIF_ID, notification)
        }

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
            ?: Activity.RESULT_CANCELED
        val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(EXTRA_RESULT_DATA)
        }

        if (resultCode == Activity.RESULT_OK && resultData != null) {
            initMediaProjection(resultCode, resultData)
        }

        return START_STICKY
    }

    private fun updateMetrics() {
        val dm = DisplayMetrics()
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay.getRealMetrics(dm)
        screenW = dm.widthPixels
        screenH = dm.heightPixels
        screenDpi = dm.densityDpi
    }

    private fun initMediaProjection(resultCode: Int, data: Intent) {
        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        mediaProjection = mpm.getMediaProjection(resultCode, data)
        mediaProjection?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                mainHandler.post { stopSelf() }
            }
        }, mainHandler)

        bgThread = HandlerThread("FusionBlockAnalyzer").apply { start() }
        bgHandler = Handler(bgThread!!.looper)

        imageReader = ImageReader.newInstance(screenW, screenH, PixelFormat.RGBA_8888, 2)
        virtualDisplay = mediaProjection?.createVirtualDisplay(
            "FusionBlocksCapture",
            screenW,
            screenH,
            screenDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader?.surface,
            null,
            bgHandler
        )

        bgHandler?.post(scanRunnable)
    }

    private fun setupOverlayViews() {
        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        hintOverlayView = HintOverlayView(this)
        val hintParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        windowManager.addView(hintOverlayView, hintParams)

        sidebarView = LayoutInflater.from(this).inflate(R.layout.overlay_sidebar, null)
        sidebarPanel = sidebarView.findViewById(R.id.sidebarPanel)
        tvStatus = sidebarView.findViewById(R.id.tvSidebarHintStatus)
        switchHint = sidebarView.findViewById(R.id.switchHint)
        btnGridSize = sidebarView.findViewById(R.id.btnGridSize)
        val handle = sidebarView.findViewById<View>(R.id.sidebarHandle)
        val btnCalibrate = sidebarView.findViewById<Button>(R.id.btnCalibrate)
        val btnHidePanel = sidebarView.findViewById<Button>(R.id.btnHidePanel)
        val btnCloseService = sidebarView.findViewById<Button>(R.id.btnCloseService)

        val sidebarParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            y = 0
        }

        var startY = 0
        var touchStartY = 0f
        var touchStartX = 0f
        handle.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startY = sidebarParams.y
                    touchStartY = event.rawY
                    touchStartX = event.rawX
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dy = (event.rawY - touchStartY).toInt()
                    val dx = touchStartX - event.rawX
                    if (dx > 45f && sidebarPanel.visibility != View.VISIBLE) {
                        sidebarPanel.visibility = View.VISIBLE
                    }
                    if (kotlin.math.abs(dy) > 10) {
                        sidebarParams.y = startY + dy
                        windowManager.updateViewLayout(sidebarView, sidebarParams)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val dx = touchStartX - event.rawX
                    val dy = kotlin.math.abs(event.rawY - touchStartY)
                    if (dx < 25f && dy < 15f) {
                        sidebarPanel.visibility =
                            if (sidebarPanel.visibility == View.VISIBLE) View.GONE else View.VISIBLE
                    }
                    true
                }
                else -> false
            }
        }

        switchHint.setOnCheckedChangeListener { _, isChecked ->
            hintsActive = isChecked
            calibrating = false
            lastTraySignature = -1L
            tvStatus.text = if (isChecked) "হিন্ট: চালু" else "হিন্ট: বন্ধ"
            hintOverlayView.updateState(cfg, emptyList(), hintsActive, false)
        }

        btnCalibrate.setOnClickListener {
            calibrating = !calibrating
            tvStatus.text = if (calibrating) "বোর্ড বক্স দেখানো হচ্ছে" else "হিন্ট: ${if (hintsActive) "চালু" else "বন্ধ"}"
            hintOverlayView.updateState(cfg, emptyList(), hintsActive, calibrating)
        }

        btnGridSize.text = "গ্রিড: ${cfg.gridSize}×${cfg.gridSize}"
        btnGridSize.setOnClickListener {
            val nextSize = when (cfg.gridSize) {
                8 -> 9
                9 -> 10
                else -> 8
            }
            cfg = cfg.copy(gridSize = nextSize)
            CalibrationStore.save(this, cfg)
            lastTraySignature = -1L
            btnGridSize.text = "গ্রিড: ${nextSize}×${nextSize}"
            hintOverlayView.updateState(cfg, emptyList(), hintsActive, calibrating)
        }

        btnHidePanel.setOnClickListener {
            sidebarPanel.visibility = View.GONE
        }

        btnCloseService.setOnClickListener {
            stopSelf()
        }

        windowManager.addView(sidebarView, sidebarParams)
    }

    private fun acquireFrame(): Bitmap? {
        val image = imageReader?.acquireLatestImage() ?: return null
        return try {
            val plane = image.planes[0]
            val buffer = plane.buffer
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val rowPadding = rowStride - pixelStride * image.width

            val rawBitmap = Bitmap.createBitmap(
                image.width + rowPadding / pixelStride,
                image.height,
                Bitmap.Config.ARGB_8888
            )
            rawBitmap.copyPixelsFromBuffer(buffer)
            val frame = Bitmap.createBitmap(rawBitmap, 0, 0, image.width, image.height)
            rawBitmap.recycle()
            frame
        } catch (_: Throwable) {
            null
        } finally {
            image.close()
        }
    }

    private fun checkTrayAndSolveIfNeeded() {
        val probe = acquireFrame() ?: return
        val sig = try {
            detector.traySignature(probe, cfg)
        } finally {
            probe.recycle()
        }

        // Only re-capture and re-solve when the bottom tray actually changed
        if (sig == lastTraySignature) return

        solvingNow = true
        mainHandler.post {
            hintOverlayView.visibility = View.INVISIBLE
            // Wait ~120ms so MediaProjection delivers a clean frame with zero hint overlay boxes
            bgHandler?.postDelayed({
                try {
                    val cleanFrame = acquireFrame()
                    if (cleanFrame != null) {
                        val detection = detector.detect(cleanFrame, cfg)
                        val hints = solver.solve(detection.board, detection.pieces)
                        val cleanSig = detector.traySignature(cleanFrame, cfg)
                        cleanFrame.recycle()
                        lastTraySignature = cleanSig

                        mainHandler.post {
                            hintOverlayView.visibility = View.VISIBLE
                            if (hintsActive && !calibrating) {
                                hintOverlayView.updateState(cfg, hints, true, false)
                                tvStatus.text = if (hints.isNotEmpty()) {
                                    "হিন্ট: ${hints.size}টি ব্লক প্রস্তুত"
                                } else {
                                    "বোর্ড স্ক্যান হচ্ছে..."
                                }
                            }
                            solvingNow = false
                        }
                    } else {
                        mainHandler.post {
                            hintOverlayView.visibility = View.VISIBLE
                            solvingNow = false
                        }
                    }
                } catch (_: Throwable) {
                    mainHandler.post {
                        hintOverlayView.visibility = View.VISIBLE
                        solvingNow = false
                    }
                }
            }, 120L)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
    }

    private fun buildNotification(): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(getString(R.string.notif_text))
            .setSmallIcon(R.drawable.ic_launcher_fg)
            .setOngoing(true)
            .build()

    override fun onDestroy() {
        hintsActive = false
        bgHandler?.removeCallbacks(scanRunnable)
        bgThread?.quitSafely()
        virtualDisplay?.release()
        imageReader?.close()
        mediaProjection?.stop()
        if (::sidebarView.isInitialized) windowManager.removeView(sidebarView)
        if (::hintOverlayView.isInitialized) windowManager.removeView(hintOverlayView)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
