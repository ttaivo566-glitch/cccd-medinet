package vn.medinet.cccdscan

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Typeface
import android.os.Bundle
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    private val kskUrl =
        "https://quanlyskcd.medinet.org.vn/app/main/dynamicreport/report/viewer-utility/KSKNCT_KiemTraNhanh_M11"
    private val bhytUrl =
        "https://baohiemxahoi.gov.vn/tracuu/Pages/tra-cuu-thoi-han-su-dung-the-bhyt.aspx"
    private val urls get() = arrayOf(kskUrl, bhytUrl)

    private lateinit var homeArea: View
    private lateinit var workArea: View
    private lateinit var webKsk: WebView
    private lateinit var webBhyt: WebView
    private lateinit var progress: ProgressBar
    private lateinit var tabKsk: TextView
    private lateinit var tabBhyt: TextView
    private lateinit var btnMode: Button

    /** -1 = màn hình chính, 0 = Khám sức khỏe, 1 = Mã BHYT */
    private var tab = -1

    // Chế độ hiển thị: 0 = điện thoại, 1 = rộng (900px), 2 = PC (1280px)
    private val modeWidths = intArrayOf(0, 900, 1280)
    private val modeLabels = arrayOf("Hiển thị: ĐT", "Hiển thị: Rộng", "Hiển thị: PC")
    private var mode = 0

    private val updater = UpdateChecker(this)

    private val scanLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode != RESULT_OK) return@registerForActivityResult
            val d = result.data ?: return@registerForActivityResult
            val id = d.getStringExtra(ScanActivity.EXTRA_CCCD) ?: return@registerForActivityResult
            val name = d.getStringExtra(ScanActivity.EXTRA_NAME) ?: ""
            val dob = d.getStringExtra(ScanActivity.EXTRA_DOB) ?: ""
            if (tab == 1) fillBhyt(id, name, dob) else fillKsk(id)
        }

    private fun currentWeb(): WebView = if (tab == 1) webBhyt else webKsk

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        homeArea = findViewById(R.id.homeArea)
        workArea = findViewById(R.id.workArea)
        webKsk = findViewById(R.id.webKsk)
        webBhyt = findViewById(R.id.webBhyt)
        progress = findViewById(R.id.progress)
        tabKsk = findViewById(R.id.tabKsk)
        tabBhyt = findViewById(R.id.tabBhyt)
        btnMode = findViewById(R.id.btnMode)

        setupWeb(webKsk)
        setupWeb(webBhyt)

        findViewById<View>(R.id.cardKsk).setOnClickListener { openTab(0) }
        findViewById<View>(R.id.cardBhyt).setOnClickListener { openTab(1) }
        tabKsk.setOnClickListener { openTab(0) }
        tabBhyt.setOnClickListener { openTab(1) }
        findViewById<View>(R.id.btnHome).setOnClickListener { showHome() }

        findViewById<Button>(R.id.btnScan).setOnClickListener {
            scanLauncher.launch(Intent(this, ScanActivity::class.java))
        }
        findViewById<Button>(R.id.btnPage).setOnClickListener { currentWeb().loadUrl(urls[tab.coerceAtLeast(0)]) }
        findViewById<Button>(R.id.btnReload).setOnClickListener { currentWeb().reload() }

        mode = getSharedPreferences("cfg", MODE_PRIVATE).getInt("mode", 0).coerceIn(0, 2)
        btnMode.text = modeLabels[mode]
        btnMode.setOnClickListener {
            mode = (mode + 1) % modeWidths.size
            getSharedPreferences("cfg", MODE_PRIVATE).edit().putInt("mode", mode).apply()
            btnMode.text = modeLabels[mode]
            if (webKsk.url != null) webKsk.reload()
            if (webBhyt.url != null) webBhyt.reload()
        }

        findViewById<TextView>(R.id.txtVersion).text = try {
            "Phiên bản " + packageManager.getPackageInfo(packageName, 0).versionName
        } catch (e: Exception) { "" }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (tab == -1) {
                    finish()
                } else {
                    val w = currentWeb()
                    if (w.canGoBack()) w.goBack() else showHome()
                }
            }
        })

        showHome()
        updater.checkAndPrompt()
    }

    // ------------------------------------------------------------------ giao diện

    private fun showHome() {
        tab = -1
        workArea.visibility = View.GONE
        homeArea.visibility = View.VISIBLE
    }

    private fun openTab(i: Int) {
        tab = i
        homeArea.visibility = View.GONE
        workArea.visibility = View.VISIBLE
        webKsk.visibility = if (i == 0) View.VISIBLE else View.GONE
        webBhyt.visibility = if (i == 1) View.VISIBLE else View.GONE
        styleTab(tabKsk, i == 0)
        styleTab(tabBhyt, i == 1)
        progress.visibility = View.GONE
        val w = currentWeb()
        if (w.url == null) w.loadUrl(urls[i])
    }

    private fun styleTab(t: TextView, active: Boolean) {
        t.setBackgroundResource(if (active) R.drawable.bg_tab_active else 0)
        t.setTextColor(if (active) 0xFF0D47A1.toInt() else 0xCCFFFFFF.toInt())
        t.setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWeb(web: WebView) {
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
                if (view === currentWeb()) progress.visibility = View.VISIBLE
            }

            override fun onPageCommitVisible(view: WebView?, url: String?) {
                applyViewport(view)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                applyViewport(view)
                if (view === currentWeb()) progress.visibility = View.GONE
                CookieManager.getInstance().flush()
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                if (view === currentWeb()) progress.progress = newProgress
            }
        }
    }

    override fun onPause() {
        super.onPause()
        CookieManager.getInstance().flush()
    }

    /** Ép trang hiển thị theo bề rộng PC để bảng kết quả hiện đủ cột ngay khi cầm dọc. */
    private fun applyViewport(view: WebView?) {
        val w = modeWidths[mode]
        if (w == 0 || view == null) return
        val js = "(function(){var m=document.querySelector('meta[name=viewport]');" +
            "if(!m){m=document.createElement('meta');m.name='viewport';document.head.appendChild(m);}" +
            "m.setAttribute('content','width=$w');})();"
        view.evaluateJavascript(js, null)
    }

    // ------------------------------------------------------------------ điền dữ liệu

    /** Trang Kiểm tra nhanh: điền số CCCD rồi tự bấm Xem. */
    private fun fillKsk(cccd: String) {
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
                var find = function(root){
                  return [].slice.call(root.querySelectorAll('.dx-button')).filter(function(b){
                    var t = b.querySelector('.dx-button-text');
                    return t && t.textContent.trim() === 'Xem';
                  })[0];
                };
                var btn = find(scope) || find(document);
                if (btn) btn.click();
              }, 300);
              return 'ok';
            })('__CCCD__');
        """.trimIndent().replace("__CCCD__", cccd)

        webKsk.evaluateJavascript(js) { res ->
            if (res != null && res.contains("no-input")) {
                Toast.makeText(
                    this,
                    "Chưa ở trang Kiểm tra nhanh. Bấm \"Trang tra cứu\" (hoặc đăng nhập) rồi quét lại.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    /**
     * Trang tra cứu BHYT: tự nhận ô theo nhãn/placeholder/tên ô rồi điền số CCCD, họ tên, ngày sinh.
     * Không bấm Tra cứu: bạn nhập mã xác nhận rồi tự bấm.
     */
    private fun fillBhyt(cccd: String, name: String, dob: String) {
        val data = JSONObject().put("id", cccd).put("name", name).put("dob", dob).toString()
        val js = """
            (function(d){
              function norm(s){
                return (s||'').toString().normalize('NFD').replace(/[\u0300-\u036f]/g,'')
                  .replace(/đ/g,'d').replace(/Đ/g,'d').toLowerCase();
              }
              function visible(el){ return !!(el.offsetWidth || el.offsetHeight || el.getClientRects().length); }
              function hint(el){
                var h = [el.placeholder, el.name, el.id, el.getAttribute('aria-label'), el.title];
                if (el.id) {
                  var l = document.querySelector('label[for="' + el.id + '"]');
                  if (l) h.push(l.textContent);
                }
                var lab = el.closest('label'); if (lab) h.push(lab.textContent);
                var prev = el.previousElementSibling; if (prev) h.push(prev.textContent);
                var par = el.parentElement;
                if (par) {
                  var t = '';
                  par.childNodes.forEach(function(n){ if (n.nodeType === 3) t += n.textContent; });
                  h.push(t);
                  if (par.previousElementSibling) h.push(par.previousElementSibling.textContent);
                }
                var td = el.closest('td');
                if (td && td.previousElementSibling) h.push(td.previousElementSibling.textContent);
                return norm(h.join(' ').slice(0, 400));
              }
              function setVal(el, v){
                var proto = el.tagName === 'TEXTAREA' ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
                var setter = Object.getOwnPropertyDescriptor(proto, 'value').set;
                el.focus();
                setter.call(el, v);
                el.dispatchEvent(new Event('input', {bubbles: true}));
                el.dispatchEvent(new Event('change', {bubbles: true}));
                el.dispatchEvent(new Event('blur', {bubbles: true}));
              }
              var iso = '';
              if (d.dob && d.dob.length === 10) iso = d.dob.substr(6,4) + '-' + d.dob.substr(3,2) + '-' + d.dob.substr(0,2);
              var inputs = [].slice.call(document.querySelectorAll(
                'input[type=text],input:not([type]),input[type=tel],input[type=number],input[type=date],input[type=search]'))
                .filter(function(el){ return visible(el) && !el.disabled && !el.readOnly; });
              var done = {id: 0, name: 0, dob: 0};
              var capt = null;
              inputs.forEach(function(el){
                var h = hint(el);
                if (/captcha|capcha|xacnhan|xac nhan|maanninh|ma bao ve/.test(h)) { capt = el; return; }
                if (!done.dob && d.dob && /ngaysinh|ngay sinh|birth|dob|ngay thang nam sinh|namsinh/.test(h)) {
                  setVal(el, el.type === 'date' ? iso : d.dob); done.dob = 1; return;
                }
                if (!done.name && d.name && /hoten|ho ten|ho va ten|hovaten|fullname|full name/.test(h)) {
                  setVal(el, d.name); done.name = 1; return;
                }
                if (!done.id && /cccd|cmnd|cancuoc|can cuoc|dinh danh|dinhdanh|ma the|mathe|bhyt|bhxh|ma so|maso|so the/.test(h)) {
                  setVal(el, d.id); done.id = 1; return;
                }
              });
              if (capt) { try { capt.focus(); } catch(e) {} }
              return {n: inputs.length, id: done.id, name: done.name, dob: done.dob};
            })(__DATA__);
        """.trimIndent().replace("__DATA__", data)

        webBhyt.evaluateJavascript(js) { res ->
            val msg = try {
                val o = JSONObject(res ?: "{}")
                val n = o.optInt("n")
                val filled = o.optInt("id") + o.optInt("name") + o.optInt("dob")
                when {
                    n == 0 -> "Không thấy ô nhập nào. Hãy bấm \"Trang tra cứu\" rồi quét lại."
                    filled == 0 -> "Chưa nhận ra ô nào để điền. Hãy báo lại để chỉnh app."
                    filled < 3 -> "Đã điền $filled/3 ô (số, họ tên, ngày sinh). Ô còn lại bạn nhập tay."
                    else -> "Đã điền xong. Nhập mã xác nhận rồi bấm Tra cứu."
                }
            } catch (e: Exception) {
                "Không điền được, hãy tải lại trang rồi quét lại."
            }
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
        }
    }
}
