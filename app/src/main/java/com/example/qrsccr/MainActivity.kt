package com.example.qrsccr

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.QrCode
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import java.util.concurrent.Executors

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            QRApp()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QRApp() {
    var selectedTab by remember { mutableStateOf(0) }
    val tabs = listOf("Scan QR", "Create QR")

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("QR Scanner & Generator") }
            )
        },
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { index, title ->
                    NavigationBarItem(
                        icon = {
                            Icon(
                                imageVector = if (index == 0) Icons.Default.QrCodeScanner else Icons.Default.QrCode,
                                contentDescription = title
                            )
                        },
                        label = { Text(title) },
                        selected = selectedTab == index,
                        onClick = { selectedTab = index }
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(modifier = Modifier.padding(innerPadding)) {
            when (selectedTab) {
                0 -> QRScannerScreen()
                1 -> QRGeneratorScreen()
            }
        }
    }
}

@androidx.annotation.OptIn(ExperimentalGetImage::class)
@Composable
fun QRScannerScreen() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var hasCameraPermission by remember { mutableStateOf(false) }
    var scannedResult by remember { mutableStateOf("") }
    var isTorchOn by remember { mutableStateOf(false) }
    var isProcessingBarcode by remember { mutableStateOf(false) }
    var cameraControl by remember { mutableStateOf<CameraControl?>(null) }
    val uniqueIds = remember { mutableStateOf(HashSet<String>()) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        hasCameraPermission = isGranted
        if (!isGranted) {
            Toast.makeText(context, "Camera permission is required", Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(Unit) {
        hasCameraPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    if (hasCameraPermission) {
        Box(modifier = Modifier.fillMaxSize()) {
            AndroidView(
                factory = { PreviewView(it) },
                modifier = Modifier.fillMaxSize()
            ) { previewView ->
                val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
                cameraProviderFuture.addListener({
                    val cameraProvider = cameraProviderFuture.get()
                    val preview = Preview.Builder().build().also {
                        it.setSurfaceProvider(previewView.surfaceProvider)
                    }

                    val imageAnalyzer = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()
                        .also {
                            it.setAnalyzer(
                                Executors.newSingleThreadExecutor(),
                                { imageProxy ->
                                    val mediaImage = imageProxy.image
                                    if (mediaImage != null && !isProcessingBarcode) {
                                        isProcessingBarcode = true
                                        val image = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
                                        val options = BarcodeScannerOptions.Builder()
                                            .setBarcodeFormats(Barcode.FORMAT_ALL_FORMATS)
                                            .build()
                                        val scanner = BarcodeScanning.getClient(options)
                                        scanner.process(image)
                                            .addOnSuccessListener { barcodes ->
                                                if (barcodes.isNotEmpty()) {
                                                    barcodes.forEach { barcode ->
                                                        handleBarcode(barcode, context, uniqueIds, { result ->
                                                            scannedResult = result
                                                        })
                                                    }
                                                }
                                                isProcessingBarcode = false
                                                imageProxy.close()
                                            }
                                            .addOnFailureListener {
                                                Log.e("QRScanner", "Barcode scan failed", it)
                                                Toast.makeText(context, "Scan failed", Toast.LENGTH_SHORT).show()
                                                isProcessingBarcode = false
                                                imageProxy.close()
                                            }
                                    } else {
                                        imageProxy.close()
                                    }
                                }
                            )
                        }

                    val cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
                    try {
                        cameraProvider.unbindAll()
                        val camera = cameraProvider.bindToLifecycle(
                            lifecycleOwner, cameraSelector, preview, imageAnalyzer
                        )
                        cameraControl = camera.cameraControl
                    } catch (e: Exception) {
                        Toast.makeText(context, "Failed to start camera", Toast.LENGTH_SHORT).show()
                    }
                }, ContextCompat.getMainExecutor(context))
            }

            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(16.dp)
                    .fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (scannedResult.isNotEmpty()) {
                    Text(
                        text = "Scanned: $scannedResult",
                        modifier = Modifier
                            .clickable {
                                copyTextToClipboard(context, uniqueIds.value)
                            }
                            .padding(8.dp),
                        color = Color.White,
                        style = MaterialTheme.typography.bodyLarge
                    )
                }
                Button(
                    onClick = {
                        isTorchOn = !isTorchOn
                        cameraControl?.enableTorch(isTorchOn)
                    }
                ) {
                    Text(if (isTorchOn) "Turn Off Flashlight" else "Turn On Flashlight")
                }
            }
        }
    } else {
        Text(
            text = "Camera permission is required to scan QR codes",
            modifier = Modifier
                .fillMaxSize()
                .wrapContentSize(Alignment.Center),
            style = MaterialTheme.typography.bodyLarge
        )
    }
}

@Composable
fun QRGeneratorScreen() {
    var textInput by remember { mutableStateOf(TextFieldValue("")) }
    var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        OutlinedTextField(
            value = textInput,
            onValueChange = { textInput = it },
            label = { Text("Enter text for QR code") },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(16.dp))
        Button(
            onClick = {
                if (textInput.text.isNotEmpty()) {
                    qrBitmap = generateQRCode(textInput.text)
                } else {
                    qrBitmap = null
                }
            }
        ) {
            Text("Generate QR Code")
        }
        Spacer(modifier = Modifier.height(16.dp))
        qrBitmap?.let {
            Image(
                bitmap = it.asImageBitmap(),
                contentDescription = "Generated QR Code",
                modifier = Modifier.size(200.dp)
            )
        }
    }
}

fun handleBarcode(
    barcode: Barcode,
    context: Context,
    uniqueIds: MutableState<HashSet<String>>,
    updateScannedResult: (String) -> Unit
) {
    val value = barcode.rawValue ?: barcode.displayValue
    if (value != null) {
        if (value.startsWith("http")) {
            try {
                val intent = Intent(Intent.ACTION_VIEW)
                intent.data = Uri.parse(value)
                context.startActivity(intent)
            } catch (e: Exception) {
                Toast.makeText(context, "Invalid URL", Toast.LENGTH_SHORT).show()
                Log.e("QRScanner", "Failed to open URL", e)
            }
        } else {
            uniqueIds.value.add(value)
            updateScannedResult(value)
        }
    } else {
        Toast.makeText(context, "No barcode value", Toast.LENGTH_SHORT).show()
    }
}

fun copyTextToClipboard(context: Context, uniqueIds: HashSet<String>) {
    if (uniqueIds.isNotEmpty()) {
        val textToCopy = uniqueIds.joinToString("\n")
        val clipboardManager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clipData = ClipData.newPlainText("Unique IDs", textToCopy)
        clipboardManager.setPrimaryClip(clipData)
        Toast.makeText(context, "Unique IDs copied to clipboard", Toast.LENGTH_SHORT).show()
    } else {
        Toast.makeText(context, "No Unique IDs to copy", Toast.LENGTH_SHORT).show()
    }
}

fun generateQRCode(text: String): Bitmap {
    val writer = QRCodeWriter()
    val bitMatrix = writer.encode(text, BarcodeFormat.QR_CODE, 200, 200)
    val width = bitMatrix.width
    val height = bitMatrix.height
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.RGB_565)
    for (x in 0 until width) {
        for (y in 0 until height) {
            bitmap.setPixel(x, y, if (bitMatrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
        }
    }
    return bitmap
}