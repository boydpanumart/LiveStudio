package com.boydpanumart.livestudio

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.ChipGroup
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import android.widget.TextView

/** หน้าตั้งค่าก่อนไลฟ์: เลือกช่องทาง ใส่ Stream key เลือกคุณภาพ */
class MainActivity : AppCompatActivity() {

  private lateinit var prefs: Prefs
  private lateinit var groupPlatform: ChipGroup
  private lateinit var groupQuality: ChipGroup
  private lateinit var groupOrientation: ChipGroup
  private lateinit var layoutServer: TextInputLayout
  private lateinit var editServer: TextInputEditText
  private lateinit var layoutKey: TextInputLayout
  private lateinit var editKey: TextInputEditText
  private lateinit var txtHelp: TextView
  private lateinit var switchRecord: MaterialSwitch
  private var current = Platform.YOUTUBE

  private val permissionLauncher =
    registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
      if (result.values.all { it }) openLive()
      else toast("ต้องอนุญาตกล้องและไมโครโฟนก่อน จึงจะไลฟ์ได้")
    }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    setContentView(R.layout.activity_main)
    prefs = Prefs(this)

    groupPlatform = findViewById(R.id.groupPlatform)
    groupQuality = findViewById(R.id.groupQuality)
    groupOrientation = findViewById(R.id.groupOrientation)
    layoutServer = findViewById(R.id.layoutServer)
    editServer = findViewById(R.id.editServer)
    layoutKey = findViewById(R.id.layoutKey)
    editKey = findViewById(R.id.editKey)
    txtHelp = findViewById(R.id.txtHelp)
    switchRecord = findViewById(R.id.switchRecord)

    // โหลดค่าที่เคยตั้งไว้
    current = prefs.platform
    groupPlatform.check(platformToId(current))
    groupQuality.check(if (prefs.is1080) R.id.chip1080 else R.id.chip720)
    groupOrientation.check(if (prefs.portrait) R.id.chipPortrait else R.id.chipLandscape)
    editServer.setText(prefs.customServer)
    editKey.setText(prefs.keyFor(current))
    switchRecord.isChecked = prefs.recordWhileLive
    updatePlatformUi()

    groupPlatform.setOnCheckedStateChangeListener { _, ids ->
      val id = ids.firstOrNull() ?: return@setOnCheckedStateChangeListener
      prefs.setKey(current, editKey.text?.toString() ?: "")
      current = idToPlatform(id)
      editKey.setText(prefs.keyFor(current))
      layoutKey.error = null
      layoutServer.error = null
      updatePlatformUi()
    }

    findViewById<MaterialButton>(R.id.btnStart).setOnClickListener { onStartClicked() }
  }

  private fun updatePlatformUi() {
    layoutServer.visibility = if (current == Platform.CUSTOM) View.VISIBLE else View.GONE
    layoutKey.visibility = if (current == Platform.RECORD) View.GONE else View.VISIBLE
    switchRecord.visibility = if (current == Platform.RECORD) View.GONE else View.VISIBLE
    layoutKey.hint = if (current == Platform.CUSTOM) "Stream key (ถ้ามี)" else "Stream key"
    txtHelp.text = when (current) {
      Platform.YOUTUBE ->
        "เปิด YouTube Studio → สร้าง → เริ่มสตรีมแบบสด → แท็บ \"สตรีม\" แล้วคัดลอก \"คีย์สตรีม\" มาวางด้านบน (ใส่ครั้งเดียว แอปจำไว้ให้)"
      Platform.FACEBOOK ->
        "เปิด Facebook → สร้างวิดีโอถ่ายทอดสด → เลือก \"ซอฟต์แวร์สตรีมมิ่ง\" แล้วคัดลอก \"คีย์สตรีม\" มาวาง แอปจะส่งแบบเข้ารหัส (RTMPS) ให้อัตโนมัติ"
      Platform.CUSTOM ->
        "ใช้กับ Twitch, TikTok Live (ถ้าได้สิทธิ์), OBS, vMix หรือเซิร์ฟเวอร์ของวิทยาลัย ใส่ URL เซิร์ฟเวอร์ เช่น rtmp://192.168.1.10/live และ Stream key"
      Platform.RECORD ->
        "อัดวิดีโอพร้อมโลโก้และข้อความเก็บไว้ในเครื่องอย่างเดียว ไม่ต้องใช้อินเทอร์เน็ต ไฟล์อยู่ในแกลเลอรี โฟลเดอร์ Movies/LiveStudio"
    }
  }

  private fun onStartClicked() {
    prefs.platform = current
    prefs.setKey(current, editKey.text?.toString() ?: "")
    prefs.customServer = editServer.text?.toString() ?: ""
    prefs.is1080 = groupQuality.checkedChipId == R.id.chip1080
    prefs.portrait = groupOrientation.checkedChipId == R.id.chipPortrait
    prefs.recordWhileLive = switchRecord.isChecked

    if (current == Platform.CUSTOM && prefs.customServer.isBlank()) {
      layoutServer.error = "กรุณาใส่ URL เซิร์ฟเวอร์"
      return
    }
    if ((current == Platform.YOUTUBE || current == Platform.FACEBOOK) && prefs.keyFor(current).isBlank()) {
      layoutKey.error = "กรุณาใส่ Stream key"
      return
    }
    layoutKey.error = null
    layoutServer.error = null

    val needed = arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
    val missing = needed.filter {
      ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
    }
    if (missing.isEmpty()) openLive() else permissionLauncher.launch(missing.toTypedArray())
  }

  private fun openLive() {
    startActivity(Intent(this, LiveActivity::class.java))
  }

  private fun platformToId(p: Platform) = when (p) {
    Platform.YOUTUBE -> R.id.chipYoutube
    Platform.FACEBOOK -> R.id.chipFacebook
    Platform.CUSTOM -> R.id.chipCustom
    Platform.RECORD -> R.id.chipRecord
  }

  private fun idToPlatform(id: Int) = when (id) {
    R.id.chipFacebook -> Platform.FACEBOOK
    R.id.chipCustom -> Platform.CUSTOM
    R.id.chipRecord -> Platform.RECORD
    else -> Platform.YOUTUBE
  }

  private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
}
