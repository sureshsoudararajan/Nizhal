package com.nizhal.gallery.feature.deviceinfo

import android.app.ActivityManager
import android.app.usage.StorageStatsManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.hardware.Sensor
import android.hardware.SensorManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.display.DisplayManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.Debug
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.util.DisplayMetrics
import android.view.Display
import android.view.WindowManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nizhal.gallery.core.common.IoDispatcher
import com.nizhal.gallery.core.common.formatFileSize
import com.nizhal.gallery.core.common.formatTimestamp
import com.nizhal.gallery.core.ui.R as UiR
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class InfoEntry(val label: String, val value: String, val monospace: Boolean = false)

data class DiagnosticCategory(val id: String, val title: String, val entries: List<InfoEntry>)

data class DeviceInfoUiState(val isLoading: Boolean = true, val categories: List<DiagnosticCategory> = emptyList())

@HiltViewModel
class DeviceInfoViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher
) : ViewModel() {

    private val _uiState = MutableStateFlow(DeviceInfoUiState())
    val uiState: StateFlow<DeviceInfoUiState> = _uiState.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _uiState.value = DeviceInfoUiState(isLoading = true)
            val categories = withContext(ioDispatcher) { collectAllDiagnostics() }
            _uiState.value = DeviceInfoUiState(isLoading = false, categories = categories)
        }
    }

    fun buildFullReportText(): String {
        return buildString {
            appendLine(context.getString(UiR.string.device_diagnostic_report_header))
            _uiState.value.categories.forEach { cat ->
                appendLine()
                appendLine("[${cat.title}]")
                cat.entries.forEach { entry ->
                    appendLine("${entry.label}: ${entry.value}")
                }
            }
        }
    }

    private fun collectAllDiagnostics(): List<DiagnosticCategory> {
        return listOf(
            collectDeviceOverview(),
            collectAndroidInfo(),
            collectProcessorInfo(),
            collectMemoryInfo(),
            collectStorageInfo(),
            collectDisplayInfo(),
            collectBatteryInfo(),
            collectNetworkInfo(),
            collectSensorsInfo(),
            collectCameraInfo(),
            collectGraphicsInfo(),
            collectAppInfo()
        )
    }

    private fun collectDeviceOverview(): DiagnosticCategory {
        val isTablet = (context.resources.configuration.screenLayout and Configuration.SCREENLAYOUT_SIZE_MASK) >=
            Configuration.SCREENLAYOUT_SIZE_LARGE
        val deviceType = if (isTablet) "Tablet / Large Screen" else "Phone / Handheld"
        return DiagnosticCategory(
            id = "overview",
            title = context.getString(UiR.string.device_overview),
            entries = listOf(
                InfoEntry("Manufacturer", Build.MANUFACTURER),
                InfoEntry("Brand", Build.BRAND),
                InfoEntry("Model", Build.MODEL),
                InfoEntry("Device Codename", Build.DEVICE, monospace = true),
                InfoEntry("Product", Build.PRODUCT, monospace = true),
                InfoEntry("Hardware", Build.HARDWARE, monospace = true),
                InfoEntry("Board", Build.BOARD, monospace = true),
                InfoEntry("Device Type", deviceType)
            )
        )
    }

    private fun collectAndroidInfo(): DiagnosticCategory {
        val kernel = System.getProperty("os.version") ?: "Unavailable"
        val arch = System.getProperty("os.arch") ?: "Unavailable"
        val entries = buildList {
            add(InfoEntry("Android Version", Build.VERSION.RELEASE))
            add(InfoEntry("API Level", Build.VERSION.SDK_INT.toString(), monospace = true))
            if (Build.VERSION.CODENAME.isNotBlank()) {
                add(InfoEntry("Release Codename", Build.VERSION.CODENAME, monospace = true))
            }
            add(InfoEntry("Security Patch", Build.VERSION.SECURITY_PATCH, monospace = true))
            add(InfoEntry("Build ID", Build.ID, monospace = true))
            add(InfoEntry("Fingerprint", Build.FINGERPRINT, monospace = true))
            add(InfoEntry("Bootloader", Build.BOOTLOADER, monospace = true))
            add(InfoEntry("Kernel Version", kernel, monospace = true))
            add(InfoEntry("OS Architecture", arch, monospace = true))
            add(InfoEntry("Supported ABIs", Build.SUPPORTED_ABIS.joinToString(", "), monospace = true))
            add(InfoEntry("Target SDK", context.applicationInfo.targetSdkVersion.toString(), monospace = true))
        }
        return DiagnosticCategory("android", context.getString(UiR.string.android_info), entries)
    }

    private fun collectProcessorInfo(): DiagnosticCategory {
        val cores = Runtime.getRuntime().availableProcessors()
        val cpuHardware = readCpuHardwareHint()
        val entries = buildList {
            add(InfoEntry("Primary ABI", Build.SUPPORTED_ABIS.firstOrNull() ?: "Unknown", monospace = true))
            add(InfoEntry("Supported 64-bit ABIs", Build.SUPPORTED_64_BIT_ABIS.joinToString(", ").ifBlank { "None" }, monospace = true))
            add(InfoEntry("Supported 32-bit ABIs", Build.SUPPORTED_32_BIT_ABIS.joinToString(", ").ifBlank { "None" }, monospace = true))
            add(InfoEntry("Processor Cores", cores.toString()))
            add(InfoEntry("Hardware Identifier", Build.HARDWARE, monospace = true))
            if (cpuHardware != null) {
                add(InfoEntry("Processor Info", cpuHardware))
            }
        }
        return DiagnosticCategory("processor", context.getString(UiR.string.processor_info), entries)
    }

    private fun readCpuHardwareHint(): String? = runCatching {
        val lines = File("/proc/cpuinfo").takeIf { it.canRead() }?.readLines() ?: return null
        val hw = lines.firstOrNull { it.startsWith("Hardware", ignoreCase = true) }
            ?.substringAfter(":")?.trim()
        val features = lines.firstOrNull { it.startsWith("Features", ignoreCase = true) }
            ?.substringAfter(":")?.trim()?.take(80)
        listOfNotNull(hw?.takeIf { it.isNotBlank() }, features?.takeIf { it.isNotBlank() }?.let { "Features: $it" })
            .joinToString(" • ")
            .takeIf { it.isNotBlank() }
    }.getOrNull()

    private fun collectMemoryInfo(): DiagnosticCategory {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)

        val totalRam = memInfo.totalMem
        val availRam = memInfo.availMem
        val usedRam = (totalRam - availRam).coerceAtLeast(0L)

        val rt = Runtime.getRuntime()
        val javaMax = rt.maxMemory()
        val javaAllocated = rt.totalMemory() - rt.freeMemory()
        val nativeAllocated = Debug.getNativeHeapAllocatedSize()

        return DiagnosticCategory(
            id = "memory",
            title = context.getString(UiR.string.memory_info),
            entries = listOf(
                InfoEntry("Device Total RAM", totalRam.formatFileSize()),
                InfoEntry("Device Available RAM", availRam.formatFileSize()),
                InfoEntry("Device Used RAM (Estimate)", usedRam.formatFileSize()),
                InfoEntry("Low Memory Status", if (memInfo.lowMemory) "Low" else "Normal"),
                InfoEntry("App Java Heap Used", javaAllocated.formatFileSize()),
                InfoEntry("App Java Heap Max", javaMax.formatFileSize()),
                InfoEntry("App Native Heap", nativeAllocated.formatFileSize())
            )
        )
    }

    private fun collectStorageInfo(): DiagnosticCategory {
        val dataStat = StatFs(Environment.getDataDirectory().path)
        val totalInternal = dataStat.totalBytes
        val availInternal = dataStat.availableBytes
        val usedInternal = (totalInternal - availInternal).coerceAtLeast(0L)

        val cacheBytes = context.cacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        val filesBytes = context.filesDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }

        val entries = buildList {
            add(InfoEntry("Internal Total", totalInternal.formatFileSize()))
            add(InfoEntry("Internal Available", availInternal.formatFileSize()))
            add(InfoEntry("Internal Used (Estimate)", usedInternal.formatFileSize()))
            add(InfoEntry("External Storage State", Environment.getExternalStorageState()))
            add(InfoEntry("Removable Primary Storage", if (Environment.isExternalStorageRemovable()) "Yes" else "No"))
            add(InfoEntry("App Cache Size", cacheBytes.formatFileSize()))
            add(InfoEntry("App Internal Data Size", filesBytes.formatFileSize()))

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                runCatching {
                    val ssm = context.getSystemService(Context.STORAGE_STATS_SERVICE) as StorageStatsManager
                    val stats = ssm.queryStatsForPackage(
                        StorageManager.UUID_DEFAULT,
                        context.packageName,
                        android.os.Process.myUserHandle()
                    )
                    add(InfoEntry("App Package Size", stats.appBytes.formatFileSize()))
                    add(InfoEntry("App System Data Size", stats.dataBytes.formatFileSize()))
                }
            }
        }
        return DiagnosticCategory("storage", context.getString(UiR.string.storage_info), entries)
    }

    @Suppress("DEPRECATION")
    private fun collectDisplayInfo(): DiagnosticCategory {
        val dm = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        val display = dm.getDisplay(Display.DEFAULT_DISPLAY)
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

        val metrics = DisplayMetrics()
        display?.getRealMetrics(metrics)
        val widthPx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            wm.currentWindowMetrics.bounds.width()
        } else {
            metrics.widthPixels
        }
        val heightPx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            wm.currentWindowMetrics.bounds.height()
        } else {
            metrics.heightPixels
        }

        val refreshRate = display?.refreshRate ?: 60f
        val supportedRates = display?.supportedModes
            ?.map { String.format(Locale.US, "%.0f Hz", it.refreshRate) }
            ?.distinct()
            ?.joinToString(", ") ?: "—"
        val hdrTypes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val caps = display?.hdrCapabilities?.supportedHdrTypes ?: intArrayOf()
            if (caps.isEmpty()) "Not supported" else caps.joinToString(", ") { hdrTypeName(it) }
        } else {
            "Unavailable"
        }

        val wideColor = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (display?.isWideColorGamut == true) "Supported" else "Not reported"
        } else {
            "Unavailable"
        }

        val orientation = when (context.resources.configuration.orientation) {
            Configuration.ORIENTATION_LANDSCAPE -> "Landscape"
            Configuration.ORIENTATION_PORTRAIT -> "Portrait"
            else -> "Undefined"
        }

        val widthInches = if (metrics.xdpi > 0) widthPx / metrics.xdpi else 0f
        val heightInches = if (metrics.ydpi > 0) heightPx / metrics.ydpi else 0f
        val diagInches = kotlin.math.sqrt((widthInches * widthInches + heightInches * heightInches).toDouble())

        return DiagnosticCategory(
            id = "display",
            title = context.getString(UiR.string.display_info),
            entries = listOf(
                InfoEntry("Resolution", "$widthPx × $heightPx px", monospace = true),
                InfoEntry("Density Scale", String.format(Locale.US, "%.2fx", metrics.density)),
                InfoEntry("Density DPI", "${metrics.densityDpi} dpi"),
                InfoEntry("Refresh Rate", String.format(Locale.US, "%.1f Hz", refreshRate)),
                InfoEntry("Supported Refresh Rates", supportedRates),
                InfoEntry("Screen Size (Approx.)", String.format(Locale.US, "%.1f in", diagInches)),
                InfoEntry("Orientation", orientation),
                InfoEntry("HDR Capabilities", hdrTypes),
                InfoEntry("Wide Color Gamut", wideColor)
            )
        )
    }

    private fun hdrTypeName(type: Int): String = when (type) {
        Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION -> "Dolby Vision"
        Display.HdrCapabilities.HDR_TYPE_HDR10 -> "HDR10"
        Display.HdrCapabilities.HDR_TYPE_HLG -> "HLG"
        Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS -> "HDR10+"
        else -> "HDR ($type)"
    }

    private fun collectBatteryInfo(): DiagnosticCategory {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val pct = if (level >= 0 && scale > 0) (level * 100) / scale else -1

        val status = when (intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1)) {
            BatteryManager.BATTERY_STATUS_CHARGING -> "Charging"
            BatteryManager.BATTERY_STATUS_FULL -> "Full"
            BatteryManager.BATTERY_STATUS_DISCHARGING -> "Discharging"
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "Not Charging"
            else -> "Unknown"
        }
        val plugged = when (intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)) {
            BatteryManager.BATTERY_PLUGGED_AC -> "AC Adapter"
            BatteryManager.BATTERY_PLUGGED_USB -> "USB"
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Wireless"
            else -> "On Battery"
        }
        val health = when (intent?.getIntExtra(BatteryManager.EXTRA_HEALTH, -1)) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "Good"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Overheat"
            BatteryManager.BATTERY_HEALTH_DEAD -> "Dead"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Over Voltage"
            BatteryManager.BATTERY_HEALTH_COLD -> "Cold"
            else -> "Unknown"
        }
        val tempTenths = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE) ?: Int.MIN_VALUE
        val tech = intent?.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY).orEmpty().ifBlank { "Unavailable" }

        val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val chargeUah = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)

        val entries = buildList {
            if (pct >= 0) add(InfoEntry("Battery Level", "$pct%"))
            add(InfoEntry("Charging Status", status))
            add(InfoEntry("Power Source", plugged))
            add(InfoEntry("Health", health))
            if (tempTenths != Int.MIN_VALUE) {
                add(InfoEntry("Temperature", String.format(Locale.US, "%.1f °C", tempTenths / 10f)))
            }
            add(InfoEntry("Technology", tech))
            if (chargeUah > 0) {
                add(InfoEntry("Remaining Charge Counter", "${chargeUah / 1000} mAh"))
            }
        }
        return DiagnosticCategory("battery", context.getString(UiR.string.battery_info), entries)
    }

    private fun collectNetworkInfo(): DiagnosticCategory {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val activeNetwork = cm.activeNetwork
        val caps = activeNetwork?.let { cm.getNetworkCapabilities(it) }

        val hasWifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        val hasCellular = caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
        val hasEthernet = caps?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true
        val hasVpn = caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
        val transport = buildList {
            if (hasWifi) add("Wi-Fi")
            if (hasCellular) add("Cellular")
            if (hasEthernet) add("Ethernet")
            if (hasVpn) add("VPN")
        }.joinToString(", ").ifBlank { "Offline / Disconnected" }

        val metered = if (caps != null) {
            if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)) "Unmetered" else "Metered"
        } else {
            "—"
        }

        return DiagnosticCategory(
            id = "network",
            title = context.getString(UiR.string.network_info),
            entries = listOf(
                InfoEntry("Wi-Fi State", if (hasWifi) "Connected" else "Not active"),
                InfoEntry("Active Transport", transport),
                InfoEntry("Cellular Transport", if (hasCellular) "Active" else "Not active"),
                InfoEntry("Connection Metering", metered),
                InfoEntry("VPN Active", if (hasVpn) "Yes" else "No")
            )
        )
    }

    private fun collectSensorsInfo(): DiagnosticCategory {
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val sensors = sm.getSensorList(Sensor.TYPE_ALL)
        val entries = sensors.map { s ->
            val reporting = when (s.reportingMode) {
                Sensor.REPORTING_MODE_CONTINUOUS -> "Continuous"
                Sensor.REPORTING_MODE_ON_CHANGE -> "On-change"
                Sensor.REPORTING_MODE_ONE_SHOT -> "One-shot"
                else -> "Special"
            }
            InfoEntry(
                label = s.name,
                value = "${s.vendor} • v${s.version} • $reporting",
                monospace = false
            )
        }
        return DiagnosticCategory(
            "sensors",
            context.getString(UiR.string.device_info_hardware_sensors_count, sensors.size),
            entries
        )
    }

    private fun collectCameraInfo(): DiagnosticCategory {
        val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val entries = mutableListOf<InfoEntry>()
        runCatching {
            val ids = cm.cameraIdList
            entries.add(InfoEntry("Total Camera Devices", ids.size.toString()))
            ids.forEach { camId ->
                val chars = cm.getCameraCharacteristics(camId)
                val facing = when (chars.get(CameraCharacteristics.LENS_FACING)) {
                    CameraCharacteristics.LENS_FACING_FRONT -> "Front"
                    CameraCharacteristics.LENS_FACING_BACK -> "Rear"
                    CameraCharacteristics.LENS_FACING_EXTERNAL -> "External"
                    else -> "Unknown"
                }
                val hwLevel = when (chars.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)) {
                    CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
                    CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
                    CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
                    CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "LEGACY"
                    else -> "EXTERNAL"
                }
                val flash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                val maxPhoto = map?.getOutputSizes(android.graphics.ImageFormat.JPEG)
                    ?.maxByOrNull { it.width * it.height }
                    ?.let { "${it.width}×${it.height}" } ?: "—"
                val maxVideo = map?.getOutputSizes(android.media.MediaRecorder::class.java)
                    ?.maxByOrNull { it.width * it.height }
                    ?.let { "${it.width}×${it.height}" } ?: "—"
                entries.add(
                    InfoEntry(
                        label = "Camera $camId ($facing)",
                        value = "HW: $hwLevel • Flash: ${if (flash) "Yes" else "No"} • Max Photo: $maxPhoto • Max Video: $maxVideo",
                        monospace = true
                    )
                )
            }
        }
        return DiagnosticCategory("camera", context.getString(UiR.string.camera_info), entries)
    }

    private fun collectGraphicsInfo(): DiagnosticCategory {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val glEsVersion = am.deviceConfigurationInfo.glEsVersion
        val pm = context.packageManager
        val hasVulkan = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            pm.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL)
        } else {
            false
        }
        val vulkanVersion = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && hasVulkan) {
            pm.systemAvailableFeatures
                .firstOrNull { it.name == PackageManager.FEATURE_VULKAN_HARDWARE_VERSION }
                ?.version
                ?.let { v -> "${(v shr 22)}.${(v shr 12) and 0x3FF}.${v and 0xFFF}" } ?: "Supported"
        } else {
            "Not detected"
        }

        return DiagnosticCategory(
            id = "graphics",
            title = context.getString(UiR.string.graphics_info),
            entries = listOf(
                InfoEntry("OpenGL ES Version", glEsVersion, monospace = true),
                InfoEntry("Vulkan Support", if (hasVulkan) "Supported ($vulkanVersion)" else "Not reported"),
                InfoEntry("Hardware Rendering", "Hardware Accelerated Canvas & Compose Skia")
            )
        )
    }

    private fun collectAppInfo(): DiagnosticCategory {
        val pkg = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(0L)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0)
            }
        }.getOrNull()

        val versionName = pkg?.versionName ?: "1.0.0"
        val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pkg?.longVersionCode ?: 1L
        } else {
            @Suppress("DEPRECATION")
            pkg?.versionCode?.toLong() ?: 1L
        }
        val installedAt = pkg?.firstInstallTime?.formatTimestamp(context) ?: "—"
        val updatedAt = pkg?.lastUpdateTime?.formatTimestamp(context) ?: "—"
        val rt = Runtime.getRuntime()
        val heapUsed = (rt.totalMemory() - rt.freeMemory()).formatFileSize()
        val cacheUsed = context.cacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }.formatFileSize()

        return DiagnosticCategory(
            id = "app",
            title = context.getString(UiR.string.app_info),
            entries = listOf(
                InfoEntry("Version", "$versionName ($versionCode)"),
                InfoEntry("Package Name", context.packageName, monospace = true),
                InfoEntry("Target SDK", context.applicationInfo.targetSdkVersion.toString(), monospace = true),
                InfoEntry("Min SDK", context.applicationInfo.minSdkVersion.toString(), monospace = true),
                InfoEntry("First Installed", installedAt),
                InfoEntry("Last Updated", updatedAt),
                InfoEntry("Process Heap Usage", heapUsed),
                InfoEntry("App Cache Usage", cacheUsed)
            )
        )
    }
}
