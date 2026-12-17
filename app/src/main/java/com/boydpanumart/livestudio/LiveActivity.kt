package com.boydpanumart.livestudio

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.addCallback
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.TextInputEditText
import com.pedro.common.ConnectChecker
import com.pedro.common.StreamingStatsReport
import com.pedro.encoder.input.gl.render.filters.`object`.ImageObjectFilterRender
import com.pedro.encoder.input.sources.audio.MicrophoneSource
import com.pedro.encoder.input.sources.video.Camera2Source
import com.pedro.extrasources.CameraUvcSource
import com.pedro.library.generic.GenericStream
import com.pedro.library.util.QueueAwareBitrateAdapter
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/** หน้าไลฟ์: ภาพจากกล้อง ปุ่มไลฟ์ อัดคลิป สลับกล้อง กล้อง USB ไมค์ แฟลช โลโก้/ข้อความ */
class LiveActivity : AppCompatActivity(), ConnectChecker {

  private enum class State { IDLE, CONNECTING, LIVE }

  private lateinit var prefs: Prefs
  private lateinit var stream: GenericStream
  private lateinit var surfaceView: SurfaceView
  private lateinit var txtStatus: TextView
  private lateinit var txtBitrate: TextView
  private lateinit var txtZoom: TextView
  private lateinit var btnLive: FrameLayout
  private lateinit var txtLive: TextView
  private lateinit var btnRecord: TextView
  private lateinit var btnMic: TextView
  private lateinit var btnFlash: TextView
  private lateinit var btnSource: TextView

  private val handler = Handler(Looper.getMainLooper())
  private var state = State.IDLE
  private var outW = 1920
  private var outH = 1080
  private var vBitrate = 6_000_000
  private val aBitrate = 160_000
  private var usingUsb = false
  private var liveStartedAt = 0L
  private var recordStartedAt = 0L
  private var recordFile: File? = null
  private var bitrateAdapter: QueueAwareBitrateAdapter? = null
  private var logoPreview: ImageView? = null

  private val logoFile by lazy { File(filesDir, "logo.png") }

  private val pickLogo = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
    if (uri != null) {
      if (saveLogo(uri)) {
        prefs.logoOn = true
        logoPreview?.setImageBitmap(BitmapFactory.decodeFile(logoFile.absolutePath))
        applyOverlays()
      } else toast("เปิดรูปนี้ไม่ได้ ลองเลือกรูปอื่น")
    }
  }

  // ---------------------------------------------------------------- lifecycle

  override fun onCreate(savedInstanceState: Bundle?) {
    prefs = Prefs(this)
    requestedOrientation = if (prefs.portrait) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    super.onCreate(savedInstanceState)
    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    setContentView(R.layout.activity_live)
    hideSystemBars()

    surfaceView = findViewById(R.id.surfaceView)
    txtStatus = findViewById(R.id.txtStatus)
    txtBitrate = findViewById(R.id.txtBitrate)
    txtZoom = findViewById(R.id.txtZoom)
    btnLive = findViewById(R.id.btnLive)
    txtLive = findViewById(R.id.txtLive)
    btnRecord = findViewById(R.id.btnRecord)
    btnMic = findViewById(R.id.btnMic)
    btnFlash = findViewById(R.id.btnFlash)
    btnSource = findViewById(R.id.btnSource)

    stream = GenericStream(this, this, Camera2Source(applicationContext), MicrophoneSource())
    stream.getGlInterface().autoHandleOrientation = true
    stream.getStreamClient().setReTries(10)

    if (!prepare(prefs.is1080) && !prepare(false)) {
      toast("เครื่องนี้ตั้งค่าภาพ/เสียงไม่สำเร็จ")
      finish()
      return
    }

    surfaceView.holder.addCallback(object : SurfaceHolder.Callback {
      override fun surfaceCreated(holder: SurfaceHolder) {
        if (!stream.isOnPreview) stream.startPreview(surfaceView)
        applyOverlays()
        handler.postDelayed({ tryStabilize() }, 1000)
      }

      override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        stream.getGlInterface().setPreviewResolution(width, height)
      }

      override fun surfaceDestroyed(holder: SurfaceHolder) {
        if (stream.isOnPreview) stream.stopPreview()
      }
    })
    setupZoom()

    btnLive.setOnClickListener { onMainButton() }
    btnRecord.setOnClickListener { toggleRecord() }
    findViewById<View>(R.id.btnSwitch).setOnClickListener { switchCamera() }
    btnSource.setOnClickListener { toggleSource() }
    btnMic.setOnClickListener { toggleMic() }
    btnFlash.setOnClickListener { toggleFlash() }
    findViewById<View>(R.id.btnOverlay).setOnClickListener { showOverlayDialog() }
    findViewById<View>(R.id.btnClose).setOnClickListener { leave() }
    onBackPressedDispatcher.addCallback(this) { leave() }

    if (prefs.platform == Platform.RECORD) {
      btnRecord.visibility = View.GONE
      txtLive.text = "อัด"
    }
    updateUi()
    handler.post(ticker)
  }

  override fun onWindowFocusChanged(hasFocus: Boolean) {
    super.onWindowFocusChanged(hasFocus)
    if (hasFocus) hideSystemBars()
  }

  override fun onDestroy() {
    handler.removeCallbacksAndMessages(null)
    if (::stream.isInitialized) {
      if (stream.isStreaming) stream.stopStream()
      if (stream.isRecording) finishRecording()
      stream.release()
    }
    super.onDestroy()
  }

  private fun prepare(fullHd: Boolean): Boolean {
    val w = if (fullHd) 1920 else 1280
    val h = if (fullHd) 1080 else 720
    vBitrate = if (fullHd) 6_000_000 else 3_000_000
    val rotation = if (prefs.portrait) 90 else 0
    val ok = try {
      stream.prepareVideo(w, h, vBitrate, fps = 30, iFrameInterval = 2, rotation = rotation) &&
          stream.prepareAudio(48000, true, aBitrate, echoCanceler = false, noiseSuppressor = true)
    } catch (e: Exception) {
      false
    }
    if (ok) {
      outW = if (prefs.portrait) h else w
      outH = if (prefs.portrait) w else h
      bitrateAdapter = QueueAwareBitrateAdapter(vBitrate + aBitrate) { bitrate ->
        stream.setVideoBitrateOnFly(bitrate - aBitrate)
      }
    }
    return ok
  }

  // ---------------------------------------------------------------- live / record

  private fun onMainButton() {
    if (prefs.platform == Platform.RECORD) {
      toggleRecord()
      return
    }
    if (state == State.IDLE) startLive() else confirm("หยุดไลฟ์ตอนนี้?", "หยุดไลฟ์") { stopLive() }
  }

  private fun startLive() {
    val url = prefs.buildUrl()
    if (url == null) {
      toast("ยังไม่ได้ใส่ Stream key กลับไปหน้าแรกเพื่อใส่ก่อน")
      return
    }
    state = State.CONNECTING
    stream.startStream(url)
    if (prefs.recordWhileLive && !stream.isRecording) startRecording()
    updateUi()
  }

  private fun stopLive() {
    if (stream.isStreaming) stream.stopStream()
    if (stream.isRecording) finishRecording()
    state = State.IDLE
    txtBitrate.visibility = View.GONE
    updateUi()
  }

  private fun toggleRecord() {
    if (stream.isRecording) finishRecording() else startRecording()
    updateUi()
  }

  private fun startRecording() {
    val dir = getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: filesDir
    dir.mkdirs()
    val name = "Live_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".mp4"
    val file = File(dir, name)
    recordFile = file
    recordStartedAt = SystemClock.elapsedRealtime()
    try {
      stream.startRecord(file.absolutePath) { _ -> runOnUiThread { updateUi() } }
    } catch (e: Exception) {
      recordFile = null
      toast("เริ่มอัดคลิปไม่ได้: ${e.message}")
    }
  }

  private fun finishRecording() {
    stream.stopRecord()
    val file = recordFile ?: return
    recordFile = null
    val app = applicationContext
    handler.postDelayed({ saveToGallery(app, file) }, 600)
  }

  private fun saveToGallery(context: Context, file: File) {
    thread {
      try {
        if (!file.exists() || file.length() == 0L) return@thread
        val resolver = context.contentResolver
        val values = ContentValues().apply {
          put(MediaStore.Video.Media.DISPLAY_NAME, file.name)
          put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
          put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/LiveStudio")
          put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return@thread
        resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
        values.clear()
        values.put(MediaStore.Video.Media.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        file.delete()
        handler.post {
          Toast.makeText(context, "บันทึกคลิปแล้ว: แกลเลอรี › Movies/LiveStudio", Toast.LENGTH_LONG).show()
        }
      } catch (e: Exception) {
        handler.post {
          Toast.makeText(context, "บันทึกลงแกลเลอรีไม่สำเร็จ ไฟล์ยังอยู่ที่ ${file.absolutePath}", Toast.LENGTH_LONG).show()
        }
      }
    }
  }

  // ---------------------------------------------------------------- controls

  private fun switchCamera() {
    val cam = stream.videoSource as? Camera2Source
    if (cam == null) {
      toast("กำลังใช้กล้อง USB อยู่ กด \"แหล่งภาพ\" เพื่อกลับมาใช้กล้องมือถือ")
      return
    }
    try {
      if (cam.isLanternEnabled()) cam.disableLantern()
      cam.switchCamera()
      handler.postDelayed({ tryStabilize() }, 800)
    } catch (e: Exception) {
      toast("สลับกล้องไม่ได้")
    }
    updateUi()
  }

  private fun toggleSource() {
    usingUsb = !usingUsb
    try {
      if (usingUsb) {
        stream.changeVideoSource(CameraUvcSource())
        toast("ใช้กล้อง USB: เสียบการ์ดแคปเจอร์/เว็บแคม แล้วกด \"อนุญาต\"")
      } else {
        stream.changeVideoSource(Camera2Source(applicationContext))
        handler.postDelayed({ tryStabilize() }, 1000)
        toast("ใช้กล้องมือถือ")
      }
    } catch (e: Exception) {
      usingUsb = !usingUsb
      toast("เปลี่ยนแหล่งภาพไม่ได้: ${e.message}")
    }
    updateUi()
  }

  private fun toggleMic() {
    val mic = stream.audioSource as? MicrophoneSource ?: return
    if (mic.isMuted()) mic.unMute() else mic.mute()
    updateUi()
  }

  private fun toggleFlash() {
    val cam = stream.videoSource as? Camera2Source ?: run {
      toast("ไฟแฟลชใช้ได้กับกล้องหลังของมือถือเท่านั้น")
      return
    }
    try {
      if (cam.isLanternEnabled()) cam.disableLantern() else cam.enableLantern()
    } catch (e: Exception) {
      toast("ไฟแฟลชใช้ได้กับกล้องหลังเท่านั้น")
    }
    updateUi()
  }

  private fun tryStabilize() {
    try {
      (stream.videoSource as? Camera2Source)?.enableVideoStabilization()
    } catch (_: Exception) {
    }
  }

  @SuppressLint("ClickableViewAccessibility")
  private fun setupZoom() {
    val detector = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
      override fun onScale(d: ScaleGestureDetector): Boolean {
        val cam = stream.videoSource as? Camera2Source ?: return false
        return try {
          val range = cam.getZoomRange()
          val zoom = (cam.getZoom() * d.scaleFactor).coerceIn(range.lower, range.upper)
          cam.setZoom(zoom)
          txtZoom.text = String.format(Locale.US, "%.1fx", zoom)
          txtZoom.visibility = View.VISIBLE
          handler.removeCallbacks(hideZoom)
          handler.postDelayed(hideZoom, 1200)
          true
        } catch (_: Exception) {
          false
        }
      }
    })
    surfaceView.setOnTouchListener { v, event ->
      detector.onTouchEvent(event)
      if (event.action == MotionEvent.ACTION_UP) v.performClick()
      true
    }
  }

  private val hideZoom = Runnable { txtZoom.visibility = View.GONE }

  private fun leave() {
    if (state != State.IDLE || stream.isRecording) {
      confirm("กำลังไลฟ์หรืออัดคลิปอยู่ ต้องการหยุดและออก?", "หยุดและออก") {
        stopLive()
        finish()
      }
    } else finish()
  }

  // ---------------------------------------------------------------- overlays

  private fun applyOverlays() {
    val gl = stream.getGlInterface()
    gl.clearFilters()
    if (prefs.bannerOn && prefs.bannerText.isNotBlank()) {
      addImage(OverlayMaker.banner(prefs.bannerText, outW, outH)) { sx, sy -> (100f - sx) / 2f to 100f - sy - 6f }
    }
    if (prefs.logoOn) {
      OverlayMaker.logo(logoFile, outW, outH)?.let { bmp ->
        addImage(bmp) { _, _ -> 3f to 5f }
      }
    }
  }

  private fun addImage(bmp: Bitmap, position: (Float, Float) -> Pair<Float, Float>) {
    val filter = ImageObjectFilterRender()
    stream.getGlInterface().addFilter(filter)
    filter.setImage(bmp)
    val sx = bmp.width * 100f / outW
    val sy = bmp.height * 100f / outH
    filter.setScale(sx, sy)
    val (x, y) = position(sx, sy)
    filter.setPosition(x, y)
  }

  private fun showOverlayDialog() {
    val view = LayoutInflater.from(this).inflate(R.layout.dialog_overlay, null)
    val editBanner = view.findViewById<TextInputEditText>(R.id.editBanner)
    val switchBanner = view.findViewById<MaterialSwitch>(R.id.switchBanner)
    val switchLogo = view.findViewById<MaterialSwitch>(R.id.switchLogo)
    val imgLogo = view.findViewById<ImageView>(R.id.imgLogo)
    logoPreview = imgLogo

    editBanner.setText(prefs.bannerText)
    switchBanner.isChecked = prefs.bannerOn
    switchLogo.isChecked = prefs.logoOn && logoFile.exists()
    if (logoFile.exists()) imgLogo.setImageBitmap(BitmapFactory.decodeFile(logoFile.absolutePath))

    view.findViewById<MaterialButton>(R.id.btnPickLogo).setOnClickListener {
      pickLogo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
      switchLogo.isChecked = true
    }

    MaterialAlertDialogBuilder(this)
      .setTitle("โลโก้และข้อความบนจอ")
      .setView(view)
      .setPositiveButton("ใช้เลย") { _, _ ->
        prefs.bannerText = editBanner.text?.toString()?.trim() ?: ""
        prefs.bannerOn = switchBanner.isChecked && prefs.bannerText.isNotEmpty()
        prefs.logoOn = switchLogo.isChecked && logoFile.exists()
        applyOverlays()
      }
      .setNegativeButton("ยกเลิก", null)
      .setOnDismissListener { logoPreview = null }
      .show()
  }

  private fun saveLogo(uri: Uri): Boolean = try {
    val bmp = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
    if (bmp == null) false else {
      val maxSide = 800
      val scale = minOf(1f, maxSide.toFloat() / maxOf(bmp.width, bmp.height))
      val out = if (scale < 1f) Bitmap.createScaledBitmap(
        bmp, (bmp.width * scale).toInt().coerceAtLeast(1), (bmp.height * scale).toInt().coerceAtLeast(1), true
      ) else bmp
      FileOutputStream(logoFile).use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
      true
    }
  } catch (_: Exception) {
    false
  }

  // ---------------------------------------------------------------- UI

  private val ticker = object : Runnable {
    override fun run() {
      updateStatusText()
      handler.postDelayed(this, 1000)
    }
  }

  private fun updateStatusText() {
    val now = SystemClock.elapsedRealtime()
    when {
      state == State.LIVE -> {
        txtStatus.text = "●  LIVE  " + formatTime(now - liveStartedAt) + if (stream.isRecording) "  · REC" else ""
        txtStatus.setBackgroundResource(R.drawable.bg_pill_live)
      }
      state == State.CONNECTING -> {
        txtStatus.text = "กำลังเชื่อมต่อ…"
        txtStatus.setBackgroundResource(R.drawable.bg_pill_idle)
      }
      stream.isRecording -> {
        txtStatus.text = "●  REC  " + formatTime(now - recordStartedAt)
        txtStatus.setBackgroundResource(R.drawable.bg_pill_live)
      }
      else -> {
        txtStatus.text = if (prefs.platform == Platform.RECORD) "พร้อมอัด" else "พร้อมไลฟ์ · " + platformName()
        txtStatus.setBackgroundResource(R.drawable.bg_pill_idle)
      }
    }
  }

  private fun updateUi() {
    updateStatusText()
    val active = state != State.IDLE || (prefs.platform == Platform.RECORD && stream.isRecording)
    btnLive.setBackgroundResource(if (active) R.drawable.bg_live_active else R.drawable.bg_live_idle)
    txtLive.text = when {
      active -> "หยุด"
      prefs.platform == Platform.RECORD -> "อัด"
      else -> "ไลฟ์"
    }
    btnRecord.text = if (stream.isRecording) "หยุดอัด" else "อัดคลิป"
    setTopIcon(btnRecord, if (stream.isRecording) R.drawable.ic_stop else R.drawable.ic_record)

    val muted = (stream.audioSource as? MicrophoneSource)?.isMuted() == true
    btnMic.text = if (muted) "ปิดเสียง" else "ไมค์"
    setTopIcon(btnMic, if (muted) R.drawable.ic_mic_off else R.drawable.ic_mic)

    val lantern = (stream.videoSource as? Camera2Source)?.let {
      try { it.isLanternEnabled() } catch (_: Exception) { false }
    } == true
    setTopIcon(btnFlash, if (lantern) R.drawable.ic_flash_on else R.drawable.ic_flash_off)

    btnSource.text = if (usingUsb) "กล้อง USB" else "กล้องมือถือ"
    setTopIcon(btnSource, if (usingUsb) R.drawable.ic_usb else R.drawable.ic_videocam)
  }

  private fun setTopIcon(view: TextView, res: Int) {
    view.setCompoundDrawablesRelativeWithIntrinsicBounds(null, ContextCompat.getDrawable(this, res), null, null)
  }

  private fun platformName() = when (prefs.platform) {
    Platform.YOUTUBE -> "YouTube"
    Platform.FACEBOOK -> "Facebook"
    Platform.CUSTOM -> "RTMP"
    Platform.RECORD -> "อัดคลิป"
  }

  private fun formatTime(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) String.format(Locale.US, "%d:%02d:%02d", s / 3600, (s % 3600) / 60, s % 60)
    else String.format(Locale.US, "%02d:%02d", s / 60, s % 60)
  }

  private fun hideSystemBars() {
    WindowCompat.setDecorFitsSystemWindows(window, false)
    WindowCompat.getInsetsController(window, window.decorView).apply {
      hide(WindowInsetsCompat.Type.systemBars())
      systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }
  }

  private fun confirm(message: String, okText: String, onOk: () -> Unit) {
    MaterialAlertDialogBuilder(this)
      .setMessage(message)
      .setPositiveButton(okText) { _, _ -> onOk() }
      .setNegativeButton("ยกเลิก", null)
      .show()
  }

  private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()

  // ---------------------------------------------------------------- ConnectChecker

  override fun onConnectionStarted(url: String) {
    bitrateAdapter?.reset()
  }

  override fun onConnectionSuccess() {
    runOnUiThread {
      if (state != State.LIVE) liveStartedAt = SystemClock.elapsedRealtime()
      state = State.LIVE
      txtBitrate.visibility = View.VISIBLE
      updateUi()
      toast("ออนไลฟ์แล้ว")
    }
  }

  override fun onConnectionFailed(reason: String) {
    runOnUiThread {
      if (stream.getStreamClient().reTry(5000, reason)) {
        state = State.CONNECTING
        txtStatus.text = "สัญญาณหลุด กำลังเชื่อมต่อใหม่…"
      } else {
        stopLive()
        MaterialAlertDialogBuilder(this)
          .setTitle("เชื่อมต่อไม่สำเร็จ")
          .setMessage("ตรวจสอบว่า\n• Stream key ถูกต้องและยังไม่หมดอายุ\n• อินเทอร์เน็ตใช้งานได้\n• ช่อง YouTube เปิดใช้งานไลฟ์แล้ว\n\nรายละเอียด: $reason")
          .setPositiveButton("ตกลง", null)
          .show()
      }
    }
  }

  override fun onDisconnect() {
    runOnUiThread {
      txtBitrate.visibility = View.GONE
      updateUi()
    }
  }

  override fun onAuthError() {
    runOnUiThread {
      stopLive()
      toast("Stream key หรือรหัสผ่านไม่ถูกต้อง")
    }
  }

  override fun onAuthSuccess() {}

  override fun onStreamingStats(report: StreamingStatsReport) {
    runOnUiThread {
      bitrateAdapter?.onStreamingStats(report)
      val mbps = report.smoothedBitrate / 1_000_000f
      txtBitrate.text = String.format(Locale.US, "%.1f Mbps", mbps)
    }
  }
}
