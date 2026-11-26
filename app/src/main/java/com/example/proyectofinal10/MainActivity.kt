
package com.example.proyectofinal10

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Bundle
import android.util.Log
import android.content.Intent
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.components.containers.NormalizedLandmark
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.channels.FileChannel
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.acos
import kotlin.math.max
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import kotlin.math.sqrt
import android.widget.PopupMenu

class MainActivity : AppCompatActivity() {

    private lateinit var viewFinder: PreviewView
    private lateinit var tvResult: TextView
    private lateinit var btnRegister: Button
    private lateinit var btnVerify: Button
    private lateinit var cameraExecutor: ExecutorService

    private var tfliteInterpreter: Interpreter? = null
    private var faceLandmarker: FaceLandmarker? = null


    private lateinit var secureStorage: SecureStorage

    private val consentPreferences by lazy {
        getSharedPreferences("FaceRecognitionConsent", MODE_PRIVATE)
    }

    @Volatile
    private var requestedAction: PendingAction? = null

    @Volatile
    private var lastFaceDetected: Boolean? = null
    @Volatile
    private var livenessInProgress = false

    // Estas variables se utilizan desde el hilo de la cámara.
    private var blinkStage = 0
    private var openFrames = 0
    private var closedFrames = 0
    private var reopenFrames = 0
    private var livenessStartTime = 0L
    private var blinkDebugFrames = 0
    private var requiredBlinks = 1
    private var completedBlinks = 0

    private var yawDebugFrames = 0

    // Control de las tres capturas del registro facial.
    private val registrationEmbeddings = mutableListOf<FloatArray>()

    private var currentRegistrationPose = 0

    private val registrationPoses = listOf(
        RegistrationPose.FRONT,
        RegistrationPose.LEFT,
        RegistrationPose.RIGHT
    )
    @Volatile
    private var verificationFinished = false

    private enum class PendingAction {
        REGISTER,
        VERIFY
    }
    private var actionAfterConsent: PendingAction = PendingAction.REGISTER

    private enum class RegistrationPose {
        FRONT,
        LEFT,
        RIGHT
    }
    // Control de las tres capturas durante la verificación.
    private val verificationEmbeddings = mutableListOf<FloatArray>()

    private var currentVerificationPose = 0

    private val verificationPoses = listOf(
        FacePose.FRONT,
        FacePose.LEFT,
        FacePose.RIGHT
    )

    // Indica si ya se superó la prueba de vida
// y está en curso la verificación de las tres poses.
    @Volatile
    private var verificationSessionActive = false
    private var verificationSessionStartTime = 0L

    companion object {
        private const val CONSENT_KEY = "biometric_consent_v1"
        private const val REQUEST_CODE_PERMISSIONS = 10
        private const val PREF_EMBEDDING = "registered_embedding"

        private const val PREF_EMBEDDINGS = "registered_embeddings_v1"

        private val REQUIRED_PERMISSIONS =
            arrayOf(Manifest.permission.CAMERA)

        // Umbral angular de referencia Qualcomm.
        private const val THRESHOLD = 0.65f

        private const val IMAGE_SIZE = 112
        private const val EMBEDDING_SIZE = 128

        private const val TAG = "MobileFaceNet"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContentView(R.layout.activity_main)
        secureStorage = SecureStorage(this)



        viewFinder = findViewById(R.id.viewFinder)
        tvResult = findViewById(R.id.tvResult)
        btnRegister = findViewById(R.id.btnRegister)
        btnVerify = findViewById(R.id.btnVerify)

        cameraExecutor = Executors.newSingleThreadExecutor()

        initTFLiteModel()
        initFaceLandmarker()

        btnRegister.setOnClickListener {
            requestFaceAction(PendingAction.REGISTER)
        }

        btnVerify.setOnClickListener {
            requestFaceAction(PendingAction.VERIFY)
        }

        val btnMoreOptions = findViewById<Button>(R.id.btnMoreOptions)

        btnMoreOptions.setOnClickListener {

            val popup = PopupMenu(this, btnMoreOptions)

            popup.menuInflater.inflate(
                R.menu.main_menu,
                popup.menu
            )

            popup.setOnMenuItemClickListener { item ->

                when (item.itemId) {

                    R.id.menuRevokeConsent -> {
                        showRevokeConsentDialog()
                        true
                    }

                    R.id.menuLogout -> {
                        val intent = Intent(this, LoginActivity::class.java)
                        startActivity(intent)
                        finish()
                        true
                    }

                    else -> false
                }
            }

            popup.show()
        }

        if (allPermissionsGranted()) {
            startCamera()
        } else {
            ActivityCompat.requestPermissions(
                this,
                REQUIRED_PERMISSIONS,
                REQUEST_CODE_PERMISSIONS
            )
        }
    }
    private fun showRevokeConsentDialog() {

        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Revocar consentimiento")
            .setMessage(
                "¿Estás seguro de que deseas revocar el consentimiento " +
                        "y eliminar tus datos biométricos registrados?"
            )
            .setNegativeButton("Cancelar") { dialog, _ ->
                dialog.dismiss()
            }
            .setPositiveButton("Revocar y eliminar") { _, _ ->

                // Eliminar el embedding almacenado
                secureStorage.remove(PREF_EMBEDDING)
                secureStorage.remove(PREF_EMBEDDINGS)

                registrationEmbeddings.clear()
                currentRegistrationPose = 0

                verificationEmbeddings.clear()
                currentVerificationPose = 0
                verificationSessionActive = false
                verificationSessionStartTime = 0L

                // Eliminar el consentimiento
                consentPreferences.edit()
                    .remove(CONSENT_KEY)
                    .remove("consent_date")
                    .apply()

                // Restablecer el estado del reconocimiento
                requestedAction = null
                resetLiveness()
                verificationFinished = false

                showMessage("Consentimiento revocado y datos biométricos eliminados.")
            }
            .show()
    }

    // --------------------------------------------------
    // CARGAR MOBILEFACENET
    // --------------------------------------------------

    private fun initTFLiteModel() {
        try {
            assets.openFd("mobilefacenet.tflite").use { descriptor ->

                FileInputStream(descriptor.fileDescriptor).use { stream ->

                    val channel = stream.channel

                    val modelBuffer = channel.map(
                        FileChannel.MapMode.READ_ONLY,
                        descriptor.startOffset,
                        descriptor.declaredLength
                    )

                    tfliteInterpreter = Interpreter(modelBuffer)
                }
            }

            val interpreter = tfliteInterpreter
                ?: throw IllegalStateException("Modelo no disponible")

            require(interpreter.inputTensorCount == 2) {
                "MobileFaceNet necesita dos entradas"
            }

            val inputShape = interpreter.getInputTensor(0).shape()

            require(inputShape.contentEquals(intArrayOf(1, 3, 112, 112))) {
                "Dimensiones de entrada inesperadas"
            }

            val outputShape =
                interpreter.getOutputTensor(0).shape()

            require(outputShape.contentEquals(intArrayOf(2, 128))) {
                "Dimensiones de salida inesperadas"
            }

            Log.i(TAG, "Modelo MobileFaceNet cargado correctamente")
            Log.i(TAG, "Entrada: ${inputShape.contentToString()}")
            Log.i(TAG, "Salida: ${outputShape.contentToString()}")

            runOnUiThread {
                tvResult.text =
                    "MODELO CARGADO\nBuscando rostro..."
            }

        } catch (e: Exception) {
            Log.e(TAG, "Error al cargar MobileFaceNet", e)

            runOnUiThread {
                tvResult.text =
                    "Error al cargar modelo: ${e.message}"
            }
        }
    }

    // --------------------------------------------------
    // CARGAR MEDIAPIPE
    // --------------------------------------------------

    private fun initFaceLandmarker() {
        try {
            val baseOptions = BaseOptions.builder()
                .setModelAssetPath("face_landmarker.task")
                .build()

            val options =
                FaceLandmarker.FaceLandmarkerOptions.builder()
                    .setBaseOptions(baseOptions)
                    .setRunningMode(RunningMode.IMAGE)
                    .setNumFaces(2)
                    .build()

            faceLandmarker =
                FaceLandmarker.createFromOptions(this, options)

            Log.i("FaceLandmarker", "Detector facial cargado")

        } catch (e: Exception) {
            Log.e("FaceLandmarker", "Error al cargar detector", e)

            tvResult.text =
                "Error al cargar detector facial: ${e.message}"
        }
    }

    // --------------------------------------------------
    // INICIAR CAMARA
    // --------------------------------------------------

    private fun startCamera() {

        val cameraProviderFuture =
            ProcessCameraProvider.getInstance(this)

        cameraProviderFuture.addListener({

            try {
                val cameraProvider = cameraProviderFuture.get()

                val preview = Preview.Builder()
                    .build()
                    .also {
                        it.setSurfaceProvider(viewFinder.surfaceProvider)
                    }

                val imageAnalysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(
                        ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST
                    )
                    .setOutputImageFormat(
                        ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888
                    )
                    .build()

                imageAnalysis.setAnalyzer(cameraExecutor) { imageProxy ->

                    try {
                        analyzeImage(imageProxy)
                    } catch (e: Exception) {
                        Log.e(
                            "FaceDetection",
                            "Error analizando imagen",
                            e
                        )
                    } finally {
                        imageProxy.close()
                    }
                }

                cameraProvider.unbindAll()

                cameraProvider.bindToLifecycle(
                    this,
                    CameraSelector.DEFAULT_FRONT_CAMERA,
                    preview,
                    imageAnalysis
                )

                tvResult.text = "Buscando rostro..."

            } catch (e: Exception) {
                Log.e("CameraX", "Error al iniciar cámara", e)

                tvResult.text =
                    "Error al iniciar cámara: ${e.message}"
            }

        }, ContextCompat.getMainExecutor(this))
    }

    // --------------------------------------------------
    // ANALIZAR IMAGEN
    // --------------------------------------------------

    private fun analyzeImage(imageProxy: ImageProxy) {

        val detector = faceLandmarker ?: return

        val bitmap = imageProxyToBitmap(imageProxy)

        try {
            val mpImage = BitmapImageBuilder(bitmap).build()

            try {
                val result = detector.detect(mpImage)

                val detectedFaces = result.faceLandmarks()

// No aceptar si no hay rostros.
                if (detectedFaces.isEmpty()) {
                    updateDetectionStatus(false)
                    return
                }

// No aceptar si aparecen dos o más rostros.
                if (detectedFaces.size != 1) {
                    updateDetectionStatus(false)
                    showMessage(
                        "Se detectaron varias personas.\n" +
                                "Debe aparecer solamente un rostro."
                    )
                    return
                }

// Tenemos exactamente un rostro.
                val landmarks = detectedFaces[0]

                updateDetectionStatus(true)

                yawDebugFrames++

                if (yawDebugFrames % 15 == 0) {

                    val yawIndicator = calculateYawIndicator(landmarks)

                    Log.i(
                        "FaceOrientation",
                        "Indicador de giro: $yawIndicator"
                    )
                }


                val action = requestedAction

// Si se acaba de pulsar un botón.
                if (action != null) {

                    if (requestedAction != action) return
                    // Si ya comenzó la verificación, capturamos la siguiente pose.
                    if (action == PendingAction.VERIFY && verificationSessionActive) {

                        val requiredPose = verificationPoses[currentVerificationPose]
                        val detectedPose = detectFacePose(landmarks)

                        if (detectedPose != requiredPose) {

                            val expectedText = when (requiredPose) {
                                FacePose.FRONT -> "Mira de frente."
                                FacePose.LEFT -> "Gira hacia la izquierda."
                                FacePose.RIGHT -> "Gira hacia la derecha."
                                FacePose.UNKNOWN -> "Orientación no reconocida."
                            }

                            val detectedText = when (detectedPose) {
                                FacePose.FRONT -> "Frontal"
                                FacePose.LEFT -> "Izquierda"
                                FacePose.RIGHT -> "Derecha"
                                FacePose.UNKNOWN -> "Desconocida"
                            }

                            requestedAction = null

                            showMessage(
                                "ORIENTACIÓN INCORRECTA\n" +
                                        "$expectedText\n" +
                                        "Detectada: $detectedText\n\n" +
                                        "Inténtalo nuevamente."
                            )

                            return
                        }

                        requestedAction = null

                        val faceBitmap = prepareFaceBitmap(bitmap, landmarks)

                        if (faceBitmap == null) {
                            showMessage("No se pudo preparar el rostro. Inténtalo nuevamente.")
                            return
                        }

                        try {
                            captureVerificationPose(faceBitmap)
                        } finally {
                            faceBitmap.recycle()
                        }

                        return
                    }

                    requestedAction = null

                    // Comprobar la orientación antes de registrar.
                    if (action == PendingAction.REGISTER) {

                        val requiredPose =
                            registrationPoses[currentRegistrationPose]

                        val detectedPose = detectFacePose(landmarks)

                        val poseMatches = when (requiredPose) {
                            RegistrationPose.FRONT -> detectedPose == FacePose.FRONT
                            RegistrationPose.LEFT -> detectedPose == FacePose.LEFT
                            RegistrationPose.RIGHT -> detectedPose == FacePose.RIGHT
                        }

                        if (!poseMatches) {

                            requestedAction = null

                            val expectedText = when (requiredPose) {
                                RegistrationPose.FRONT -> "mirar de frente"
                                RegistrationPose.LEFT -> "girar a la izquierda"
                                RegistrationPose.RIGHT -> "girar a la derecha"
                            }

                            val detectedText = when (detectedPose) {
                                FacePose.FRONT -> "frontal"
                                FacePose.LEFT -> "izquierda"
                                FacePose.RIGHT -> "derecha"
                                FacePose.UNKNOWN -> "no reconocida"
                            }

                            showMessage(
                                "Orientación incorrecta.\n" +
                                        "Necesitas: $expectedText.\n" +
                                        "Orientación detectada: $detectedText.\n" +
                                        "Inténtalo nuevamente."
                            )

                            return
                        }
                    }

                    requestedAction = null

                    // Si es una verificación, iniciar prueba de vida.
                    if (action == PendingAction.VERIFY) {

                        livenessInProgress = true
                        blinkStage = 0
                        openFrames = 0
                        closedFrames = 0
                        reopenFrames = 0
                        livenessStartTime = SystemClock.elapsedRealtime()
                        blinkDebugFrames = 0
                        requiredBlinks = kotlin.random.Random.nextInt(1, 3)
                        completedBlinks = 0

                        showMessage(
                            "PRUEBA DE VIDA\n" +
                                    "Debes parpadear $requiredBlinks " +
                                    if (requiredBlinks == 1) "vez." else "veces."
                        )

                        return
                    }

                    // Si es registro, preparar y guardar la pose.
                    val faceBitmap = prepareFaceBitmap(bitmap, landmarks)
                        ?: run {
                            showMessage("No se pudo preparar el rostro")
                            return
                        }

                    try {
                        captureRegistrationPose(faceBitmap)
                    } finally {
                        faceBitmap.recycle()
                    }

                    return
                }
                if (livenessInProgress) {

                    // Cancelar si pasan 10 segundos.
                    if (SystemClock.elapsedRealtime() - livenessStartTime > 15000L) {
                        resetLiveness()
                        showMessage("Tiempo agotado. Intenta verificar nuevamente.")
                        return
                    }

                    val faceBitmap = prepareFaceBitmap(bitmap, landmarks)
                        ?: return

                    try {
                        val blinkDetected = processBlink(
                            landmarks,
                            bitmap.width,
                            bitmap.height
                        )

                        if (blinkDetected) {
                            resetLiveness()

                            val detectedPose = detectFacePose(landmarks)

                            if (detectedPose != FacePose.FRONT) {
                                showMessage(
                                    "Parpadeo detectado.\n" +
                                            "Mira directamente a la cámara para comenzar."
                                )
                                return
                            }

                            verificationEmbeddings.clear()
                            currentVerificationPose = 0
                            verificationSessionActive = true
                            verificationSessionStartTime = SystemClock.elapsedRealtime()

                            showMessage("Vida detectada. Capturando rostro frontal...")

                            captureVerificationPose(faceBitmap)
                        }

                    } finally {
                        faceBitmap.recycle()
                    }
                }


            } finally {
                mpImage.close()
            }

        } finally {
            bitmap.recycle()
        }
    }

    // --------------------------------------------------
    // CONVERTIR IMAGEN DE CAMERAX A BITMAP
    // --------------------------------------------------

    private fun imageProxyToBitmap(
        image: ImageProxy
    ): Bitmap {

        require(image.planes.isNotEmpty()) {
            "La imagen no contiene planos"
        }

        val plane = image.planes[0]
        val buffer = plane.buffer.duplicate()

        val width = image.width
        val height = image.height

        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride

        require(pixelStride >= 4) {
            "Formato RGBA inesperado"
        }

        val pixels = IntArray(width * height)

        for (row in 0 until height) {
            for (col in 0 until width) {

                val index =
                    row * rowStride + col * pixelStride

                val red = buffer.get(index).toInt() and 0xFF
                val green = buffer.get(index + 1).toInt() and 0xFF
                val blue = buffer.get(index + 2).toInt() and 0xFF
                val alpha = buffer.get(index + 3).toInt() and 0xFF

                pixels[row * width + col] =
                    (alpha shl 24) or
                            (red shl 16) or
                            (green shl 8) or
                            blue
            }
        }

        val bitmap = Bitmap.createBitmap(
            pixels,
            width,
            height,
            Bitmap.Config.ARGB_8888
        )

        val rotation = image.imageInfo.rotationDegrees

        if (rotation == 0) return bitmap

        val matrix = Matrix().apply {
            postRotate(rotation.toFloat())
        }

        val rotated = Bitmap.createBitmap(
            bitmap,
            0,
            0,
            bitmap.width,
            bitmap.height,
            matrix,
            true
        )

        if (rotated !== bitmap) {
            bitmap.recycle()
        }

        return rotated
    }

    // --------------------------------------------------
    // PREPARAR ROSTRO 112 X 112
    // --------------------------------------------------


    private fun prepareFaceBitmap(
        source: Bitmap,
        landmarks: List<NormalizedLandmark>
    ): Bitmap? {

        // Necesitamos los puntos faciales 33, 133, 362, 263 y 1.
        if (landmarks.size <= 362) return null

        // Obtener coordenadas de un punto facial en píxeles.
        fun getPoint(index: Int): FloatArray {
            val point = landmarks[index]

            return floatArrayOf(
                point.x() * source.width,
                point.y() * source.height
            )
        }

        // Centros de los ojos.
        val eye1A = getPoint(33)
        val eye1B = getPoint(133)

        val eye2A = getPoint(362)
        val eye2B = getPoint(263)

        val leftEyeX = (eye1A[0] + eye1B[0]) / 2f
        val leftEyeY = (eye1A[1] + eye1B[1]) / 2f

        val rightEyeX = (eye2A[0] + eye2B[0]) / 2f
        val rightEyeY = (eye2A[1] + eye2B[1]) / 2f

        // Punta de la nariz.
        val nose = getPoint(1)

        // Tres puntos originales.
        val sourcePoints = floatArrayOf(
            leftEyeX, leftEyeY,
            rightEyeX, rightEyeY,
            nose[0], nose[1]
        )

        // Posiciones de referencia en la imagen final 112x112.
        val targetPoints = floatArrayOf(
            38f, 42f,
            74f, 42f,
            56f, 64f
        )

        // Calcular transformación facial.
        val matrix = Matrix()

        val success = matrix.setPolyToPoly(
            sourcePoints,
            0,
            targetPoints,
            0,
            3
        )

        if (!success) return null

        // Crear imagen facial alineada.
        val alignedBitmap = Bitmap.createBitmap(
            IMAGE_SIZE,
            IMAGE_SIZE,
            Bitmap.Config.ARGB_8888
        )

        val canvas = Canvas(alignedBitmap)

        val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
            isAntiAlias = true
        }

        canvas.drawBitmap(
            source,
            matrix,
            paint
        )

        return alignedBitmap
    }


    private fun landmarkDistance(
        landmarks: List<NormalizedLandmark>,
        index1: Int,
        index2: Int,
        imageWidth: Int,
        imageHeight: Int
    ): Float {

        val p1 = landmarks[index1]
        val p2 = landmarks[index2]

        // Convertir las coordenadas normalizadas a píxeles.
        val dx = (p1.x() - p2.x()) * imageWidth
        val dy = (p1.y() - p2.y()) * imageHeight

        return sqrt(dx * dx + dy * dy)
    }


    private fun calculateYawIndicator(
        landmarks: List<NormalizedLandmark>
    ): Float {

        if (landmarks.size <= 362) return 0f

        // Centro del primer ojo.
        val eye1X = (
                landmarks[33].x() +
                        landmarks[133].x()
                ) / 2f

        // Centro del segundo ojo.
        val eye2X = (
                landmarks[362].x() +
                        landmarks[263].x()
                ) / 2f

        // Posición horizontal de la nariz.
        val noseX = landmarks[1].x()

        // Centro entre ambos ojos.
        val eyesCenterX = (eye1X + eye2X) / 2f

        // Distancia entre los ojos.
        val eyesDistance = kotlin.math.abs(eye2X - eye1X)

        if (eyesDistance < 0.001f) return 0f

        // Indicador normalizado de giro.
        return (noseX - eyesCenterX) / eyesDistance
    }
    private enum class FacePose {
        FRONT,
        LEFT,
        RIGHT,
        UNKNOWN
    }

    private fun detectFacePose(
        landmarks: List<NormalizedLandmark>
    ): FacePose {

        val yaw = calculateYawIndicator(landmarks)

        return when {
            yaw in -0.15f..0.15f -> FacePose.FRONT

            yaw >= 0.30f -> FacePose.LEFT

            yaw <= -0.35f -> FacePose.RIGHT

            else -> FacePose.UNKNOWN
        }
    }


    private fun eyeAspectRatio(
        landmarks: List<NormalizedLandmark>,
        indices: IntArray,
        imageWidth: Int,
        imageHeight: Int
    ): Float {

        val vertical1 = landmarkDistance(
            landmarks, indices[1], indices[5],
            imageWidth, imageHeight
        )

        val vertical2 = landmarkDistance(
            landmarks, indices[2], indices[4],
            imageWidth, imageHeight
        )

        val horizontal = landmarkDistance(
            landmarks, indices[0], indices[3],
            imageWidth, imageHeight
        )

        if (horizontal <= 0f) return 0f

        return (vertical1 + vertical2) / (2f * horizontal)
    }

    private fun processBlink(
        landmarks: List<NormalizedLandmark>,
        imageWidth: Int,
        imageHeight: Int
    ): Boolean {

        if (landmarks.size <= 362) return false

        val leftEye = eyeAspectRatio(
            landmarks,
            intArrayOf(33, 160, 158, 133, 153, 144),
            imageWidth,
            imageHeight
        )

        val rightEye = eyeAspectRatio(
            landmarks,
            intArrayOf(362, 385, 387, 263, 373, 380),
            imageWidth,
            imageHeight
        )

        val averageEye = (leftEye + rightEye) / 2f
        blinkDebugFrames++

        if (blinkDebugFrames % 10 == 0) {
            showMessage(
                "DIAGNÓSTICO DE PARPADEO\n" +
                        "Ojo izquierdo: %.3f\n".format(leftEye) +
                        "Ojo derecho: %.3f\n".format(rightEye) +
                        "Promedio: %.3f\n".format(averageEye) +
                        "Etapa: $blinkStage"
            )
        }



        // Umbrales iniciales de prueba; los ajustaremos con los valores reales.
        val openThreshold = 0.20f
        val closedThreshold = 0.16f

        when (blinkStage) {

            // Primero esperamos ojos abiertos.
            0 -> {
                if (averageEye > openThreshold) {
                    openFrames++
                } else {
                    openFrames = 0
                }

                if (openFrames >= 1) {
                    blinkStage = 1
                    closedFrames = 0

                    showMessage("Ahora parpadea.")
                    Log.i(TAG, "Ojos abiertos detectados")
                }
            }

            // Después esperamos que se cierren.
            1 -> {
                if (averageEye < closedThreshold) {
                    closedFrames++
                } else {
                    closedFrames = 0
                }

                if (closedFrames >= 1) {
                    blinkStage = 2
                    reopenFrames = 0

                    Log.i(TAG, "Cierre de ojos detectado")
                }
            }

            // Finalmente esperamos que vuelvan a abrirse.
            2 -> {
                if (averageEye > openThreshold) {
                    reopenFrames++
                } else {
                    reopenFrames = 0
                }

                if (reopenFrames >= 2) {

                    completedBlinks++

                    Log.i(TAG, "Parpadeo $completedBlinks de $requiredBlinks")

                    if (completedBlinks >= requiredBlinks) {
                        Log.i(TAG, "Prueba de vida completada")
                        return true
                    }

                    // Preparar la detección del siguiente parpadeo.
                    blinkStage = 0
                    openFrames = 0
                    closedFrames = 0
                    reopenFrames = 0

                    showMessage(
                        "Parpadeo $completedBlinks de $requiredBlinks completado.\n" +
                                "Parpadea otra vez."
                    )
                }
            }
        }

        return false
    }


    private fun resetLiveness() {
        livenessInProgress = false
        blinkStage = 0
        openFrames = 0
        closedFrames = 0
        reopenFrames = 0
        livenessStartTime = 0L
        requiredBlinks = 1
        completedBlinks = 0
    }



    // --------------------------------------------------
    // CONVERTIR BITMAP EN TENSOR NCHW RGB FLOAT32
    // --------------------------------------------------

    private fun bitmapToTensor(
        bitmap: Bitmap
    ): Array<Array<Array<FloatArray>>> {

        val resized = if (
            bitmap.width != IMAGE_SIZE ||
            bitmap.height != IMAGE_SIZE
        ) {
            Bitmap.createScaledBitmap(
                bitmap,
                IMAGE_SIZE,
                IMAGE_SIZE,
                true
            )
        } else {
            bitmap
        }

        val tensor =
            Array(1) {
                Array(3) {
                    Array(IMAGE_SIZE) {
                        FloatArray(IMAGE_SIZE)
                    }
                }
            }

        for (y in 0 until IMAGE_SIZE) {
            for (x in 0 until IMAGE_SIZE) {

                val pixel = resized.getPixel(x, y)

                val red =
                    android.graphics.Color.red(pixel) / 255f

                val green =
                    android.graphics.Color.green(pixel) / 255f

                val blue =
                    android.graphics.Color.blue(pixel) / 255f

                tensor[0][0][y][x] = red
                tensor[0][1][y][x] = green
                tensor[0][2][y][x] = blue
            }
        }

        if (resized !== bitmap) {
            resized.recycle()
        }

        return tensor
    }

    // --------------------------------------------------
    // EXTRAER EMBEDDING FACIAL
    // --------------------------------------------------


    private fun extractEmbedding(
        face: Bitmap
    ): FloatArray {

        val totalStart = android.os.SystemClock.elapsedRealtimeNanos()

        val interpreter = tfliteInterpreter
            ?: throw IllegalStateException(
                "MobileFaceNet no está disponible"
            )

        // Medir el preprocesamiento.
        val preprocessingStart =
            android.os.SystemClock.elapsedRealtimeNanos()

        val input1 = bitmapToTensor(face)
        val input2 = bitmapToTensor(face)

        val preprocessingEnd =
            android.os.SystemClock.elapsedRealtimeNanos()

        // Preparar las salidas.
        val output = Array(2) {
            FloatArray(EMBEDDING_SIZE)
        }

        val outputs = HashMap<Int, Any>()
        outputs[0] = output

        // Medir la inferencia del modelo.
        val inferenceStart =
            android.os.SystemClock.elapsedRealtimeNanos()

        interpreter.runForMultipleInputsOutputs(
            arrayOf(input1, input2),
            outputs
        )

        val inferenceEnd =
            android.os.SystemClock.elapsedRealtimeNanos()

        // Normalizar el embedding.
        val embedding = normalizeVector(output[0])

        val totalEnd =
            android.os.SystemClock.elapsedRealtimeNanos()

        // Convertir nanosegundos a milisegundos.
        val preprocessingMs =
            (preprocessingEnd - preprocessingStart) / 1_000_000.0

        val inferenceMs =
            (inferenceEnd - inferenceStart) / 1_000_000.0

        val totalMs =
            (totalEnd - totalStart) / 1_000_000.0

        Log.i(TAG, "PREPROCESAMIENTO: $preprocessingMs ms")
        Log.i(TAG, "INFERENCIA MOBILENETFACENET: $inferenceMs ms")
        Log.i(TAG, "TIEMPO TOTAL EMBEDDING: $totalMs ms")

        return embedding
    }
 

    // --------------------------------------------------
    // NORMALIZAR VECTOR
    // --------------------------------------------------

    private fun normalizeVector(
        vector: FloatArray
    ): FloatArray {

        var sum = 0f

        for (value in vector) {
            sum += value * value
        }

        val norm = sqrt(sum)

        require(norm > 0f && norm.isFinite()) {
            "Embedding facial inválido"
        }

        return FloatArray(vector.size) {
            vector[it] / norm
        }
    }

    // --------------------------------------------------
    // REGISTRAR ROSTRO
    // --------------------------------------------------

    private fun registerFace(face: Bitmap) {

        try {
            showMessage("Registrando rostro...")

            val embedding = extractEmbedding(face)

            val saved = secureStorage.save(
                PREF_EMBEDDING,
                embedding.joinToString(",")
            )

            if (!saved) {
                throw IllegalStateException(
                    "No se pudo guardar el rostro"
                )
            }

            Log.i(TAG, "Rostro registrado correctamente")

            showMessage(
                "¡ROSTRO REGISTRADO!\n" +
                        "Ya puedes verificar tu identidad."
            )

        } catch (e: Exception) {

            Log.e(TAG, "Error al registrar rostro", e)

            showMessage(
                "Error al registrar rostro: ${e.message}"
            )
        }
    }

    private fun captureRegistrationPose(face: Bitmap) {

        try {
            showMessage("Procesando captura...")

            val embedding = extractEmbedding(face)

            registrationEmbeddings.add(embedding)
            currentRegistrationPose++

            // Todavía faltan poses por registrar.
            if (currentRegistrationPose < registrationPoses.size) {

                val nextMessage = when (
                    registrationPoses[currentRegistrationPose]
                ) {
                    RegistrationPose.FRONT ->
                        "Mira directamente a la cámara."

                    RegistrationPose.LEFT ->
                        "Gira ligeramente el rostro hacia la izquierda."

                    RegistrationPose.RIGHT ->
                        "Gira ligeramente el rostro hacia la derecha."
                }

                showMessage(
                    "Captura ${registrationEmbeddings.size}/3 correcta.\n" +
                            nextMessage +
                            "\nPulsa Registrar rostro para continuar."
                )

                return
            }

            // Ya tenemos las tres capturas.
            val savedEmbeddings = registrationEmbeddings.joinToString("|") {
                it.joinToString(",")
            }

            val saved = secureStorage.save(
                PREF_EMBEDDINGS,
                savedEmbeddings
            )

            if (!saved) {
                // Permitir repetir la última captura si falla el guardado.
                registrationEmbeddings.removeAt(registrationEmbeddings.lastIndex)
                currentRegistrationPose--

                throw IllegalStateException(
                    "No se pudieron guardar las tres capturas."
                )
            }

            // Eliminar el registro antiguo de una sola captura.
            secureStorage.remove(PREF_EMBEDDING)

            Log.i(TAG, "Tres poses registradas correctamente")

            registrationEmbeddings.clear()
            currentRegistrationPose = 0

            showMessage(
                "¡REGISTRO FACIAL COMPLETADO!\n" +
                        "Se guardaron las tres poses correctamente."
            )

        } catch (e: Exception) {

            Log.e(TAG, "Error al registrar las poses", e)

            showMessage(
                "Error al registrar la pose: ${e.message}"
            )
        }
    }

    // --------------------------------------------------
    // VERIFICAR ROSTRO
    // --------------------------------------------------

    private fun verifyFace(face: Bitmap) {

        try {
            // Obtener las tres referencias cifradas.
            val savedEmbeddings = secureStorage.get(PREF_EMBEDDINGS)

            if (savedEmbeddings == null) {
                showMessage(
                    "Primero debes registrar las tres poses del rostro."
                )
                return
            }

            showMessage("Verificando identidad...")

            // Separar las tres poses.
            val embeddingsList = savedEmbeddings.split("|")

            require(embeddingsList.size == 3) {
                "El registro facial está incompleto."
            }

            // Convertir cada pose en un vector.
            val referenceVectors = embeddingsList.map { saved ->

                val vector = saved
                    .split(",")
                    .map { it.toFloat() }
                    .toFloatArray()

                require(vector.size == EMBEDDING_SIZE) {
                    "Una de las referencias tiene dimensiones incorrectas."
                }

                vector
            }

            // La primera referencia corresponde al rostro frontal.
            val frontalReference = referenceVectors[0]

            // Obtener el embedding del rostro actual.
            val liveVector = extractEmbedding(face)

            // Comparar con la referencia frontal.
            evaluateVerification(
                liveVector,
                frontalReference
            )

        } catch (e: Exception) {

            Log.e(TAG, "Error al verificar rostro", e)

            showMessage(
                "Error en la verificación: ${e.message}"
            )
        }
    }

    private fun captureVerificationPose(face: Bitmap) {

        try {
            showMessage("Procesando pose...")

            // Obtener el embedding de la pose actual.
            val embedding = extractEmbedding(face)

            verificationEmbeddings.add(embedding)
            currentVerificationPose++

            // Todavía faltan capturas.
            if (currentVerificationPose < verificationPoses.size) {

                val nextMessage = when (
                    verificationPoses[currentVerificationPose]
                ) {
                    FacePose.FRONT ->
                        "Mira directamente a la cámara."

                    FacePose.LEFT ->
                        "Gira ligeramente el rostro hacia la izquierda."

                    FacePose.RIGHT ->
                        "Gira ligeramente el rostro hacia la derecha."

                    FacePose.UNKNOWN ->
                        "No se reconoce la orientación."
                }

                showMessage(
                    "Captura ${verificationEmbeddings.size}/3 correcta.\n" +
                            nextMessage +
                            "\nPulsa Verificar para continuar."
                )

                return
            }

            // Ya tenemos las tres capturas.
            evaluateThreePoseVerification()

        } catch (e: Exception) {

            Log.e(TAG, "Error al capturar pose de verificación", e)

            showMessage(
                "Error al procesar la pose: ${e.message}"
            )
        }
    }
    private fun evaluateThreePoseVerification() {

        try {
            val savedEmbeddings = secureStorage.get(PREF_EMBEDDINGS)
                ?: throw IllegalStateException(
                    "No existen referencias faciales registradas."
                )

            val savedVectors = savedEmbeddings.split("|")

            require(savedVectors.size == 3) {
                "El registro facial está incompleto."
            }

            require(verificationEmbeddings.size == 3) {
                "No se capturaron las tres poses."
            }

            val referenceVectors = savedVectors.map { saved ->

                val vector = saved
                    .split(",")
                    .map { it.toFloat() }
                    .toFloatArray()

                require(vector.size == EMBEDDING_SIZE) {
                    "Una referencia tiene dimensiones incorrectas."
                }

                vector
            }

            // Comparar cada pose con su referencia correspondiente.
            val similarities = verificationEmbeddings.indices.map { index ->

                calculateCosineSimilarity(
                    verificationEmbeddings[index],
                    referenceVectors[index]
                )
            }

            // Las tres comparaciones deben superar el umbral.
            val samePerson = similarities.all {
                it >= THRESHOLD
            }

            verificationFinished = true

            Log.i(TAG, "Similitud frontal: ${similarities[0]}")
            Log.i(TAG, "Similitud izquierda: ${similarities[1]}")
            Log.i(TAG, "Similitud derecha: ${similarities[2]}")

            val resultMessage = if (samePerson) {
                "IDENTIDAD VERIFICADA\nMISMA PERSONA"
            } else {
                "IDENTIDAD NO VERIFICADA\nNO SE SUPERARON TODAS LAS COMPARACIONES"
            }

            runOnUiThread {

                tvResult.text =
                    "$resultMessage\n\n" +
                            "Frontal: %.4f\n".format(similarities[0]) +
                            "Izquierda: %.4f\n".format(similarities[1]) +
                            "Derecha: %.4f\n".format(similarities[2]) +
                            "Umbral: $THRESHOLD"

                tvResult.setBackgroundColor(
                    if (samePerson) {
                        0x9900AA00.toInt()
                    } else {
                        0x99CC0000.toInt()
                    }
                )
            }

        } catch (e: Exception) {

            Log.e(TAG, "Error al comparar las tres poses", e)

            showMessage(
                "Error en la verificación: ${e.message}"
            )

        } finally {

            verificationEmbeddings.clear()
            currentVerificationPose = 0
            verificationSessionActive = false
            verificationSessionStartTime = 0L
        }
    }

    // --------------------------------------------------
    // SIMILITUD COSENO
    // --------------------------------------------------

    private fun calculateCosineSimilarity(
        vectorA: FloatArray,
        vectorB: FloatArray
    ): Float {

        require(
            vectorA.size == vectorB.size &&
                    vectorA.isNotEmpty()
        ) {
            "Vectores incompatibles"
        }

        var dotProduct = 0f
        var normA = 0f
        var normB = 0f

        for (i in vectorA.indices) {

            dotProduct += vectorA[i] * vectorB[i]

            normA += vectorA[i] * vectorA[i]

            normB += vectorB[i] * vectorB[i]
        }

        require(normA > 0f && normB > 0f) {
            "Vector facial inválido"
        }

        return (
                dotProduct /
                        (sqrt(normA) * sqrt(normB))
                ).coerceIn(-1f, 1f)
    }

    // --------------------------------------------------
    // EVALUAR IDENTIDAD
    // --------------------------------------------------




    private fun evaluateVerification(
        vectorLive: FloatArray,
        vectorRef: FloatArray
    ) {
        val similarity = calculateCosineSimilarity(vectorLive, vectorRef)
        val samePerson = similarity >= THRESHOLD
        verificationFinished = true

        Log.i("MobileFaceNet", "Similitud: $similarity")
        Log.i("MobileFaceNet", "Umbral: $THRESHOLD")

        runOnUiThread {
            if (samePerson) {
                tvResult.text =
                    "IDENTIDAD VERIFICADA\n" +
                            "MISMA PERSONA\n" +
                            "Similitud: %.4f".format(similarity)

                tvResult.setBackgroundColor(0x9900AA00.toInt())
            } else {
                tvResult.text =
                    "IDENTIDAD NO VERIFICADA\n" +
                            "PERSONA DISTINTA\n" +
                            "Similitud: %.4f".format(similarity)

                tvResult.setBackgroundColor(0x99CC0000.toInt())
            }
        }
    }



    // --------------------------------------------------
    // SOLICITAR REGISTRO O VERIFICACIÓN
    // --------------------------------------------------

    private fun requestFaceAction(action: PendingAction) {

        if (!consentPreferences.getBoolean(CONSENT_KEY, false)) {
            actionAfterConsent = action
            showConsentDialog()
            return
        }

        if (tfliteInterpreter == null) {
            showMessage("MobileFaceNet no está cargado.")
            return
        }

        if (faceLandmarker == null) {
            showMessage("El detector facial no está cargado.")
            return
        }

        if (requestedAction != null) {
            showMessage("Espera a que termine la operación.")
            return
        }
        if (
            action == PendingAction.VERIFY &&
            verificationSessionActive &&
            SystemClock.elapsedRealtime() - verificationSessionStartTime > 30_000L
        ) {
            verificationEmbeddings.clear()
            currentVerificationPose = 0
            verificationSessionActive = false
            verificationSessionStartTime = 0L

            showMessage("La sesión expiró. Debes comenzar nuevamente.")
        }
        if (action == PendingAction.VERIFY) {
            val savedEmbeddings = secureStorage.get(PREF_EMBEDDINGS)

            if (savedEmbeddings == null || savedEmbeddings.split("|").size != 3) {
                showMessage("Primero debes registrar las tres poses de tu rostro.")
                return
            }
        }
        verificationFinished = false
        resetLiveness()
        verificationFinished = false

        if (action == PendingAction.REGISTER) {

            // Iniciar una sesión nueva solo si no hay una captura parcial.
            if (registrationEmbeddings.isEmpty()) {
                currentRegistrationPose = 0
            }

            val poseMessage = when (registrationPoses[currentRegistrationPose]) {
                RegistrationPose.FRONT ->
                    "Mira directamente a la cámara."

                RegistrationPose.LEFT ->
                    "Gira ligeramente el rostro hacia la izquierda."

                RegistrationPose.RIGHT ->
                    "Gira ligeramente el rostro hacia la derecha."
            }

            showMessage(
                "Registro facial: ${currentRegistrationPose + 1}/3\n$poseMessage"
            )
        }

        requestedAction = action

        when (action) {
            PendingAction.REGISTER -> Unit

            PendingAction.VERIFY -> showMessage(
                "VERIFICACIÓN SOLICITADA\nMira directamente a la cámara."
            )
        }
    }


    private fun showConsentDialog() {

        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Consentimiento para el registro facial")
            .setMessage(
                """
            Antes de registrar tu rostro, debes conocer cómo se utilizarán tus datos.

            1. FINALIDAD:
            Los datos faciales se utilizarán exclusivamente para realizar la verificación de identidad en esta aplicación.

            2. DATOS RECOPILADOS:
            La aplicación procesa imágenes de la cámara para generar representaciones matemáticas del rostro llamadas embeddings.

            3. ALMACENAMIENTO:
            Los embeddings se guardarán localmente en el dispositivo, protegidos mediante cifrado AES-256-GCM.

            4. FOTOGRAFÍAS:
            La aplicación procesa las imágenes temporalmente y no las guarda como fotografías de referencia.

            5. TRANSMISIÓN:
            El diseño actual almacena los embeddings localmente y no contempla enviarlos a un servidor.

            6. CONSERVACIÓN Y ELIMINACIÓN:
            Los datos se conservarán mientras se utilice el registro facial. El usuario podrá solicitar su eliminación y revocar su autorización.

            7. DECISIÓN VOLUNTARIA:
            Puedes rechazar el consentimiento. En ese caso, no se realizará el registro facial.

            Responsable del proyecto: Henrique Antonio Vasquez Valencia
            Contacto: havasquezv@udistrital.edu.co

            Al seleccionar "Acepto y continuar", autorizas el tratamiento de los datos faciales descrito anteriormente.
            """.trimIndent()
            )
            .setPositiveButton("Acepto y continuar") { _, _ ->

                val saved = consentPreferences.edit()
                    .putBoolean(CONSENT_KEY, true)
                    .putLong(
                        "consent_date",
                        System.currentTimeMillis()
                    )
                    .commit()

                if (saved) {
                    requestFaceAction(actionAfterConsent)
                } else {
                    showMessage(
                        "No se pudo guardar el consentimiento."
                    )
                }
            }
            .setNegativeButton("No acepto") { dialog, _ ->
                dialog.dismiss()

                showMessage(
                    "No se autorizó el registro facial."
                )
            }
            .setCancelable(false)
            .show()
    }


    // --------------------------------------------------
    // ACTUALIZAR DETECCIÓN
    // --------------------------------------------------



    private fun updateDetectionStatus(detected: Boolean) {

        if (lastFaceDetected == detected) return

        lastFaceDetected = detected

        runOnUiThread {
            if (requestedAction != null) return@runOnUiThread
            if (livenessInProgress) return@runOnUiThread

            // No borrar el resultado de una verificación terminada
            if (verificationFinished) return@runOnUiThread

            if (detected) {
                tvResult.text = "¡ROSTRO DETECTADO!"
                tvResult.setBackgroundColor(0x9900AA00.toInt())
            } else {
                tvResult.text = "Buscando rostro..."
                tvResult.setBackgroundColor(0x99000000.toInt())
            }
        }
    }



    // --------------------------------------------------
    // MOSTRAR MENSAJES
    // --------------------------------------------------

    private fun showMessage(message: String) {

        runOnUiThread {
            tvResult.text = message
        }
    }

    // --------------------------------------------------
    // PERMISOS
    // --------------------------------------------------

    private fun allPermissionsGranted(): Boolean {

        return REQUIRED_PERMISSIONS.all {
            ContextCompat.checkSelfPermission(
                this,
                it
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray
    ) {

        super.onRequestPermissionsResult(
            requestCode,
            permissions,
            grantResults
        )

        if (requestCode == REQUEST_CODE_PERMISSIONS) {

            if (allPermissionsGranted()) {
                startCamera()
            } else {

                Toast.makeText(
                    this,
                    "Permiso de cámara denegado.",
                    Toast.LENGTH_SHORT
                ).show()

                finish()
            }
        }
    }

    // --------------------------------------------------
    // CERRAR RECURSOS
    // --------------------------------------------------

    override fun onDestroy() {

        super.onDestroy()

        tfliteInterpreter?.close()

        faceLandmarker?.close()

        if (::cameraExecutor.isInitialized) {
            cameraExecutor.shutdown()
        }
    }
}
