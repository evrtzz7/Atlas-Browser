package com.project.atlas

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.provider.Settings
import android.util.Size
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import kotlin.math.abs

/**
 * Scanner QR Code nativo no estilo Via Browser (00:12–00:16 do vídeo de referência).
 * Utiliza SurfaceView + Camera2 nativo do Android (sem dependências externas pesadas).
 * Fonte padrão Android, zero negrito forçado.
 */
class QrScannerActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_QR_RESULT = "extra_qr_result"
    }

    private lateinit var surfaceView: SurfaceView
    private lateinit var qrFrameContainer: FrameLayout
    private lateinit var qrScanLine: View
    private lateinit var permissionContainer: LinearLayout
    private lateinit var txtPermissionMessage: TextView
    private lateinit var btnGrantPermission: TextView
    private lateinit var btnFlashlight: ImageButton
    private lateinit var btnGallery: ImageButton
    private lateinit var btnPasteClipboard: TextView
    private lateinit var qrTopBar: LinearLayout
    private lateinit var qrBottomBar: LinearLayout

    private lateinit var cameraManager: CameraManager
    private var backCameraId: String? = null
    private var hasFlashUnit: Boolean = false
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var backgroundThread: HandlerThread? = null
    private var backgroundHandler: Handler? = null
    private var imageReader: android.media.ImageReader? = null
    private var lastDecodeAt = 0L
    private val decodedOnce = java.util.concurrent.atomic.AtomicBoolean(false)
    private val qrReader = com.google.zxing.MultiFormatReader().apply {
        setHints(mapOf(com.google.zxing.DecodeHintType.POSSIBLE_FORMATS to listOf(com.google.zxing.BarcodeFormat.QR_CODE)))
    }

    private var isSurfaceReady: Boolean = false
    private var isTorchOn: Boolean = false
    private var scanLineAnimator: ObjectAnimator? = null
    private var permissionPermanentlyDenied: Boolean = false

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            permissionContainer.visibility = View.GONE
            qrFrameContainer.visibility = View.VISIBLE
            startScanLineAnimation()
            if (isSurfaceReady) openCamera()
        } else {
            permissionPermanentlyDenied = !shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)
            showPermissionDeniedState()
        }
    }

    private val galleryLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        handlePickedImage(uri)
    }

    private val zxingLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            val scanned = result.data?.getStringExtra("SCAN_RESULT")?.trim().orEmpty()
            if (scanned.isNotEmpty()) {
                returnQrResult(scanned)
            }
        }
    }

    private val surfaceCallback = object : SurfaceHolder.Callback {
        override fun surfaceCreated(holder: SurfaceHolder) {
            isSurfaceReady = true
            if (hasCameraPermission()) {
                openCamera()
            }
        }

        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            // Preview acompanha o tamanho da SurfaceView automaticamente
        }

        override fun surfaceDestroyed(holder: SurfaceHolder) {
            isSurfaceReady = false
            closeCamera()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_qr_scanner)

        surfaceView = findViewById(R.id.cameraSurfaceView)
        qrFrameContainer = findViewById(R.id.qrFrameContainer)
        qrScanLine = findViewById(R.id.qrScanLine)
        permissionContainer = findViewById(R.id.permissionContainer)
        txtPermissionMessage = findViewById(R.id.txtPermissionMessage)
        btnGrantPermission = findViewById(R.id.btnGrantPermission)
        btnFlashlight = findViewById(R.id.btnFlashlight)
        btnGallery = findViewById(R.id.btnGallery)
        btnPasteClipboard = findViewById(R.id.btnPasteClipboard)
        qrTopBar = findViewById(R.id.qrTopBar)
        qrBottomBar = findViewById(R.id.qrBottomBar)

        cameraManager = getSystemService(Context.CAMERA_SERVICE) as CameraManager
        resolveBackCamera()

        applyVisualStyling()
        applyWindowInsets()

        findViewById<ImageButton>(R.id.btnBackQr).setOnClickListener { finish() }

        btnGrantPermission.setOnClickListener {
            if (permissionPermanentlyDenied) {
                val settingsIntent = Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", packageName, null)
                )
                runCatching { startActivity(settingsIntent) }
            } else {
                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            }
        }

        btnFlashlight.setOnClickListener { toggleTorch() }
        btnGallery.setOnClickListener { galleryLauncher.launch("image/*") }
        btnPasteClipboard.setOnClickListener { openFromClipboard() }

        surfaceView.holder.addCallback(surfaceCallback)

        if (!hasCameraPermission()) {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun applyVisualStyling() {
        // Linha horizontal com gradiente branco suave (estilo Via)
        qrScanLine.background = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(
                Color.TRANSPARENT,
                Color.argb(190, 255, 255, 255),
                Color.WHITE,
                Color.argb(190, 255, 255, 255),
                Color.TRANSPARENT
            )
        )

        // Fundos circulares escuros translúcidos para Lanterna e Galeria
        btnFlashlight.background = createCircleBg(active = false)
        btnGallery.background = createCircleBg(active = false)

        // Pílula discreta para opção da área de transferência
        btnPasteClipboard.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(18).toFloat()
            setColor(Color.argb(115, 20, 20, 20))
            setStroke(dp(1), Color.argb(55, 255, 255, 255))
        }

        // Botão de ação no aviso de permissão negada
        btnGrantPermission.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(20).toFloat()
            setColor(Color.argb(170, 38, 38, 38))
            setStroke(dp(1), Color.argb(90, 255, 255, 255))
        }
    }

    private fun createCircleBg(active: Boolean): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (active) Color.argb(230, 255, 255, 255) else Color.argb(120, 24, 24, 24))
            setStroke(dp(1), if (active) Color.WHITE else Color.argb(45, 255, 255, 255))
        }
    }

    private fun applyWindowInsets() {
        val topPadBase = qrTopBar.paddingTop
        val bottomPadBase = qrBottomBar.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.qrRoot)) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            qrTopBar.setPadding(
                qrTopBar.paddingLeft,
                topPadBase + bars.top,
                qrTopBar.paddingRight,
                qrTopBar.paddingBottom
            )
            qrBottomBar.setPadding(
                qrBottomBar.paddingLeft,
                qrBottomBar.paddingTop,
                qrBottomBar.paddingRight,
                bottomPadBase + bars.bottom
            )
            insets
        }
    }

    private fun resolveBackCamera() {
        try {
            for (id in cameraManager.cameraIdList) {
                val chars = cameraManager.getCameraCharacteristics(id)
                val facing = chars.get(CameraCharacteristics.LENS_FACING)
                if (facing == CameraCharacteristics.LENS_FACING_BACK) {
                    backCameraId = id
                    hasFlashUnit = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                    return
                }
            }
            // Fallback para primeira câmera disponível
            backCameraId = cameraManager.cameraIdList.firstOrNull()
            backCameraId?.let { id ->
                hasFlashUnit = cameraManager.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
        } catch (_: CameraAccessException) {
            backCameraId = null
            hasFlashUnit = false
        }
    }

    private fun hasCameraPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun showPermissionDeniedState() {
        qrFrameContainer.visibility = View.GONE
        stopScanLineAnimation()
        permissionContainer.visibility = View.VISIBLE
        if (permissionPermanentlyDenied) {
            txtPermissionMessage.text =
                "Permissão de câmera negada. Ative o acesso à câmera nas configurações ou use a área de transferência."
            btnGrantPermission.text = "Abrir configurações"
        } else {
            txtPermissionMessage.text =
                "Permissão de câmera negada. Permita o acesso para usar o leitor de código QR ou cole uma URL."
            btnGrantPermission.text = "Permitir câmera"
        }
    }

    override fun onResume() {
        super.onResume()
        startBackgroundThread()
        if (hasCameraPermission()) {
            permissionContainer.visibility = View.GONE
            qrFrameContainer.visibility = View.VISIBLE
            startScanLineAnimation()
            if (isSurfaceReady && cameraDevice == null) {
                openCamera()
            }
        }
    }

    override fun onPause() {
        stopScanLineAnimation()
        turnOffTorchSilently()
        closeCamera()
        stopBackgroundThread()
        super.onPause()
    }

    private fun startBackgroundThread() {
        if (backgroundThread != null) return
        backgroundThread = HandlerThread("AtlasQrCameraThread").also {
            it.start()
            backgroundHandler = Handler(it.looper)
        }
    }

    private fun stopBackgroundThread() {
        val thread = backgroundThread ?: return
        thread.quitSafely()
        try {
            thread.join()
        } catch (_: InterruptedException) {
            // Ignora interrupção ao encerrar tela
        } finally {
            backgroundThread = null
            backgroundHandler = null
        }
    }

    @SuppressLint("MissingPermission")
    private fun openCamera() {
        val camId = backCameraId ?: run {
            Toast.makeText(this, "Câmera indisponível neste dispositivo", Toast.LENGTH_SHORT).show()
            return
        }
        if (!hasCameraPermission() || cameraDevice != null) return

        try {
            chooseOptimalPreviewSize(camId)?.let { size ->
                surfaceView.holder.setFixedSize(size.width, size.height)
            }
            cameraManager.openCamera(camId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    cameraDevice = camera
                    createPreviewSession(camera)
                }

                override fun onDisconnected(camera: CameraDevice) {
                    camera.close()
                    cameraDevice = null
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    camera.close()
                    cameraDevice = null
                    runOnUiThread {
                        Toast.makeText(
                            this@QrScannerActivity,
                            "Não foi possível iniciar a câmera",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }, backgroundHandler)
        } catch (_: Exception) {
            Toast.makeText(this, "Erro ao acessar a câmera", Toast.LENGTH_SHORT).show()
        }
    }

    private fun chooseOptimalPreviewSize(cameraId: String): Size? {
        return try {
            val map = cameraManager.getCameraCharacteristics(cameraId)
                .get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) ?: return null
            val sizes = map.getOutputSizes(SurfaceHolder::class.java) ?: return null
            val targetRatio = 16.0 / 9.0
            sizes
                .filter { it.width in 640..1920 && it.height in 480..1080 }
                .minByOrNull { abs((it.width.toDouble() / it.height.toDouble()) - targetRatio) }
                ?: sizes.firstOrNull()
        } catch (_: Exception) {
            null
        }
    }

    private fun createPreviewSession(camera: CameraDevice) {
        if (!isSurfaceReady) return
        val surface = surfaceView.holder.surface ?: return
        imageReader?.close()
        val reader = android.media.ImageReader.newInstance(1280, 720, android.graphics.ImageFormat.YUV_420_888, 2)
        reader.setOnImageAvailableListener({ r -> decodeFrame(r) }, backgroundHandler)
        imageReader = reader
        val readerSurface = reader.surface
        try {
            val requestBuilder = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(surface)
                addTarget(readerSurface)
                set(
                    CaptureRequest.CONTROL_AF_MODE,
                    CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                )
                if (isTorchOn && hasFlashUnit) {
                    set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_TORCH)
                }
            }

            @Suppress("DEPRECATION")
            camera.createCaptureSession(
                listOf(surface, readerSurface),
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        if (cameraDevice == null) return
                        captureSession = session
                        try {
                            session.setRepeatingRequest(requestBuilder.build(), null, backgroundHandler)
                        } catch (_: CameraAccessException) {
                            // Ignora erro transitório ao pausar
                        }
                    }

                    override fun onConfigureFailed(session: CameraCaptureSession) {
                        runOnUiThread {
                            Toast.makeText(
                                this@QrScannerActivity,
                                "Falha ao configurar preview da câmera",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                },
                backgroundHandler
            )
        } catch (_: Exception) {
            // Sessão será recriada no próximo ciclo onResume
        }
    }

    /** Le a luminancia (Y) de cada quadro e procura um QR code. Roda na thread de fundo da camera. */
    private fun decodeFrame(reader: android.media.ImageReader) {
        val image = reader.acquireLatestImage() ?: return
        try {
            val now = System.currentTimeMillis()
            if (decodedOnce.get() || now - lastDecodeAt < 120L) return
            lastDecodeAt = now
            val width = image.width
            val height = image.height
            val plane = image.planes[0]
            val rowStride = plane.rowStride
            val pixelStride = plane.pixelStride
            val buffer = plane.buffer
            val luma = ByteArray(width * height)
            val cap = buffer.capacity()
            if (pixelStride == 1 && rowStride == width && cap >= luma.size) {
                buffer.position(0)
                buffer.get(luma, 0, luma.size)
            } else {
                for (row in 0 until height) {
                    val rowStart = row * rowStride
                    if (rowStart >= cap) break
                    buffer.position(rowStart)
                    if (pixelStride == 1) {
                        val toRead = width.coerceAtMost(buffer.remaining())
                        buffer.get(luma, row * width, toRead)
                    } else {
                        for (col in 0 until width) {
                            val pos = rowStart + col * pixelStride
                            if (pos >= cap) break
                            luma[row * width + col] = buffer.get(pos)
                        }
                    }
                }
            }
            val source = com.google.zxing.PlanarYUVLuminanceSource(luma, width, height, 0, 0, width, height, false)
            val bitmap = com.google.zxing.BinaryBitmap(com.google.zxing.common.HybridBinarizer(source))
            val result = try {
                qrReader.decodeWithState(bitmap)
            } catch (_: com.google.zxing.ReaderException) {
                null
            } finally {
                qrReader.reset()
            }
            if (result != null && decodedOnce.compareAndSet(false, true)) {
                val text = result.text
                runOnUiThread { returnQrResult(text) }
            }
        } catch (_: Exception) {
            // quadro ruim: ignora e tenta o proximo
        } finally {
            image.close()
        }
    }

    private fun closeCamera() {
        try {
            captureSession?.close()
            captureSession = null
            cameraDevice?.close()
            cameraDevice = null
        } catch (_: Exception) {
            // Ignora exceções de encerramento
        }
    }

    private fun toggleTorch() {
        if (!hasFlashUnit || backCameraId == null) {
            Toast.makeText(this, "Lanterna indisponível neste dispositivo", Toast.LENGTH_SHORT).show()
            return
        }
        val nextState = !isTorchOn
        val cam = cameraDevice
        val session = captureSession

        if (cam != null && session != null && isSurfaceReady) {
            // Com sessão ativa, atualiza FLASH_MODE diretamente no CaptureRequest
            try {
                val requestBuilder = cam.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                    addTarget(surfaceView.holder.surface)
                    set(
                        CaptureRequest.CONTROL_AF_MODE,
                        CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                    )
                    set(
                        CaptureRequest.FLASH_MODE,
                        if (nextState) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF
                    )
                }
                session.setRepeatingRequest(requestBuilder.build(), null, backgroundHandler)
                updateTorchUi(nextState)
            } catch (_: Exception) {
                toggleTorchViaManager(nextState)
            }
        } else {
            toggleTorchViaManager(nextState)
        }
    }

    private fun toggleTorchViaManager(enable: Boolean) {
        val camId = backCameraId ?: return
        try {
            cameraManager.setTorchMode(camId, enable)
            updateTorchUi(enable)
        } catch (_: Exception) {
            Toast.makeText(this, "Não foi possível alternar a lanterna", Toast.LENGTH_SHORT).show()
        }
    }

    private fun turnOffTorchSilently() {
        if (!isTorchOn) return
        val camId = backCameraId
        if (cameraDevice == null && camId != null && hasFlashUnit) {
            runCatching { cameraManager.setTorchMode(camId, false) }
        }
        updateTorchUi(false)
    }

    private fun updateTorchUi(enabled: Boolean) {
        isTorchOn = enabled
        btnFlashlight.background = createCircleBg(active = enabled)
        btnFlashlight.setColorFilter(if (enabled) Color.BLACK else Color.WHITE)
    }

    private fun startScanLineAnimation() {
        qrFrameContainer.post {
            scanLineAnimator?.cancel()
            val travel = (qrFrameContainer.height - qrScanLine.height - dp(12)).coerceAtLeast(dp(120))
            scanLineAnimator = ObjectAnimator.ofFloat(
                qrScanLine,
                View.TRANSLATION_Y,
                dp(6).toFloat(),
                travel.toFloat()
            ).apply {
                duration = 2100L
                repeatCount = ValueAnimator.INFINITE
                repeatMode = ValueAnimator.REVERSE
                interpolator = AccelerateDecelerateInterpolator()
                start()
            }
        }
    }

    private fun stopScanLineAnimation() {
        scanLineAnimator?.cancel()
        scanLineAnimator = null
    }

    private fun handlePickedImage(uri: Uri) {
        val zxingIntent = Intent("com.google.zxing.client.android.SCAN").apply {
            data = uri
        }
        if (zxingIntent.resolveActivity(packageManager) != null) {
            runCatching { zxingLauncher.launch(zxingIntent) }
                .onFailure { offerClipboardFallback("Não foi possível decodificar a imagem sem um leitor QR.") }
        } else {
            offerClipboardFallback(
                "Para decodificar imagens QR sem libs pesadas, instale um leitor compatível ou cole a URL."
            )
        }
    }

    private fun openFromClipboard() {
        val cm = getSystemService(CLIPBOARD_SERVICE) as? ClipboardManager
        val clip = cm?.primaryClip?.getItemAt(0)?.text?.toString()?.trim().orEmpty()
        if (clip.isNotEmpty() && (clip.startsWith("http://") || clip.startsWith("https://"))) {
            returnQrResult(clip)
            return
        }

        // Sem URL na área de transferência: tenta leitor ZXing externo se instalado
        val zxingIntent = Intent("com.google.zxing.client.android.SCAN")
        if (zxingIntent.resolveActivity(packageManager) != null) {
            runCatching { zxingLauncher.launch(zxingIntent) }
                .onFailure {
                    Toast.makeText(this, "Nenhuma URL na área de transferência", Toast.LENGTH_SHORT).show()
                }
        } else {
            Toast.makeText(this, "Copie uma URL válida ou instale um leitor QR compatível", Toast.LENGTH_SHORT).show()
        }
    }

    private fun offerClipboardFallback(message: String) {
        val cm = getSystemService(CLIPBOARD_SERVICE) as? ClipboardManager
        val clip = cm?.primaryClip?.getItemAt(0)?.text?.toString()?.trim().orEmpty()
        if (clip.isNotEmpty() && (clip.startsWith("http://") || clip.startsWith("https://"))) {
            returnQrResult(clip)
        } else {
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        }
    }

    private fun returnQrResult(value: String) {
        val data = Intent().putExtra(EXTRA_QR_RESULT, value)
        setResult(RESULT_OK, data)
        finish()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
