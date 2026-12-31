package com.sitr.privacy

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Size
import androidx.core.net.toUri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

const val hasFace = true

@androidx.annotation.OptIn(ExperimentalGetImage::class)
@Composable
fun Main.Vision(saving: Boolean) {
    var running by remember { mutableStateOf(false) }
    var denied by remember { mutableStateOf(false) }
    var state by remember { mutableStateOf("") }
    var system by remember { mutableStateOf(saving) }
    val ask = rememberLauncherForActivityResult(RequestPermission()) { granted ->
        running = granted
        denied = !granted
    }

    DisposableEffect(Unit) {
        val observer = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_PAUSE) running = false
        }
        lifecycle.addObserver(observer)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                system = config.value.saving()
                if (system) running = false
            }
        }
        val filter = IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(receiver, filter)
        onDispose {
            lifecycle.removeObserver(observer)
            unregisterReceiver(receiver)
        }
    }

    Note(
        tr(
            "يعمل فقط هنا وأثناء ظهور الصفحة. تُحلّل الكاميرا الأمامية عدد الوجوه محلياً دون حفظ الصور أو تحديد الهوية. قد يخطئ الكشف.",
            "Only while this page is visible. The front camera counts faces locally without saving images or identifying anyone. Detection may be wrong."
        )
    )
    if (!packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_FRONT)) {
        Note(tr("لا توجد كاميرا أمامية متاحة على هذا الجهاز.", "No front camera available on this device."))
        return
    }
    if (saving || system) {
        Note(tr("متوقف لتوفير الطاقة", "Disabled for power saving"))
        return
    }
    if (!running) {
        Act(tr("أوافق على تشغيل الكاميرا لهذه الجلسة", "I agree to use the camera this session")) {
            if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                denied = false
                running = true
            } else {
                ask.launch(Manifest.permission.CAMERA)
            }
        }
        if (denied) {
            Note(
                tr(
                    "رُفض إذن الكاميرا. يمكنك تفعيله من إعدادات التطبيق إذا أردت.",
                    "Camera permission was denied. You can enable it in App settings if needed."
                )
            )
            Act(tr("إعدادات التطبيق", "App settings")) {
                go(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri())
            }
        }
        return
    }

    Text(tr("الكاميرا • جلسة نشطة", "Camera • Active session"), color = MaterialTheme.colorScheme.error)
    Label(state)
    Act(tr("إيقاف الكاميرا", "Stop camera")) { running = false }

    DisposableEffect(Unit) {
        state = tr("بدء التشغيل", "Starting")
        val detector = try {
            FaceDetection.getClient(
            FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .build()
            )
        } catch (failure: RuntimeException) {
            report(failure)
            running = false
            return@DisposableEffect onDispose { }
        }
        val analyzerExecutor = Executors.newSingleThreadExecutor()
        val future = ProcessCameraProvider.getInstance(this@Vision)
        val closed = AtomicBoolean(false)
        val inFlight = AtomicInteger(0)

        fun maybeCloseDetector() {
            if (closed.get() && inFlight.get() == 0) {
                runCatching { detector.close() }.onFailure(::report)
            }
        }

        val resolution = ResolutionSelector.Builder()
            .setResolutionStrategy(
                ResolutionStrategy(Size(480, 640), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
            )
            .build()
        val analysis = ImageAnalysis.Builder()
            .setResolutionSelector(resolution)
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()

        var lastFrameAt = 0L
        analysis.setAnalyzer(analyzerExecutor) { frame ->
            val image = frame.image
            val now = SystemClock.elapsedRealtime()
            if (image == null || closed.get() || now - lastFrameAt < 800L) {
                frame.close()
            } else {
                lastFrameAt = now
                inFlight.incrementAndGet()
                runCatching {
                    detector.process(InputImage.fromMediaImage(image, frame.imageInfo.rotationDegrees))
                        .addOnSuccessListener(mainExecutor) { faces ->
                            if (!closed.get()) {
                                state = if (faces.size > 1) tr("تنبيه • أكثر من وجه", "Alert • Multiple faces")
                                else tr("عدد الوجوه: ", "Face count: ") + faces.size
                            }
                        }
                        .addOnFailureListener(mainExecutor) { err ->
                            report(err)
                            running = false
                        }
                        .addOnCompleteListener {
                            frame.close()
                            inFlight.decrementAndGet()
                            maybeCloseDetector()
                        }
                }.onFailure { err ->
                    frame.close()
                    inFlight.decrementAndGet()
                    maybeCloseDetector()
                    mainExecutor.execute {
                        report(err)
                        running = false
                    }
                }
            }
        }

        future.addListener({
            if (!closed.get()) {
                runCatching {
                    future.get().bindToLifecycle(this@Vision, CameraSelector.DEFAULT_FRONT_CAMERA, analysis)
                }.onFailure { err ->
                    report(err)
                    running = false
                }
            }
        }, mainExecutor)

        onDispose {
            closed.set(true)
            analysis.clearAnalyzer()
            analyzerExecutor.shutdown()
            if (future.isDone) runCatching { future.get().unbind(analysis) }.onFailure(::report)
            maybeCloseDetector()
        }
    }
}
