package vn.atbm.park.feature.auth

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import vn.atbm.park.core.data.ServerConnectionRepository
import vn.atbm.park.core.designsystem.component.ErrorBanner
import vn.atbm.park.core.designsystem.component.ParkTextField
import vn.atbm.park.core.designsystem.component.PrimaryButton
import vn.atbm.park.core.designsystem.component.QrCameraPreview
import vn.atbm.park.core.designsystem.component.decodeQrFromImageUri
import javax.inject.Inject

enum class ServerConnectMode(val label: String) {
    SCAN("Quét mã QR"),
    MANUAL("Nhập thủ công"),
}

data class ServerConnectUiState(
    val mode: ServerConnectMode = ServerConnectMode.SCAN,
    val manualInput: String = "",
    val isTesting: Boolean = false,
    val error: String? = null,
    val scannerPaused: Boolean = false,
)

@HiltViewModel
class ServerConnectViewModel @Inject constructor(
    private val repo: ServerConnectionRepository,
) : ViewModel() {

    val currentUrl: StateFlow<String> = repo.currentUrl
    val defaultUrl: String get() = repo.defaultUrl
    val pinnedCaShort: String get() = repo.pinnedCaFingerprint.take(16)

    private val _uiState = MutableStateFlow(ServerConnectUiState())
    val uiState: StateFlow<ServerConnectUiState> = _uiState.asStateFlow()

    private var lastHandledRaw: String? = null

    fun selectMode(mode: ServerConnectMode) {
        lastHandledRaw = null
        _uiState.update { it.copy(mode = mode, error = null, scannerPaused = false) }
    }

    fun onManualInputChange(value: String) {
        _uiState.update { it.copy(manualInput = value.take(256), error = null) }
    }

    fun resumeScanner() {
        lastHandledRaw = null
        _uiState.update { it.copy(scannerPaused = false, error = null) }
    }

    fun showError(message: String) {
        _uiState.update { it.copy(isTesting = false, error = message) }
    }

    fun onQrFromImage(raw: String, onSuccess: (String) -> Unit) {
        lastHandledRaw = null
        _uiState.update { it.copy(scannerPaused = false, error = null) }
        onQrScanned(raw, onSuccess)
    }

    fun onQrScanned(raw: String, onSuccess: (String) -> Unit) {
        val trimmed = raw.trim()
        val s = _uiState.value
        if (s.isTesting || s.scannerPaused || trimmed.isEmpty() || trimmed == lastHandledRaw) return
        lastHandledRaw = trimmed
        _uiState.update { it.copy(isTesting = true, scannerPaused = true, error = null) }
        viewModelScope.launch {
            repo.connect(trimmed).fold(
                onSuccess = { url ->
                    _uiState.update { it.copy(isTesting = false, scannerPaused = false, error = null) }
                    onSuccess(url)
                },
                onFailure = { e ->
                    _uiState.update {
                        it.copy(
                            isTesting = false,
                            scannerPaused = true,
                            error = e.message ?: "Không kết nối được máy chủ.",
                        )
                    }
                },
            )
        }
    }

    fun connectManual(onSuccess: (String) -> Unit) {
        val input = _uiState.value.manualInput.trim()
        if (input.isEmpty() || _uiState.value.isTesting) return
        _uiState.update { it.copy(isTesting = true, error = null) }
        viewModelScope.launch {
            repo.connect(input).fold(
                onSuccess = { url ->
                    _uiState.update { it.copy(isTesting = false, error = null, manualInput = "") }
                    onSuccess(url)
                },
                onFailure = { e ->
                    _uiState.update {
                        it.copy(
                            isTesting = false,
                            error = e.message ?: "Không kết nối được máy chủ.",
                        )
                    }
                },
            )
        }
    }

    fun resetToDefault(onSuccess: (String) -> Unit) {
        if (_uiState.value.isTesting) return
        viewModelScope.launch {
            val url = repo.resetToDefault().getOrDefault(repo.defaultUrl)
            _uiState.update { it.copy(error = null, manualInput = "", scannerPaused = false) }
            onSuccess(url)
        }
    }

    fun resetDialogState() {
        lastHandledRaw = null
        _uiState.value = ServerConnectUiState()
    }
}

/** Rút gọn URL hiển thị trên badge (vd. `https://192.168.1.45/` -> `192.168.1.45`). */
fun formatServerHost(baseUrl: String): String =
    baseUrl.removePrefix("https://").removePrefix("http://").trimEnd('/')

/**
 * Hộp thoại quét mã QR / nhập tay để đổi địa chỉ máy chủ tại runtime.
 * Dùng chung ở màn Đăng nhập, Mất kết nối (`SessionUnavailable`) và Tài khoản.
 */
@Composable
fun ServerConnectDialog(
    onDismiss: () -> Unit,
    onConnected: (String) -> Unit,
    viewModel: ServerConnectViewModel = hiltViewModel(),
) {
    val s by viewModel.uiState.collectAsStateWithLifecycle()
    val currentUrl by viewModel.currentUrl.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var hasCamera by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> hasCamera = granted }

    val imagePickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            decodeQrFromImageUri(context, uri) { result ->
                result.fold(
                    onSuccess = { raw -> viewModel.onQrFromImage(raw, onConnected) },
                    onFailure = { e ->
                        viewModel.showError(e.message ?: "Không tìm thấy mã QR trong ảnh đã chọn.")
                    },
                )
            }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.resetDialogState()
    }
    LaunchedEffect(s.mode) {
        if (s.mode == ServerConnectMode.SCAN && !hasCamera) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    Dialog(
        onDismissRequest = { if (!s.isTesting) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 24.dp),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            tonalElevation = 4.dp,
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            Icons.Filled.QrCodeScanner,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text("Kết nối máy chủ", style = MaterialTheme.typography.titleLarge)
                    }
                    IconButton(onClick = onDismiss, enabled = !s.isTesting) {
                        Icon(Icons.Filled.Close, contentDescription = "Đóng")
                    }
                }

                // Hiển thị máy chủ đang dùng và mã CA rút gọn
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                Icons.Filled.Dns,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                "Đang dùng: ${formatServerHost(currentUrl)}",
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            "CA ghim: ${viewModel.pinnedCaShort}… (chỉ tin HTTPS TLS 1.2/1.3)",
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    ServerConnectMode.entries.forEachIndexed { idx, mode ->
                        SegmentedButton(
                            selected = s.mode == mode,
                            onClick = { viewModel.selectMode(mode) },
                            enabled = !s.isTesting,
                            shape = SegmentedButtonDefaults.itemShape(idx, ServerConnectMode.entries.size),
                        ) {
                            Text(mode.label)
                        }
                    }
                }

                if (s.mode == ServerConnectMode.SCAN) {
                    if (s.isTesting) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = 28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CircularProgressIndicator()
                            Text(
                                "Đang xác thực chứng chỉ TLS & kết nối máy chủ…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else if (hasCamera && !s.scannerPaused) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .clip(MaterialTheme.shapes.large),
                        ) {
                            QrCameraPreview(
                                onQr = { raw -> viewModel.onQrScanned(raw, onConnected) },
                                modifier = Modifier.fillMaxSize(),
                            )
                            Canvas(Modifier.fillMaxSize().padding(28.dp)) {
                                val arm = 32.dp.toPx()
                                val stroke = 4.dp.toPx()
                                val w = size.width
                                val h = size.height
                                val c = Color.White
                                drawLine(c, Offset(0f, arm), Offset(0f, 0f), stroke, StrokeCap.Round)
                                drawLine(c, Offset(0f, 0f), Offset(arm, 0f), stroke, StrokeCap.Round)
                                drawLine(c, Offset(w - arm, 0f), Offset(w, 0f), stroke, StrokeCap.Round)
                                drawLine(c, Offset(w, 0f), Offset(w, arm), stroke, StrokeCap.Round)
                                drawLine(c, Offset(0f, h - arm), Offset(0f, h), stroke, StrokeCap.Round)
                                drawLine(c, Offset(0f, h), Offset(arm, h), stroke, StrokeCap.Round)
                                drawLine(c, Offset(w - arm, h), Offset(w, h), stroke, StrokeCap.Round)
                                drawLine(c, Offset(w, h - arm), Offset(w, h), stroke, StrokeCap.Round)
                            }
                            Surface(
                                color = Color(0xCC0F172A),
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp),
                            ) {
                                Text(
                                    "Quét mã QR trên màn hình máy chủ",
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                )
                            }
                        }
                    } else if (!hasCamera) {
                        Column(
                            Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                "Cần quyền Camera để quét mã QR máy chủ. Bạn cũng có thể chuyển sang mục Nhập thủ công.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            OutlinedButton(
                                onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            ) {
                                Icon(Icons.Filled.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Cấp quyền Camera")
                            }
                        }
                    } else {
                        // scannerPaused sau khi quét lỗi -> cho phép bấm quét lại
                        PrimaryButton(
                            text = "Quét lại mã QR",
                            onClick = viewModel::resumeScanner,
                            leadingIcon = Icons.Filled.QrCodeScanner,
                        )
                    }

                    if (!s.isTesting) {
                        OutlinedButton(
                            onClick = {
                                imagePickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                )
                            },
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("server_pick_qr_image"),
                        ) {
                            Icon(
                                Icons.Filled.PhotoLibrary,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Chọn ảnh QR từ thư viện")
                        }
                    }
                } else {
                    Text(
                        "Nhập IP LAN của máy chủ (vd. 192.168.1.20 hoặc https://192.168.1.20:8443/).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    ParkTextField(
                        value = s.manualInput,
                        onValueChange = viewModel::onManualInputChange,
                        label = "Địa chỉ máy chủ (vd. 192.168.1.20)",
                        keyboardType = KeyboardType.Uri,
                        leadingIcon = Icons.Filled.Link,
                        modifier = Modifier.testTag("server_manual_input"),
                    )
                    PrimaryButton(
                        text = "Kiểm tra & Kết nối",
                        onClick = { viewModel.connectManual(onConnected) },
                        enabled = s.manualInput.isNotBlank(),
                        loading = s.isTesting,
                        modifier = Modifier.testTag("server_manual_submit"),
                    )
                }

                ErrorBanner(s.error)

                if (currentUrl != viewModel.defaultUrl) {
                    TextButton(
                        onClick = { viewModel.resetToDefault(onConnected) },
                        enabled = !s.isTesting,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Filled.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Khôi phục mặc định (${formatServerHost(viewModel.defaultUrl)})")
                    }
                }
            }
        }
    }
}

/** Thanh nút gọn hiện máy chủ hiện tại + mở hộp thoại Quét QR máy chủ. */
@Composable
fun ServerStatusPill(
    currentUrl: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.fillMaxWidth().testTag("server_connect_pill"),
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    Icons.Filled.Dns,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Column {
                    Text(
                        "Máy chủ kết nối",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        formatServerHost(currentUrl),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
            ) {
                Row(
                    Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        Icons.Filled.QrCodeScanner,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        "Quét QR",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}
