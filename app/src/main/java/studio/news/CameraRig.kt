package studio.news

import android.Manifest
import android.content.pm.PackageManager
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import androidx.camera.core.*
import androidx.camera.effects.OverlayEffect
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.*
import androidx.camera.view.PreviewView
import androidx.compose.runtime.*
import androidx.core.content.ContextCompat
import java.util.concurrent.TimeUnit

class CameraRig(private val host: StudioActivity) {
    private val executor = ContextCompat.getMainExecutor(host)
    private var provider: ProcessCameraProvider? = null
    private var capture: VideoCapture<Recorder>? = null
    private var recording: Recording? = null
    private var effect: OverlayEffect? = null
    private var renderer: HandlerThread? = null
    private var generation = 0
    var active by mutableStateOf(false)
        private set

    var ready by mutableStateOf(false)
        private set

    var elapsed by mutableLongStateOf(0L)
        private set

    var status by mutableStateOf("Starting camera")
        private set

    fun release() {
        generation++
        recording?.stop()
        provider?.unbindAll()
        effect?.close()
        effect = null
        renderer?.quitSafely()
        renderer = null
        capture = null
        ready = false
    }

    fun bind(view: PreviewView, front: Boolean) {
        if (active) return
        release()
        status = "Starting camera"
        val serial = generation
        val future = ProcessCameraProvider.getInstance(host)
        future.addListener(
            {
                if (serial != generation) return@addListener
                try {
                    val camera = future.get()
                    provider = camera
                    val selector =
                        if (front) CameraSelector.DEFAULT_FRONT_CAMERA
                        else CameraSelector.DEFAULT_BACK_CAMERA
                    val recorder =
                        Recorder.Builder()
                            .setAspectRatio(AspectRatio.RATIO_16_9)
                            .setQualitySelector(
                                QualitySelector.fromOrderedList(
                                    listOf(Quality.FHD, Quality.HD),
                                    FallbackStrategy.lowerQualityOrHigherThan(Quality.HD),
                                )
                            )
                            .build()
                    val video =
                        VideoCapture.Builder(recorder)
                            .setTargetRotation(Surface.ROTATION_0)
                            .setMirrorMode(MirrorMode.MIRROR_MODE_ON_FRONT_ONLY)
                            .build()
                    val preview = Preview.Builder().setTargetRotation(Surface.ROTATION_0).build()
                    preview.setSurfaceProvider(view.surfaceProvider)
                    val viewport =
                        ViewPort.Builder(android.util.Rational(9, 16), Surface.ROTATION_0)
                            .setScaleType(ViewPort.FILL_CENTER)
                            .build()
                    // Target both use cases to fan out one stream. No graphics are burned into the
                    // take.
                    val thread = HandlerThread("Studio video frames").apply { start() }
                    renderer = thread
                    val shared =
                        OverlayEffect(
                            CameraEffect.PREVIEW or CameraEffect.VIDEO_CAPTURE,
                            0,
                            Handler(thread.looper),
                        ) {
                            executor.execute {
                                if (serial == generation) {
                                    release()
                                    status =
                                        "Camera unavailable. Reopen the camera or try the other lens."
                                }
                            }
                        }
                    effect = shared
                    camera.bindToLifecycle(
                        host,
                        selector,
                        UseCaseGroup.Builder()
                            .setViewPort(viewport)
                            .addEffect(shared)
                            .addUseCase(preview)
                            .addUseCase(video)
                            .build(),
                    )
                    capture = video
                    ready = true
                    status = if (front) "Selfie camera" else "Rear camera"
                } catch (e: Exception) {
                    release()
                    status = "Camera unavailable. Try the other lens or reopen the camera."
                }
            },
            executor,
        )
    }

    @android.annotation.SuppressLint("MissingPermission")
    fun start(story: Story?) {
        if (active) return
        val camera = capture ?: return host.tell(status)
        if (
            listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO).any {
                ContextCompat.checkSelfPermission(host, it) != PackageManager.PERMISSION_GRANTED
            }
        )
            return
        val db = host.studio.store
        val id = db.begin(story)
        try {
            elapsed = 0
            active = true
            recording =
                camera.output
                    .prepareRecording(host, FileOutputOptions.Builder(db.file(id)).build())
                    .withAudioEnabled()
                    .start(executor) { event ->
                        elapsed =
                            TimeUnit.NANOSECONDS.toMillis(
                                event.recordingStats.recordedDurationNanos
                            )
                        if (event is VideoRecordEvent.Finalize) {
                            recording = null
                            active = false
                            val saved =
                                if (!event.hasError() && db.file(id).length() > 0) {
                                    db.set(id, "duration" to elapsed, "state" to "waiting")
                                    true
                                } else db.salvage(id)
                            if (saved) {
                                Jobs.take(host, id)
                                host.tell("Video saved in My recordings")
                            } else
                                host.tell(
                                    "Recording interrupted. Check free space and camera access."
                                )
                        }
                    }
        } catch (e: Exception) {
            active = false
            db.salvage(id)
            host.tell("Could not start filming. Check permissions and free space.")
        }
    }

    fun stop() {
        recording?.stop()
    }
}
