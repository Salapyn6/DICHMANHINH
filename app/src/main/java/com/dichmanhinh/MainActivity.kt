package com.dichmanhinh

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : Activity() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val d = resources.displayMetrics.density
        val pad = (16 * d).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad * 2, pad, pad)
        }

        fun text(s: String, size: Float = 15f, bold: Boolean = false) = TextView(this).apply {
            text = s; textSize = size
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, pad / 2, 0, pad / 2)
        }
        fun btn(s: String, onClick: () -> Unit) = Button(this).apply {
            text = s; isAllCaps = false
            setOnClickListener { onClick() }
        }

        root.addView(text("Dịch Màn Hình", 24f, true))
        root.addView(text("Dịch chữ trên màn hình sang tiếng Việt. Hỗ trợ: Trung giản thể, Anh, Hàn, Nhật, Thái."))

        root.addView(btn("Bước 1: Cấp quyền hiển thị trên ứng dụng khác") { requestOverlay() })
        root.addView(btn("Bước 2: Tải gói ngôn ngữ (cần mạng, làm 1 lần)") { downloadModels() })

        root.addView(text("Ngôn ngữ cần dịch:"))
        val sp = Spinner(this)
        sp.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item,
            arrayOf("Tự động: Trung / Nhật / Hàn / Anh (nhanh)", "Chỉ tiếng Thái", "Tất cả 5 ngôn ngữ (chậm hơn)")
        )
        sp.setSelection(Prefs.mode(this))
        sp.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) =
                Prefs.setMode(this@MainActivity, pos)
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        root.addView(sp)

        root.addView(CheckBox(this).apply {
            text = "Tự động dịch liên tục (tốn pin hơn, màn hình có thể nhấp nháy nhẹ)"
            isChecked = Prefs.auto(this@MainActivity)
            setOnCheckedChangeListener { _, c -> Prefs.setAuto(this@MainActivity, c) }
        })

        root.addView(btn("Bước 3: Bật nút dịch nổi") { startFlow() })
        root.addView(btn("Tắt dịch") {
            stopService(Intent(this, TranslateService::class.java))
            status.text = "Đã tắt."
        })

        status = text("")
        root.addView(status)
        root.addView(
            text(
                "Cách dùng: sau Bước 3, mở ứng dụng cần dịch, chạm nút tròn \"Dịch\" để dịch, " +
                        "chạm lại (\"Xoá\") để ẩn bản dịch. Kéo nút để di chuyển."
            )
        )
        setContentView(ScrollView(this).apply { addView(root) })
    }

    private fun requestOverlay() {
        if (Settings.canDrawOverlays(this)) {
            status.text = "Đã có quyền hiển thị."
        } else {
            startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            )
        }
    }

    private fun downloadModels() {
        status.text = "Đang tải gói ngôn ngữ..."
        scope.launch {
            try {
                for (l in Tr.ALL) {
                    status.text = "Đang tải gói: $l ..."
                    Tr.download(l)
                }
                status.text = "Đang tải dữ liệu tiếng Thái ..."
                withContext(Dispatchers.IO) { ThaiOcr.download(this@MainActivity) }
                status.text = "Đã tải xong. Có thể bật dịch (Bước 3)."
            } catch (e: Exception) {
                status.text = "Lỗi tải: ${e.message}. Kiểm tra mạng rồi thử lại."
            }
        }
    }

    private fun startFlow() {
        if (!Settings.canDrawOverlays(this)) {
            status.text = "Hãy làm Bước 1 trước."
            requestOverlay()
            return
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
            return
        }
        askCapture()
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(code, perms, res)
        if (code == 1) askCapture()
    }

    private fun askCapture() {
        val mpm = getSystemService(MediaProjectionManager::class.java)
        @Suppress("DEPRECATION")
        startActivityForResult(mpm.createScreenCaptureIntent(), 100)
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 100) {
            if (resultCode == RESULT_OK && data != null) {
                startForegroundService(
                    Intent(this, TranslateService::class.java)
                        .putExtra(TranslateService.EXTRA_CODE, resultCode)
                        .putExtra(TranslateService.EXTRA_DATA, data)
                )
                status.text = "Đã bật. Mở ứng dụng cần dịch và chạm nút tròn."
                moveTaskToBack(true)
            } else {
                status.text = "Bạn chưa cho phép chụp màn hình."
            }
        }
    }
}
