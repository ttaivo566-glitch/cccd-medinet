package vn.medinet.cccdscan

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Size
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.widget.Button
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class ScanActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_CCCD = "cccd"
        const val EXTRA_NAME = "name"
        const val EXTRA_DOB = "dob"
    }

    private data class Cccd(val id: String, val name: String, val dob: String)

    private lateinit var previewView: PreviewView
    private lateinit var btnTorch: Button
    private lateinit var btnZoom: Button

    private var camera: Camera? = null
    private var torchOn = false
    private val zoomSteps = floatArrayOf(1f, 2f, 3f)
    private var zoomIndex = 1 // mặc định 2x: mã QR trên CCCD nhỏ nên zoom giúp quét xa và nhạy hơn

    private val analysisExecutor = Executors.newSingleThreadExecutor()
    private val finished = AtomicBoolean(false)

    private val scanner by lazy {
        BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                .build()
        )
    }

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) startCamera() else {
                Toast.makeText(this, "Cần cấp quyền Camera để quét CCCD", Toast.LENGTH_LONG).show()
                finish()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_scan)

        previewView = findViewById(R.id.previewView)
        btnTorch = findViewById(R.id.btnTorch)
        btnZoom = findViewById(R.id.btnZoom)

        findViewById<Button>(R.id.btnClose).setOnClickListener { finish() }
        btnTorch.setOnClickListener { toggleTorch() }
        btnZoom.setOnClickListener {
            zoomIndex = (zoomIndex + 1) % zoomSteps.size
            applyZoom()
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            == PackageManager.PERMISSION_GRANTED
        ) startCamera() else permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            val provider = future.get()

            // Phân tích ở 1080p: đủ nét để đọc mã QR nhỏ mà vẫn nhanh
            val selector = ResolutionSelector.Builder()
                .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
                .setResolutionStrategy(
                    ResolutionStrategy(
                        Size(1920, 1080),
                        ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                    )
                )
                .build()

            val preview = Preview.Builder()
                .setResolutionSelector(selector)
                .build()
                .also { it.setSurfaceProvider(previewView.surfaceProvider) }

            val analysis = ImageAnalysis.Builder()
                .setResolutionSelector(selector)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            analysis.setAnalyzer(analysisExecutor) { proxy -> analyze(proxy) }

            provider.unbindAll()
            camera = provider.bindToLifecycle(
                this, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis
            )

            if (camera?.cameraInfo?.hasFlashUnit() != true) btnTorch.isEnabled = false
            applyZoom()
            setupTouch()

            // Lấy nét giữa khung ngay khi mở
            previewView.post { focusAt(previewView.width / 2f, previewView.height * 0.45f) }
        }, ContextCompat.getMainExecutor(this))
    }

    @androidx.annotation.OptIn(markerClass = [ExperimentalGetImage::class])
    private fun analyze(proxy: ImageProxy) {
        val media = proxy.image
        if (media == null || finished.get()) {
            proxy.close()
            return
        }
        val image = InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees)
        scanner.process(image)
            .addOnSuccessListener { barcodes ->
                for (b in barcodes) {
                    // Đọc theo UTF-8 để họ tên tiếng Việt không bị lỗi dấu
                    val raw = b.rawBytes?.let { String(it, Charsets.UTF_8) }
                        ?.takeIf { it.contains("|") } ?: b.rawValue
                    val c = parseCccd(raw)
                    if (c != null && finished.compareAndSet(false, true)) {
                        runOnUiThread { onFound(c) }
                        break
                    }
                }
            }
            .addOnCompleteListener { proxy.close() }
    }

    /**
     * QR CCCD gắn chip: "số CCCD|số CMND cũ|Họ tên|Ngày sinh (ddMMyyyy)|Giới tính|Địa chỉ|Ngày cấp".
     * Lấy số CCCD 12 số (phần đầu); không có thì lấy CMND 9 số. Địa chỉ không được dùng.
     */
    private fun parseCccd(raw: String?): Cccd? {
        if (raw.isNullOrBlank()) return null
        val parts = raw.split("|").map { it.trim() }
        val first = parts.getOrNull(0)
        val second = parts.getOrNull(1)
        val id = when {
            first != null && first.matches(Regex("^\\d{12}$")) -> first
            second != null && second.matches(Regex("^\\d{9}$")) -> second
            first != null && first.matches(Regex("^\\d{9}$")) -> first
            else -> return null
        }
        val name = parts.getOrNull(2)
            ?.takeIf { it.length in 2..80 && !it.all { ch -> ch.isDigit() } } ?: ""
        val d = parts.getOrNull(3) ?: ""
        val dob = if (d.matches(Regex("^\\d{8}$")))
            d.substring(0, 2) + "/" + d.substring(2, 4) + "/" + d.substring(4) else ""
        return Cccd(id, name, dob)
    }

    private fun onFound(c: Cccd) {
        @Suppress("DEPRECATION")
        (getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator)
            ?.vibrate(VibrationEffect.createOneShot(80, VibrationEffect.DEFAULT_AMPLITUDE))
        setResult(
            RESULT_OK,
            Intent()
                .putExtra(EXTRA_CCCD, c.id)
                .putExtra(EXTRA_NAME, c.name)
                .putExtra(EXTRA_DOB, c.dob)
        )
        finish()
    }

    private fun toggleTorch() {
        torchOn = !torchOn
        camera?.cameraControl?.enableTorch(torchOn)
        btnTorch.text = if (torchOn) "Đèn: Bật" else "Đèn: Tắt"
    }

    private fun applyZoom() {
        val cam = camera ?: return
        val state = cam.cameraInfo.zoomState.value
        val wanted = zoomSteps[zoomIndex]
        val ratio = if (state != null) wanted.coerceIn(state.minZoomRatio, state.maxZoomRatio) else wanted
        cam.cameraControl.setZoomRatio(ratio)
        btnZoom.text = "Zoom ${wanted.toInt()}x"
    }

    private fun focusAt(x: Float, y: Float) {
        val cam = camera ?: return
        val point = previewView.meteringPointFactory.createPoint(x, y)
        val action = FocusMeteringAction.Builder(
            point, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
        ).setAutoCancelDuration(2, TimeUnit.SECONDS).build()
        cam.cameraControl.startFocusAndMetering(action)
    }

    private fun setupTouch() {
        val scaleDetector = ScaleGestureDetector(this,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(d: ScaleGestureDetector): Boolean {
                    val cam = camera ?: return true
                    val z = cam.cameraInfo.zoomState.value ?: return true
                    cam.cameraControl.setZoomRatio(
                        (z.zoomRatio * d.scaleFactor).coerceIn(z.minZoomRatio, z.maxZoomRatio)
                    )
                    return true
                }
            })
        val tapDetector = GestureDetector(this,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onSingleTapUp(e: MotionEvent): Boolean {
                    focusAt(e.x, e.y)
                    return true
                }
            })
        previewView.setOnTouchListener { v, e ->
            scaleDetector.onTouchEvent(e)
            if (!scaleDetector.isInProgress) tapDetector.onTouchEvent(e)
            if (e.action == MotionEvent.ACTION_UP) v.performClick()
            true
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        analysisExecutor.shutdown()
        scanner.close()
    }
}
