package org.boardgames.prototype

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.journeyapps.barcodescanner.CameraPreview
import com.journeyapps.barcodescanner.DecoratedBarcodeView
import com.journeyapps.barcodescanner.DefaultDecoderFactory

internal fun encodePairQr(code: String) = QRCodeWriter().encode(
    code, BarcodeFormat.QR_CODE, 0, 0,
    mapOf(EncodeHintType.MARGIN to 4, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M),
)

@Composable
internal fun PairQr(code: String, modifier: Modifier = Modifier) {
    val matrix = remember(code) { encodePairQr(code) }
    Canvas(modifier.size(200.dp).semantics { contentDescription = "好友配对二维码" }) {
        // Keep modules aligned to physical pixels, including the white quiet zone.
        drawRect(Color.White)
        val unit = (size.minDimension / matrix.width).toInt().toFloat()
        val origin = Offset(((size.width - unit * matrix.width) / 2).toInt().toFloat(),
            ((size.height - unit * matrix.height) / 2).toInt().toFloat())
        for (y in 0 until matrix.height) for (x in 0 until matrix.width) {
            if (matrix[x, y]) drawRect(Color.Black, origin + Offset(x * unit, y * unit), Size(unit, unit))
        }
    }
}

@Composable
internal fun PairScanButton(modifier: Modifier, enabled: Boolean, onCode: (String) -> Unit) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    var scanning by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) scanning = true
        else error = "未获得相机权限。你可以在系统设置中开启，也可以粘贴好友分享的配对码。"
    }
    QButton("扫一扫", modifier, enabled = enabled) {
        focus.clearFocus()
        when {
            !context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) ->
                error = "这台设备没有可用相机，请粘贴好友分享的配对码。"
            context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED -> scanning = true
            else -> permission.launch(Manifest.permission.CAMERA)
        }
    }
    if (scanning) {
        PairScanDialog(onDismiss = { scanning = false }, onCameraError = {
            scanning = false
            error = "无法打开相机。请检查权限、关闭其他使用相机的应用，或改用配对码。"
        }, onCode = {
            if (scanning) {
                scanning = false
                onCode(it)
            }
        })
    }
    error?.let { text ->
        AlertDialog(onDismissRequest = { error = null }, title = { Text("无法扫码") }, text = { Text(text) },
            confirmButton = { QButton("知道了") { error = null } })
    }
}

@Composable
private fun PairScanDialog(onDismiss: () -> Unit, onCameraError: () -> Unit, onCode: (String) -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val latestCode by rememberUpdatedState(onCode)
    val latestError by rememberUpdatedState(onCameraError)
    val preview = remember(context) {
        DecoratedBarcodeView(context).apply {
            barcodeView.decoderFactory = DefaultDecoderFactory(listOf(BarcodeFormat.QR_CODE))
            setStatusText("让二维码完整出现在框内")
            barcodeView.addStateListener(object : CameraPreview.StateListener {
                override fun previewSized() = Unit
                override fun previewStarted() = Unit
                override fun previewStopped() = Unit
                override fun cameraClosed() = Unit
                override fun cameraError(error: Exception) = latestError()
            })
            decodeSingle { result -> result.text?.let(latestCode) }
        }
    }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("扫描好友二维码") }, text = {
        AndroidView(factory = { preview }, modifier = Modifier.fillMaxWidth().height(320.dp))
    }, confirmButton = { QButton("取消", tone = QTone.OUTLINE, onClick = onDismiss) })
    DisposableEffect(lifecycle, preview) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> preview.resume()
                Lifecycle.Event.ON_PAUSE -> preview.pause()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            preview.pause()
        }
    }
}
