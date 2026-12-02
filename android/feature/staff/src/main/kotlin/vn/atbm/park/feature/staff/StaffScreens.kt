package vn.atbm.park.feature.staff

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import kotlinx.serialization.Serializable
import vn.atbm.park.core.designsystem.component.ErrorBanner
import vn.atbm.park.core.designsystem.component.ParkScaffold
import vn.atbm.park.core.designsystem.component.ParkTextField
import vn.atbm.park.core.designsystem.component.PrimaryButton
import vn.atbm.park.core.designsystem.component.SectionCard
import vn.atbm.park.core.designsystem.theme.ParkColors
import vn.atbm.park.core.model.Ride
import vn.atbm.park.core.model.ScanAction
import vn.atbm.park.core.model.ScanResult

@Serializable data object ScannerDestination
@Serializable data object QueueControlDestination

@Composable
private fun RidePicker(rides: List<Ride>, selected: Long?, onSelect: (Long) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(rides, key = { it.id }) { ride ->
            FilterChip(selected = ride.id == selected, onClick = { onSelect(ride.id) }, label = { Text(ride.name) })
        }
    }
}

@Composable
internal fun ScannerRoute(onBack: () -> Unit) {
    val vm: ScannerViewModel = hiltViewModel()
    val s by vm.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var hasCamera by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hasCamera = it }
    LaunchedEffect(Unit) { if (!hasCamera) permission.launch(Manifest.permission.CAMERA) }

    ParkScaffold("Quét QR", onBack = onBack) { padding ->
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                ScanAction.entries.forEachIndexed { i, action ->
                    SegmentedButton(
                        selected = s.action == action,
                        onClick = { vm.selectAction(action) },
                        shape = SegmentedButtonDefaults.itemShape(i, ScanAction.entries.size),
                    ) { Text(action.label) }
                }
            }
            if (s.needsRide) {
                Text("Trò chơi đang trực:", style = MaterialTheme.typography.titleSmall)
                RidePicker(s.rides, s.selectedRideId, vm::selectRide)
            }
            val result = s.result
            if (result != null) {
                ScanResultCard(result)
                PrimaryButton("Quét tiếp", vm::scanNext)
            } else if (s.ready) {
                if (hasCamera && s.isScanning) {
                    QrCameraPreview(vm::onScanned, Modifier.fillMaxWidth().aspectRatio(1f).clip(MaterialTheme.shapes.large))
                } else if (!hasCamera) {
                    Text("Chưa có quyền camera — có thể dán mã QR bên dưới để kiểm tra.")
                }
                ParkTextField(s.manualToken, vm::updateManual, "Hoặc dán mã QR (PK1....)", singleLine = false)
                OutlinedButton(onClick = vm::submitManual, enabled = s.manualToken.isNotBlank() && !s.isSubmitting) {
                    Text("Kiểm tra mã")
                }
            } else {
                Text("Chọn trò chơi để bắt đầu quét", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            ErrorBanner(s.error)
            if (s.error != null) OutlinedButton(onClick = vm::scanNext) { Text("Quét lại") }
        }
    }
}

@Composable
internal fun ScanResultCard(result: ScanResult, modifier: Modifier = Modifier) {
    val color = if (result.accepted) ParkColors.success else MaterialTheme.colorScheme.error
    SectionCard(modifier, containerColor = color.copy(alpha = 0.12f)) {
        Icon(if (result.accepted) Icons.Filled.CheckCircle else Icons.Filled.Cancel, null, tint = color,
            modifier = Modifier.padding(bottom = 4.dp))
        Text(if (result.accepted) "HỢP LỆ" else "TỪ CHỐI (${result.code})",
            style = MaterialTheme.typography.headlineMedium, color = color)
        Text(result.message, style = MaterialTheme.typography.titleMedium)
        result.holderName?.let { Text("Khách: $it") }
        result.detail.forEach { (k, v) -> Text("$k: $v", style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
internal fun QueueControlRoute(onBack: () -> Unit) {
    val vm: QueueControlViewModel = hiltViewModel()
    val s by vm.uiState.collectAsStateWithLifecycle()
    ParkScaffold("Điều phối hàng chờ", onBack = onBack) { padding ->
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            RidePicker(s.rides, s.selectedRideId, vm::select)
            s.summary?.let { sum ->
                SectionCard {
                    Text("Đang chờ: ${sum.waiting}", style = MaterialTheme.typography.headlineMedium)
                    Text("Đã gọi (chưa vào): ${sum.called} • Ước tính ~${sum.estimatedWaitMinutes} phút")
                }
                PrimaryButton("Gọi lượt tiếp theo", vm::callNext, loading = s.isBusy)
                OutlinedButton(onClick = vm::refresh) { Text("Làm mới") }
            }
            if (s.lastCalled.isNotEmpty()) {
                Text("Vừa gọi ${s.lastCalled.size} khách:", style = MaterialTheme.typography.titleMedium)
                s.lastCalled.forEach { Text("• Lượt #${it.id}") }
            }
            ErrorBanner(s.error)
        }
    }
}

fun NavGraphBuilder.staffGraph(navController: NavController) {
    composable<ScannerDestination> { ScannerRoute(onBack = navController::popBackStack) }
    composable<QueueControlDestination> { QueueControlRoute(onBack = navController::popBackStack) }
}
