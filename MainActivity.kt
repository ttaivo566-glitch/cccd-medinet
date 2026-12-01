package vn.medinet.cccdscan

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.ProgressBar
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private lateinit var web: WebView
    private lateinit var progress: ProgressBar
    private lateinit var btnMode: Button

    // Chế độ hiển thị: 0 = điện thoại (mặc định), 1 = rộng (900px), 2 = PC (1280px)
    private val modeWidths = intArrayOf(0, 900, 1280)
    private val modeLabels = arrayOf("Hiển thị: ĐT", "Hiển thị: Rộng", "Hiển thị: PC")
    private var mode = 0
    private val updater = UpdateChecker(this)

    private val homeUrl =
        "https://quanlyskcd.medinet.org.vn/app/main/dynamicreport/report/viewer-utility/KSKNCT_KiemTraNhanh_M11"

    private val scanLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val cccd = result.data?.getStringExtra(ScanActivity.EXTRA_CCCD)
            if (result.resultCode == RESULT_OK && cccd != null) fillAndSearch(cccd)
        }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        web = findViewById(R.id.web)
        progress = findViewById(R.id.progress)

        findViewById<Button>(R.id.btnScan).setOnClickListener {
            scanLauncher.launch(Intent(this, ScanActivity::class.java))
        }
        findViewById<Button>(R.id.btnHome).setOnClickListener { web.loadUrl(homeUrl) }
        findViewById<Button>(R.id.btnReload).setOnClickListener { web.reload() }

        mode = getSharedPreferences("cfg", MODE_PRIVATE).getInt("mode", 0).coerceIn(0, 2)
        btnMode = findViewById(R.id.btnMode)
        btnMode.text = modeLabels[mode]
        btnMode.setOnClickListener {
            mode = (mode + 1) % modeWidths.size
            getSharedPreferences("cfg", MODE_PRIVATE).edit().putInt("mode", mode).apply()
            btnMode.text = modeLabels[mode]
            web.reload()
        }

        val s = web.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.loadWithOverviewMode = true
        s.useWideViewPort = true
        s.setSupportZoom(true)
        s.builtInZoomControls = true
        s.displayZoomControls = false
        s.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        // Bỏ dấu "; wv" để trang nhận ra giống Chrome thường trên điện thoại
        s.userAgentString = s.userAgentString.replace("; wv", "")

        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(web, true)
        }

        web.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                progress.visibility = View.VISIBLE
            }

            override fun onPageCommitVisible(view: WebView?, url: String?) {
                applyViewport()
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                applyViewport()
                progress.visibility = View.GONE
                CookieManager.getInstance().flush()
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                progress.progress = newProgress
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (web.canGoBack()) web.goBack() else finish()
            }
        })

        if (savedInstanceState != null) web.restoreState(savedInstanceState) else {
            web.loadUrl(homeUrl)
            updater.checkAndPrompt()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
    }

    override fun onPause() {
        super.onPause()
        CookieManager.getInstance().flush()
    }

    /** Ép trang hiển thị theo bề rộng PC để bảng kết quả hiện đủ cột ngay khi cầm dọc. */
    private fun applyViewport() {
        val w = modeWidths[mode]
        if (w == 0) return
        val js = "(function(){var m=document.querySelector('meta[name=viewport]');" +
            "if(!m){m=document.createElement('meta');m.name='viewport';document.head.appendChild(m);}" +
            "m.setAttribute('content','width=$w');})();"
        web.evaluateJavascript(js, null)
    }

    /** Điền số vào ô CMND/CCCD rồi bấm nút Xem. Số chỉ gồm chữ số nên an toàn khi ghép vào JS. */
    private fun fillAndSearch(cccd: String) {
        if (!cccd.matches(Regex("^\\d{9}$|^\\d{12}$"))) return
        val js = """
            (function(n){
              var el = document.querySelector('input[name="CMND"]');
              if (!el) return 'no-input';
              el.focus();
              el.value = n;
              el.dispatchEvent(new Event('input', {bubbles: true}));
              el.dispatchEvent(new Event('change', {bubbles: true}));
              setTimeout(function(){
                var scope = el.closest('form') || document;
                var btns = [].slice.call(scope.querySelectorAll('.dx-button'));
                var btn = btns.filter(function(b){
                  var t = b.querySelector('.dx-button-text');
                  return t && t.textContent.trim() === 'Xem';
                })[0];
                if (!btn) {
                  btns = [].slice.call(document.querySelectorAll('.dx-button'));
                  btn = btns.filter(function(b){
                    var t = b.querySelector('.dx-button-text');
                    return t && t.textContent.trim() === 'Xem';
                  })[0];
                }
                if (btn) btn.click();
              }, 300);
              return 'ok';
            })('$cccd');
        """.trimIndent()

        web.evaluateJavascript(js) { res ->
            if (res != null && res.contains("no-input")) {
                Toast.makeText(
                    this,
                    "Chưa ở trang Kiểm tra nhanh. Bấm nút \"Kiểm tra nhanh\" (hoặc đăng nhập) rồi quét lại.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }
}
