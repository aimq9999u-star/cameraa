package com.example.smoothcam

import android.content.ContentValues
import android.content.Context
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.provider.MediaStore
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner

data class CamInfo(
    val minZoom: Float = 1f,
    val maxZoom: Float = 1f,
    val evMin: Int = 0,
    val evMax: Int = 0
)

/** Mesin kamera: preview, foto, video (dengan stabilisasi), zoom, fokus, EV, flash. */
@OptIn(ExperimentalCamera2Interop::class)
class CameraRecorder(private val context: Context) {
    private var camera: Camera? = null
    private var imageCapture: ImageCapture? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var recording: Recording? = null
    private val executor = ContextCompat.getMainExecutor(context)

    fun bind(
        owner: LifecycleOwner,
        previewView: PreviewView,
        videoMode: Boolean,
        front: Boolean,
        ratio169: Boolean,
        stabilization: Boolean,
        flashOn: Boolean,
        onReady: (CamInfo) -> Unit
    ) {
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            try {
                val provider = future.get()
                val ratio = if (ratio169) AspectRatio.RATIO_16_9 else AspectRatio.RATIO_4_3
                val selector = if (front) CameraSelector.DEFAULT_FRONT_CAMERA
                else CameraSelector.DEFAULT_BACK_CAMERA
                val preview = Preview.Builder().setTargetAspectRatio(ratio).build().also {
                    it.setSurfaceProvider(previewView.surfaceProvider)
                }
                provider.unbindAll()
                imageCapture = null
                videoCapture = null

                val cam: Camera
                if (videoMode) {
                    val recorder = Recorder.Builder()
                        .setQualitySelector(
                            QualitySelector.from(
                                Quality.FHD,
                                FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)
                            )
                        )
                        .build()
                    val builder = VideoCapture.Builder(recorder)
                    if (stabilization) {
                        Camera2Interop.Extender(builder).setCaptureRequestOption(
                            CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                            CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON
                        )
                    }
                    val vc = builder.build()
                    videoCapture = vc
                    cam = provider.bindToLifecycle(owner, selector, preview, vc)
                    cam.cameraControl.enableTorch(flashOn)
                } else {
                    val ic = ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                        .setTargetAspectRatio(ratio)
                        .setFlashMode(if (flashOn) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF)
                        .build()
                    imageCapture = ic
                    cam = provider.bindToLifecycle(owner, selector, preview, ic)
                }
                camera = cam
                val zs = cam.cameraInfo.zoomState.value
                val ev = cam.cameraInfo.exposureState.exposureCompensationRange
                onReady(CamInfo(zs?.minZoomRatio ?: 1f, zs?.maxZoomRatio ?: 1f, ev.lower, ev.upper))
            } catch (e: Exception) {
                onReady(CamInfo())
            }
        }, executor)
    }

    fun setFlash(videoMode: Boolean, on: Boolean) {
        if (videoMode) camera?.cameraControl?.enableTorch(on)
        else imageCapture?.flashMode =
            if (on) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF
    }

    fun setZoom(ratio: Float) {
        camera?.cameraControl?.setZoomRatio(ratio)
    }

    /** Mengembalikan zoom ratio baru setelah dicubit. */
    fun pinchZoom(scale: Float): Float {
        val cam = camera ?: return 1f
        val z = cam.cameraInfo.zoomState.value ?: return 1f
        val target = (z.zoomRatio * scale).coerceIn(z.minZoomRatio, z.maxZoomRatio)
        cam.cameraControl.setZoomRatio(target)
        return target
    }

    fun setEv(index: Int) {
        camera?.cameraControl?.setExposureCompensationIndex(index)
    }

    fun focus(previewView: PreviewView, x: Float, y: Float) {
        val cam = camera ?: return
        val point = previewView.meteringPointFactory.createPoint(x, y)
        cam.cameraControl.startFocusAndMetering(FocusMeteringAction.Builder(point).build())
    }

    fun takePhoto(onResult: (String) -> Unit) {
        val ic = imageCapture ?: return
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "IMG_${System.currentTimeMillis()}")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/SmoothCam")
        }
        val options = ImageCapture.OutputFileOptions.Builder(
            context.contentResolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values
        ).build()
        ic.takePicture(options, executor, object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                onResult("Foto tersimpan di Pictures/SmoothCam")
            }

            override fun onError(exception: ImageCaptureException) {
                onResult("Gagal: ${exception.message}")
            }
        })
    }

    /** Mulai atau stop rekam. onState(sedangMerekam, pesan). */
    fun toggleRecording(onState: (Boolean, String?) -> Unit) {
        val vc = videoCapture ?: return
        if (recording != null) {
            recording?.stop()
            recording = null
            return
        }
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "VID_${System.currentTimeMillis()}")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/SmoothCam")
        }
        val options = MediaStoreOutputOptions.Builder(
            context.contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        ).setContentValues(values).build()

        recording = vc.output.prepareRecording(context, options)
            .withAudioEnabled()
            .start(executor) { event ->
                if (event is VideoRecordEvent.Finalize) {
                    recording = null
                    onState(
                        false,
                        if (event.hasError()) "Gagal merekam (kode ${event.error})"
                        else "Video tersimpan di Movies/SmoothCam"
                    )
                }
            }
        onState(true, null)
    }
}
