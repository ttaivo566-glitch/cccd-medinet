package vn.medinet.cccdscan

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Tự kiểm tra bản mới ở GitHub Releases (repo public), hỏi xác nhận, tải APK rồi mở trình cài đặt.
 * Android bắt buộc người dùng bấm "Cài đặt" – không thể cài hoàn toàn âm thầm.
 */
class UpdateChecker(private val activity: AppCompatActivity) {

    companion object {
        const val REPO = "ttaivo566-glitch/cccd-medinet"
    }

    private data class Info(val code: Long, val url: String, val notes: String)

    private var pendingApk: File? = null

    private val settingsLauncher =
        activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            val apk = pendingApk ?: return@registerForActivityResult
            if (activity.packageManager.canRequestPackageInstalls()) install(apk)
            else Toast.makeText(activity, "Chưa cho phép cài đặt, cập nhật bị hủy", Toast.LENGTH_LONG).show()
        }

    fun checkAndPrompt() {
        Thread {
            val info = try { fetchLatest() } catch (e: Exception) { null } ?: return@Thread
            val current = PackageInfoCompat.getLongVersionCode(
                activity.packageManager.getPackageInfo(activity.packageName, 0)
            )
            if (info.code > current) {
                activity.runOnUiThread { if (!activity.isFinishing) showDialog(info) }
            }
        }.start()
    }

    private fun fetchLatest(): Info? {
        val c = URL("https://api.github.com/repos/$REPO/releases/latest")
            .openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 8000
        c.setRequestProperty("Accept", "application/vnd.github+json")
        try {
            if (c.responseCode != 200) return null
            val json = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            val body = json.optString("body")
            val code = Regex("versionCode=(\\d+)").find(body)?.groupValues?.get(1)?.toLongOrNull()
                ?: return null
            val assets = json.getJSONArray("assets")
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                if (a.getString("name").endsWith(".apk")) {
                    val notes = body.lines().filterNot { it.startsWith("versionCode=") }
                        .joinToString("\n").trim()
                    return Info(code, a.getString("browser_download_url"), notes)
                }
            }
            return null
        } finally {
            c.disconnect()
        }
    }

    private fun showDialog(info: Info) {
        val msg = buildString {
            append("Đã có bản mới (số ${info.code}). Cập nhật ngay?")
            if (info.notes.isNotBlank()) append("\n\n").append(info.notes)
        }
        AlertDialog.Builder(activity)
            .setTitle("Có bản cập nhật mới")
            .setMessage(msg)
            .setPositiveButton("Cập nhật") { _, _ -> download(info) }
            .setNegativeButton("Để sau", null)
            .show()
    }

    private fun download(info: Info) {
        val dlg = AlertDialog.Builder(activity)
            .setTitle("Đang tải bản cập nhật")
            .setMessage("0%")
            .setCancelable(false)
            .create()
        dlg.show()
        Thread {
            try {
                val dir = File(activity.cacheDir, "updates").apply { mkdirs() }
                val out = File(dir, "CCCD-Medinet.apk")
                val c = URL(info.url).openConnection() as HttpURLConnection
                c.connectTimeout = 15000
                c.readTimeout = 30000
                val total = c.contentLengthLong
                c.inputStream.use { input ->
                    out.outputStream().use { o ->
                        val buf = ByteArray(32 * 1024)
                        var read = 0L
                        var last = -1
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            o.write(buf, 0, n)
                            read += n
                            if (total > 0) {
                                val p = (read * 100 / total).toInt()
                                if (p != last) {
                                    last = p
                                    activity.runOnUiThread { dlg.setMessage("$p%") }
                                }
                            }
                        }
                    }
                }
                if (out.length() < 1_000_000) throw IllegalStateException("File tải về không hợp lệ")
                activity.runOnUiThread { dlg.dismiss(); install(out) }
            } catch (e: Exception) {
                activity.runOnUiThread {
                    dlg.dismiss()
                    Toast.makeText(activity, "Tải bản cập nhật thất bại, thử lại sau", Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    private fun install(apk: File) {
        if (!activity.packageManager.canRequestPackageInstalls()) {
            pendingApk = apk
            Toast.makeText(
                activity,
                "Hãy bật \"Cho phép từ nguồn này\" rồi quay lại app",
                Toast.LENGTH_LONG
            ).show()
            settingsLauncher.launch(
                Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${activity.packageName}")
                )
            )
            return
        }
        val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.fileprovider", apk)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        activity.startActivity(intent)
    }
}
