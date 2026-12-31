package `in`.meterlens.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.system.exitProcess

data class ReadingEntry(
    val timestamp: String,
    val reading: Double,
    val units: Double,
    val rate: Double = 0.0,
    val fixedCharge: Double = 0.0,
    val bill: Double = 0.0,
    val serialNumber: String = "",
    val meterYear: String = ""
)

data class OcrScanResult(
    val suggestedReading: String,
    val suggestedSerial: String,
    val suggestedYear: String,
    val candidates: List<String>
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MeterLensTheme {
                MeterLensApp()
            }
        }
    }
}

@Composable
fun MeterLensTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val darkTheme = isSystemInDarkTheme()
    val colorScheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MeterLensApp() {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val prefs = remember { context.getSharedPreferences("meterlens_store", Context.MODE_PRIVATE) }
    val recognizer = remember { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    DisposableEffect(Unit) {
        onDispose { recognizer.close() }
    }

    var photo by remember { mutableStateOf<Bitmap?>(null) }
    var pendingUri by remember { mutableStateOf<Uri?>(null) }
    var currentInput by remember { mutableStateOf("") }
    var tariffPerUnit by remember { mutableStateOf(prefs.getString("tariff", "6.5") ?: "6.5") }
    var fixedChargeInput by remember { mutableStateOf(prefs.getString("fixed_charge", "") ?: "") }
    var meterSerial by remember { mutableStateOf(prefs.getString("meter_serial", "") ?: "") }
    var meterYear by remember { mutableStateOf(prefs.getString("meter_year", "") ?: "") }
    var ocrCandidates by remember { mutableStateOf<List<String>>(emptyList()) }
    var chipTarget by remember { mutableStateOf("reading") }
    var status by remember { mutableStateOf("Capture or pick a meter photo, or enter the reading.") }
    var history by remember { mutableStateOf(loadHistory(prefs)) }
    var lastEntry by remember { mutableStateOf(history.firstOrNull()) }

    var showAboutDialog by remember { mutableStateOf(false) }
    var showLicenseDialog by remember { mutableStateOf(false) }
    var showClearAllDialog by remember { mutableStateOf(false) }
    var pendingDeleteIndex by remember { mutableStateOf<Int?>(null) }
    var pendingResetReading by remember { mutableStateOf<Double?>(null) }

    val rate = tariffPerUnit.toDoubleOrNull() ?: 0.0
    val fixedCharge = fixedChargeInput.toDoubleOrNull() ?: 0.0

    fun commitReading(reading: Double, resetMeter: Boolean) {
        val prev = history.firstOrNull()?.reading
        val units = if (prev == null || resetMeter) 0.0 else reading - prev
        val bill = (units * rate) + fixedCharge
        val stamp = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault()).format(Date())
        val entry = ReadingEntry(
            timestamp = stamp,
            reading = reading,
            units = units,
            rate = rate,
            fixedCharge = fixedCharge,
            bill = bill,
            serialNumber = meterSerial.trim(),
            meterYear = meterYear.trim()
        )
        val updated = listOf(entry) + history
        history = updated
        lastEntry = entry
        saveHistory(prefs, updated)
        currentInput = ""
        ocrCandidates = emptyList()
        status = "Saved: ${fmt(reading)} (+${fmt(units)} units | ₹${fmt(bill)})"
    }

    fun handleBitmap(bmp: Bitmap) {
        val scale = minOf(1f, 2048f / maxOf(bmp.width, bmp.height))
        photo = Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true)
        status = "Running OCR..."
        runOcr(recognizer, bmp, history.firstOrNull()?.reading) { result ->
            ocrCandidates = result.candidates
            if (result.suggestedReading.isNotBlank()) {
                currentInput = result.suggestedReading
            }
            if (meterSerial.isBlank() && result.suggestedSerial.isNotBlank()) {
                meterSerial = result.suggestedSerial
                prefs.edit().putString("meter_serial", result.suggestedSerial).apply()
            }
            if (meterYear.isBlank() && result.suggestedYear.isNotBlank()) {
                meterYear = result.suggestedYear
                prefs.edit().putString("meter_year", result.suggestedYear).apply()
            }
            status = when {
                result.suggestedReading.isNotBlank() ->
                    "Reading detected: ${result.suggestedReading} — verify and save."
                result.candidates.isNotEmpty() ->
                    "Numbers detected — tap a chip below or enter manually."
                else ->
                    "Reading not found; enter manually."
            }
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val uri = pendingUri
        if (ok && uri != null) {
            val bmp = loadOrientedBitmap(context, uri)
            clearTempImages(context)
            if (bmp != null) {
                handleBitmap(bmp)
            } else {
                status = "Failed to decode image."
            }
        } else {
            clearTempImages(context)
            status = "Capture cancelled."
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val uri = pendingUri ?: createTempImageUri(context).also { pendingUri = it }
            cameraLauncher.launch(uri)
        } else {
            pendingUri = null
            clearTempImages(context)
            status = "Camera permission denied."
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val bmp = loadOrientedBitmap(context, uri)
            if (bmp != null) {
                handleBitmap(bmp)
            } else {
                status = "Failed to decode selected image."
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "⚡ Meter Lens",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "👨‍💻 Developer: HANSRAJ",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                actions = {
                    if (history.isNotEmpty()) {
                        IconButton(onClick = { showClearAllDialog = true }) {
                            Icon(
                                Icons.Outlined.DeleteOutline,
                                contentDescription = "Clear history"
                            )
                        }
                    }
                    IconButton(onClick = {
                        prefs.edit().putString("tariff", tariffPerUnit).putString("fixed_charge", fixedChargeInput).putString("meter_serial", meterSerial).putString("meter_year", meterYear).commit()
                        activity?.finishAndRemoveTask()
                        exitProcess(0)
                    }) {
                        Icon(
                            Icons.Outlined.PowerSettingsNew,
                            contentDescription = "Exit app",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Bolt,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Text(
                            text = status,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }

            item {
                ElevatedCard(
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            FilledTonalButton(
                                onClick = {
                                    val uri = createTempImageUri(context)
                                    pendingUri = uri
                                    val hasPermission = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.CAMERA
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (hasPermission) {
                                        cameraLauncher.launch(uri)
                                    } else {
                                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                    }
                                },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp)
                            ) {
                                Icon(Icons.Outlined.CameraAlt, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Camera", fontWeight = FontWeight.SemiBold)
                            }
                            FilledTonalButton(
                                onClick = { galleryLauncher.launch("image/*") },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp)
                            ) {
                                Icon(Icons.Outlined.PhotoLibrary, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Gallery", fontWeight = FontWeight.SemiBold)
                            }
                        }

                        photo?.let { bmp ->
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "Captured meter",
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(200.dp)
                                    .clip(RoundedCornerShape(14.dp)),
                                contentScale = ContentScale.Crop
                            )
                        }

                        if (ocrCandidates.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.horizontalScroll(rememberScrollState())
                                ) {
                                    Text(
                                        text = "Tap chip ->",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    FilterChip(
                                        selected = chipTarget == "reading",
                                        onClick = { chipTarget = "reading" },
                                        label = { Text("Reading") }
                                    )
                                    FilterChip(
                                        selected = chipTarget == "serial",
                                        onClick = { chipTarget = "serial" },
                                        label = { Text("Serial No") }
                                    )
                                    FilterChip(
                                        selected = chipTarget == "year",
                                        onClick = { chipTarget = "year" },
                                        label = { Text("Year") }
                                    )
                                }
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.horizontalScroll(rememberScrollState())
                                ) {
                                    ocrCandidates.forEach { value ->
                                        SuggestionChip(
                                            onClick = {
                                                when (chipTarget) {
                                                    "reading" -> {
                                                        val clean = sanitizeDecimal(value)
                                                        if (clean.isNotBlank()) currentInput = clean
                                                    }
                                                    "serial" -> {
                                                        val clean = sanitizeSerial(value)
                                                        meterSerial = clean
                                                        prefs.edit().putString("meter_serial", clean).apply()
                                                    }
                                                    "year" -> {
                                                        val clean = value.filter { it.isDigit() }.take(4)
                                                        meterYear = clean
                                                        prefs.edit().putString("meter_year", clean).apply()
                                                    }
                                                }
                                            },
                                            label = { Text(value) }
                                        )
                                    }
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(
                                value = currentInput,
                                onValueChange = { currentInput = sanitizeDecimal(it) },
                                label = { Text("Reading") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1.3f)
                            )
                            OutlinedTextField(
                                value = tariffPerUnit,
                                onValueChange = {
                                    val clean = sanitizeDecimal(it)
                                    tariffPerUnit = clean
                                    prefs.edit().putString("tariff", clean).apply()
                                },
                                label = { Text("Price/Unit (₹)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(
                                value = fixedChargeInput,
                                onValueChange = {
                                    val clean = sanitizeDecimal(it)
                                    fixedChargeInput = clean
                                    prefs.edit().putString("fixed_charge", clean).apply()
                                },
                                label = { Text("Fixed Charge (₹)") },
                                placeholder = { Text("0") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1.2f)
                            )
                            OutlinedTextField(
                                value = meterYear,
                                onValueChange = {
                                    val clean = it.filter { c -> c.isDigit() }.take(4)
                                    meterYear = clean
                                    prefs.edit().putString("meter_year", clean).apply()
                                },
                                label = { Text("Meter Year") },
                                placeholder = { Text("2024") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f)
                            )
                        }

                        OutlinedTextField(
                            value = meterSerial,
                            onValueChange = {
                                val clean = sanitizeSerial(it)
                                meterSerial = clean
                                prefs.edit().putString("meter_serial", clean).apply()
                            },
                            label = { Text("Meter Serial No (Proof)") },
                            placeholder = { Text("e.g. SN12345678") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        )

                        Button(
                            onClick = {
                                val reading = currentInput.toDoubleOrNull()
                                val prev = history.firstOrNull()?.reading
                                when {
                                    reading == null -> status = "Please enter a valid reading."
                                    prev != null && reading < prev -> pendingResetReading = reading
                                    else -> commitReading(reading, resetMeter = false)
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                        ) {
                            Text("Save Reading", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
            lastEntry?.let { latest ->
                item {
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "Last Consumption",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                    Text(
                                        text = "${fmt(latest.units)} units",
                                        style = MaterialTheme.typography.headlineMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = "Estimated Bill",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                    Text(
                                        text = "₹${fmt(latest.bill)}",
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }
                            if (latest.serialNumber.isNotBlank() || latest.meterYear.isNotBlank()) {
                                val proofParts = buildList {
                                    if (latest.serialNumber.isNotBlank()) add("S/N: ${latest.serialNumber}")
                                    if (latest.meterYear.isNotBlank()) add("Year: ${latest.meterYear}")
                                }.joinToString("  •  ")
                                Text(
                                    text = "Meter Proof: $proofParts",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { showAboutDialog = true },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            Icons.Outlined.Info,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("About")
                    }
                    OutlinedButton(
                        onClick = { showLicenseDialog = true },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            Icons.Outlined.Description,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("MIT License")
                    }
                }
            }

            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(top = 4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.History,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Reading History (${history.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            if (history.isEmpty()) {
                item {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "No readings saved yet. Capture or pick a meter photo above.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            } else {
                itemsIndexed(history) { index, entry ->
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(
                                    text = "${fmt(entry.reading)}  (+${fmt(entry.units)} units)",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = entry.timestamp,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                val billLine = buildString {
                                    append("Bill: ₹${fmt(entry.bill)}")
                                    if (entry.rate > 0.0) append(" @ ₹${fmt(entry.rate)}/u")
                                    if (entry.fixedCharge > 0.0) append(" + ₹${fmt(entry.fixedCharge)} fixed")
                                }
                                Text(
                                    text = billLine,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                if (entry.serialNumber.isNotBlank() || entry.meterYear.isNotBlank()) {
                                    val proof = buildList {
                                        if (entry.serialNumber.isNotBlank()) add("S/N: ${entry.serialNumber}")
                                        if (entry.meterYear.isNotBlank()) add("Year: ${entry.meterYear}")
                                    }.joinToString(" • ")
                                    Text(
                                        text = proof,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            IconButton(onClick = { pendingDeleteIndex = index }) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = "Delete entry",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAboutDialog) {
        AlertDialog(
            onDismissRequest = { showAboutDialog = false },
            icon = { Icon(Icons.Outlined.Info, contentDescription = null) },
            title = { Text("⚡ About Meter Lens") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "👨‍💻 Developer: HANSRAJ",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                    HorizontalDivider()
                    Text(
                        text = "Features & How to Use:",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text("1. Camera & Gallery: Capture a live meter photo or select an existing photo from your gallery.")
                    Text("2. Smart OCR & Chips: On-device ML Kit scans numbers from the photo. Tap any detected chip to fill Reading, Serial No, or Meter Year.")
                    Text("3. Meter Proof: Save Meter Serial No and Meter Year with every reading as proof of which meter was read.")
                    Text("4. Locked Bill Calculation: Enter Price/Unit (₹) and optional Fixed Charge (₹). Past bills stay locked even if rates change later.")
                    Text("5. Unlimited Offline History: All readings are saved locally on your phone with individual delete and clear-all options.")
                    Text("6. Complete Privacy: Works 100% offline — your photos and meter records never leave your device.")
                }
            },
            confirmButton = {
                TextButton(onClick = { showAboutDialog = false }) {
                    Text("Close")
                }
            }
        )
    }

    if (showLicenseDialog) {
        AlertDialog(
            onDismissRequest = { showLicenseDialog = false },
            icon = { Icon(Icons.Outlined.Description, contentDescription = null) },
            title = { Text("MIT License") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        text = """
MIT License

Copyright © 2026 HANSRAJ

Permission is hereby granted, free of charge, to any person obtaining a copy of this software and associated documentation files (the "Software"), to deal in the Software without restriction, including without limitation the rights to use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the Software, and to permit persons to whom the Software is furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
                        """.trimIndent(),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showLicenseDialog = false }) {
                    Text("Close")
                }
            }
        )
    }

    pendingResetReading?.let { newVal ->
        val prevVal = history.firstOrNull()?.reading ?: 0.0
        AlertDialog(
            onDismissRequest = { pendingResetReading = null },
            title = { Text("Lower Reading Detected") },
            text = {
                Text("New reading (${fmt(newVal)}) is lower than previous (${fmt(prevVal)}). Save it as a new/replaced meter starting at 0 units?")
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingResetReading = null
                    commitReading(newVal, resetMeter = true)
                }) {
                    Text("Save as New Meter")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingResetReading = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    pendingDeleteIndex?.let { idx ->
        val itemToDelete = history.getOrNull(idx)
        AlertDialog(
            onDismissRequest = { pendingDeleteIndex = null },
            title = { Text("Delete Reading?") },
            text = {
                Text("Remove saved reading ${itemToDelete?.let { fmt(it.reading) } ?: ""} from history?")
            },
            confirmButton = {
                TextButton(onClick = {
                    val updated = history.toMutableList().apply {
                        if (idx in indices) removeAt(idx)
                    }
                    history = updated
                    lastEntry = updated.firstOrNull()
                    saveHistory(prefs, updated)
                    pendingDeleteIndex = null
                    status = "Reading deleted."
                }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteIndex = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showClearAllDialog) {
        AlertDialog(
            onDismissRequest = { showClearAllDialog = false },
            title = { Text("Clear All History?") },
            text = { Text("This will delete all ${history.size} saved readings permanently.") },
            confirmButton = {
                TextButton(onClick = {
                    prefs.edit().remove("history").remove("history_backup").commit()
                    history = emptyList()
                    lastEntry = null
                    showClearAllDialog = false
                    status = "All history cleared."
                }) {
                    Text("Clear All", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearAllDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

private tailrec fun Context.findActivity(): ComponentActivity? = when (this) {
    is ComponentActivity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun createTempImageUri(context: Context): Uri {
    val dir = File(context.cacheDir, "images").apply { mkdirs() }
    val file = File.createTempFile("meter_", ".jpg", dir)
    return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
}

private fun clearTempImages(context: Context) {
    runCatching {
        File(context.cacheDir, "images").listFiles()?.forEach { it.delete() }
    }
}

private fun loadOrientedBitmap(context: Context, uri: Uri): Bitmap? {
    val deg = context.contentResolver.openInputStream(uri)?.use { stream ->
        when (ExifInterface(stream).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
    } ?: 0f
    val raw = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) } ?: return null
    if (deg == 0f) return raw
    val m = Matrix().apply { postRotate(deg) }
    val out = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
    if (out != raw) raw.recycle()
    return out
}

private fun runOcr(
    recognizer: TextRecognizer,
    bitmap: Bitmap,
    prevReading: Double?,
    onResult: (OcrScanResult) -> Unit
) {
    recognizer.process(InputImage.fromBitmap(bitmap, 0))
        .addOnSuccessListener { res ->
            val rawText = res.text
            val numericList = Regex("""\b\d{2,10}(?:\.\d{1,2})?\b""")
                .findAll(rawText)
                .map { it.value }
                .distinct()
                .toList()
            val serialList = Regex("""\b(?=[A-Z0-9-]*\d)[A-Z0-9-]{6,16}\b""")
                .findAll(rawText.uppercase(Locale.ROOT))
                .map { it.value }
                .distinct()
                .toList()
            val candidates = (numericList + serialList).distinct().take(10)

            val yearCandidate = numericList.firstOrNull { token ->
                val y = token.toIntOrNull()
                !token.contains('.') && y != null && y in 1990..2035
            } ?: ""

            val readingCandidates = numericList.filter { token ->
                val n = token.toDoubleOrNull() ?: return@filter false
                val isYear = !token.contains('.') && n in 1990.0..2035.0
                !(isYear && numericList.size > 1)
            }.ifEmpty { numericList }

            val suggestedReading = if (prevReading != null) {
                readingCandidates
                    .mapNotNull { t -> t.toDoubleOrNull()?.let { t to it } }
                    .filter { (_, v) -> v >= prevReading && v <= prevReading + 50000.0 }
                    .minByOrNull { (_, v) -> v - prevReading }
                    ?.first
                    ?: readingCandidates
                        .filter { it.substringBefore('.').length in 3..7 }
                        .maxByOrNull { it.length }
                    ?: readingCandidates.firstOrNull()
                    ?: ""
            } else {
                readingCandidates
                    .filter { it.substringBefore('.').length in 3..7 }
                    .maxByOrNull { it.length }
                    ?: readingCandidates.firstOrNull()
                    ?: ""
            }

            val suggestedSerial = serialList.firstOrNull {
                it != suggestedReading && it != yearCandidate
            } ?: ""

            onResult(
                OcrScanResult(
                    suggestedReading = suggestedReading,
                    suggestedSerial = suggestedSerial,
                    suggestedYear = if (yearCandidate != suggestedReading) yearCandidate else "",
                    candidates = candidates
                )
            )
        }
        .addOnFailureListener {
            onResult(OcrScanResult("", "", "", emptyList()))
        }
}

private fun sanitizeDecimal(s: String): String {
    val sb = StringBuilder()
    var dot = false
    for (c in s) {
        if (c.isDigit()) sb.append(c)
        else if (c == '.' && !dot) {
            dot = true
            sb.append(c)
        }
    }
    return sb.toString()
}

private fun sanitizeSerial(s: String): String =
    s.filter { it.isLetterOrDigit() || it == '-' || it == '/' }.take(24)

private fun fmt(v: Double): String = if (v % 1.0 == 0.0) v.toLong().toString() else "%.2f".format(v)

private fun saveHistory(prefs: android.content.SharedPreferences, list: List<ReadingEntry>) {
    val arr = JSONArray()
    list.forEach { e ->
        val obj = JSONObject()
        obj.put("timestamp", e.timestamp)
        obj.put("reading", e.reading)
        obj.put("units", e.units)
        obj.put("rate", e.rate)
        obj.put("fixedCharge", e.fixedCharge)
        obj.put("bill", e.bill)
        obj.put("serialNumber", e.serialNumber)
        obj.put("meterYear", e.meterYear)
        arr.put(obj)
    }
    val prevValid = prefs.getString("history", "") ?: ""
    val editor = prefs.edit()
    if (prevValid.isNotBlank() && prevValid.trimStart().startsWith("[")) {
        editor.putString("history_backup", prevValid)
    }
    editor.putString("history", arr.toString()).commit()
}

private fun loadHistory(prefs: android.content.SharedPreferences): List<ReadingEntry> {
    val raw = prefs.getString("history", "") ?: ""
    if (raw.isBlank()) return emptyList()
    if (raw.trimStart().startsWith("[")) {
        val parsed = parseHistoryJson(raw)
        if (parsed != null) return parsed
        val backup = prefs.getString("history_backup", "") ?: ""
        return parseHistoryJson(backup) ?: emptyList()
    }
    return raw.lines().mapNotNull { line ->
        val parts = line.split("\t")
        if (parts.size != 3) null
        else {
            val r = parts[1].toDoubleOrNull() ?: return@mapNotNull null
            val u = parts[2].toDoubleOrNull() ?: return@mapNotNull null
            ReadingEntry(parts[0], r, u)
        }
    }
}

private fun parseHistoryJson(raw: String): List<ReadingEntry>? {
    if (raw.isBlank() || !raw.trimStart().startsWith("[")) return null
    return runCatching {
        val arr = JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                add(
                    ReadingEntry(
                        timestamp = obj.optString("timestamp", ""),
                        reading = obj.optDouble("reading", 0.0),
                        units = obj.optDouble("units", 0.0),
                        rate = obj.optDouble("rate", 0.0),
                        fixedCharge = obj.optDouble("fixedCharge", 0.0),
                        bill = obj.optDouble("bill", 0.0),
                        serialNumber = obj.optString("serialNumber", ""),
                        meterYear = obj.optString("meterYear", "")
                    )
                )
            }
        }
    }.getOrNull()
}
