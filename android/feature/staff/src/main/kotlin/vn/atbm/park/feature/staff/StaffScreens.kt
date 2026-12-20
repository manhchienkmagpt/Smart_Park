/* Lucian UX/UI Prompt #187 (Ticket check-in) & #478 (Corner viewfinder brackets)
 * MIT License (c) 2026 Seokwoooo · https://lucianlabs.dev/uxui-prompt/#187
 * Gate pass check-in card with animated rotated verification stamp & plain Vietnamese wording.
 */
package vn.atbm.park.feature.staff

import kotlinx.coroutines.launch
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import kotlinx.serialization.Serializable
import vn.atbm.park.core.designsystem.component.ChipTone
import vn.atbm.park.core.designsystem.component.ErrorBanner
import vn.atbm.park.core.designsystem.component.ParkScaffold
import vn.atbm.park.core.designsystem.component.ParkTextField
import vn.atbm.park.core.designsystem.component.PrimaryButton
import vn.atbm.park.core.designsystem.component.QrCameraPreview
import vn.atbm.park.core.designsystem.component.SectionCard
import vn.atbm.park.core.designsystem.component.StatMetricCard
import vn.atbm.park.core.designsystem.component.StatusChip
import vn.atbm.park.core.designsystem.component.resolveColors
import vn.atbm.park.core.model.Ride
import vn.atbm.park.core.model.ScanAction
import vn.atbm.park.core.model.ScanResult

@Serializable data object ScannerDestination
@Serializable data object QueueControlDestination

@Composable
private fun RidePicker(rides: List<Ride>, selected: Long?, onSelect: (Long) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(rides, key = { it.id }) { ride ->
            FilterChip(
                selected = ride.id == selected,
                onClick = { onSelect(ride.id) },
                label = { Text(ride.name) },
            )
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

    ParkScaffold(
        title = "Soát vé",
        subtitle = "Kiểm tra vé tại cổng & khu trò chơi",
        onBack = onBack,
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            val actions=ScanAction.entries.filter{it!=ScanAction.RIDE || vm.user?.role==vn.atbm.park.core.model.Role.ADMIN}
            if(vm.assigned==null)SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                actions.forEachIndexed { i, action ->
                    SegmentedButton(
                        selected = s.action == action,
                        onClick = { vm.selectAction(action) },
                        shape = SegmentedButtonDefaults.itemShape(i, actions.size),
                    ) { Text(action.label) }
                }
            }

            if (s.needsRide) {
                SectionCard {
                    Text("Trò chơi đang phụ trách", style = MaterialTheme.typography.titleSmall)
                    if(vm.assigned==null) RidePicker(s.rides, s.selectedRideId, vm::selectRide)
                    s.selectedRideId?.let { id ->
                        Text(s.rides.firstOrNull{it.id==id}?.name.orEmpty())
                        RideBoard(vm,id)
                    }
                }
            }

            val result = s.result
            if (result != null) {
                ScanResultCard(result)
                PrimaryButton(
                    text = "Quét khách tiếp theo",
                    onClick = vm::scanNext,
                    leadingIcon = Icons.Filled.QrCodeScanner,
                )
            } else if (s.ready) {
                if (hasCamera && s.isScanning) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .clip(MaterialTheme.shapes.large),
                    ) {
                        QrCameraPreview(vm::onScanned, Modifier.fillMaxSize())
                        Canvas(Modifier.fillMaxSize().padding(28.dp)) {
                            val arm = 36.dp.toPx()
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
                            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp),
                        ) {
                            Text(
                                "Hướng máy ảnh vào mã vé trên điện thoại của khách",
                                color = Color.White,
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            )
                        }
                    }
                } else if (!hasCamera) {
                    StatusChip("Chưa bật máy ảnh — bạn có thể nhập mã vé ở bên dưới", ChipTone.Warning)
                }

                SectionCard {
                    Text("Nhập mã vé thủ công", style = MaterialTheme.typography.titleSmall)
                    ParkTextField(
                        value = s.manualToken,
                        onValueChange = vm::updateManual,
                        label = "Dán mã vé khi không dùng máy ảnh",
                        singleLine = false,
                    )
                    OutlinedButton(
                        onClick = vm::submitManual,
                        enabled = s.manualToken.isNotBlank() && !s.isSubmitting,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text("Kiểm tra vé", fontWeight = FontWeight.SemiBold)
                    }
                }
            } else {
                SectionCard {
                    Text(
                        "Hãy chọn trò chơi đang phụ trách ở phía trên để bắt đầu soát vé.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            ErrorBanner(s.error)
            if (s.error != null) {
                OutlinedButton(
                    onClick = vm::scanNext,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text("Quét lại") }
            }
        }
    }
}

/**
 * Thẻ kết quả soát vé có hiệu ứng đóng dấu nghiêng (-13 độ) rơi từ scale 1.65 xuống 1.0 theo lò xo —
 * chuyển thể từ Lucian UX/UI Prompt #187 (.u187 .stamp).
 */
@Composable
internal fun ScanResultCard(result: ScanResult, modifier: Modifier = Modifier) {
    val tone = if (result.accepted) ChipTone.Success else ChipTone.Danger
    val palette = tone.resolveColors()

    val stampScale = remember(result) { Animatable(1.65f) }
    LaunchedEffect(result) {
        stampScale.animateTo(
            targetValue = 1f,
            animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium),
        )
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = palette.container,
        border = BorderStroke(2.dp, palette.border),
    ) {
        Box(Modifier.fillMaxWidth().padding(20.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(end = 84.dp),
                ) {
                    Icon(
                        if (result.accepted) Icons.Filled.CheckCircle else Icons.Filled.Cancel,
                        contentDescription = null,
                        tint = palette.content,
                        modifier = Modifier.size(36.dp),
                    )
                    Column {
                        Text(
                            if (result.accepted) "VÉ HỢP LỆ" else "VÉ KHÔNG HỢP LỆ",
                            style = MaterialTheme.typography.titleLarge,
                            color = palette.content,
                            fontWeight = FontWeight.ExtraBold,
                        )
                        Text(
                            result.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.content,
                        )
                    }
                }

                if (result.holderName != null || result.detail.isNotEmpty()) {
                    HorizontalDivider(color = palette.border.copy(alpha = 0.6f))
                    result.holderName?.let {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Filled.Person, null, tint = palette.content, modifier = Modifier.size(18.dp))
                            Text("Khách tham quan: $it", style = MaterialTheme.typography.titleSmall, color = palette.content)
                        }
                    }
                    result.detail["groups"]?.let { raw ->
                        val groups=org.json.JSONArray(raw)
                        repeat(groups.length()){index->
                            val group=groups.getJSONObject(index)
                            Text(group.getString("name")+" × "+group.getInt("count"),color=MaterialTheme.colorScheme.primary,style=MaterialTheme.typography.titleMedium)
                            if(!group.isNull("min_height_cm"))Text("Chiều cao ≥ "+group.getInt("min_height_cm")+" cm"+if(group.isNull("max_height_cm"))"" else " • ≤ "+group.getInt("max_height_cm")+" cm",color=MaterialTheme.colorScheme.error)
                        }
                    }
                    val labels=mapOf("party_size" to "Số khách","ride" to "Trò chơi","is_priority" to "Ưu tiên","ticket_id" to "Mã vé","visit_date" to "Ngày tham quan","queue_entry_id" to "Mã lượt","booking_id" to "Mã đặt lịch")
                    result.detail["min_height_cm"]?.takeUnless{it=="null"}?.let{Text("Yêu cầu chiều cao ≥ $it cm",color=MaterialTheme.colorScheme.error)}
                    result.detail.filterKeys{it in labels}.forEach { (k, v) ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(labels[k].orEmpty(), style = MaterialTheme.typography.bodySmall, color = palette.content.copy(alpha = 0.85f))
                            Text(when(v){"true"->"Có";"false"->"Không";else->v}, style = MaterialTheme.typography.labelMedium, color = palette.content)
                        }
                    }
                }
            }

            // Con dấu mộc đóng nghiêng (.u187 .stamp)
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .graphicsLayer {
                        rotationZ = -13f
                        scaleX = stampScale.value
                        scaleY = stampScale.value
                    }
                    .border(2.dp, palette.content, RoundedCornerShape(6.dp))
                    .padding(3.dp)
                    .border(1.dp, palette.content.copy(alpha = 0.7f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            ) {
                Text(
                    text = if (result.accepted) "MỜI QUA" else "TỪ CHỐI",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Black,
                    color = palette.content,
                )
            }
        }
    }
}

@Composable
internal fun QueueControlRoute(onBack: () -> Unit) {
    val vm: QueueControlViewModel = hiltViewModel()
    val s by vm.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { androidx.compose.material3.SnackbarHostState() }
    LaunchedEffect(s.message) {
        s.message?.let { msg ->
            snackbar.showSnackbar(
                vn.atbm.park.core.designsystem.component.LucianToastVisuals(
                    message = msg,
                    tone = if (s.isWarningMessage) ChipTone.Warning else ChipTone.Success,
                ),
            )
            vm.messageShown()
        }
    }
    ParkScaffold(
        title = "Điều phối hàng chờ",
        subtitle = "Mời khách trong danh sách chờ vào chơi",
        onBack = onBack,
        snackbarHostState = snackbar,
        actions = {
            IconButton(onClick = vm::refresh) { Icon(Icons.Filled.Refresh, "Làm mới") }
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            SectionCard {
                Text("Chọn trò chơi điều phối", style = MaterialTheme.typography.titleSmall)
                RidePicker(s.rides, s.selectedRideId, vm::select)
            }

            s.summary?.let { sum ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StatMetricCard(
                        label = "Đang chờ",
                        value = "${sum.waiting}",
                        subtitle = "Khách trong hàng",
                        icon = Icons.Filled.Groups,
                        tone = ChipTone.Info,
                        modifier = Modifier.weight(1f),
                    )
                    StatMetricCard(
                        label = "Đã gọi",
                        value = "${sum.called}",
                        subtitle = "Đang tiến vào cổng",
                        icon = Icons.Filled.Campaign,
                        tone = ChipTone.Success,
                        modifier = Modifier.weight(1f),
                    )
                }
                StatMetricCard(
                    label = "Thời gian chờ dự kiến",
                    value = "~${sum.estimatedWaitMinutes} phút",
                    subtitle = "Tự động ước tính theo số chỗ mỗi lượt",
                    icon = Icons.Filled.AccessTime,
                    tone = ChipTone.Warning,
                )
                PrimaryButton(
                    text = "Mời lượt khách tiếp theo",
                    onClick = vm::callNext,
                    loading = s.isBusy,
                    leadingIcon = Icons.Filled.Campaign,
                )
            }

            if (s.lastCalled.isNotEmpty()) {
                SectionCard {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Vừa mời ${s.lastCalled.size} khách",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f),
                        )
                        StatusChip("Giữ lượt 10 phút", ChipTone.Success)
                    }
                    s.lastCalled.forEach { entry ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("Số thứ tự #${entry.id}", style = MaterialTheme.typography.bodyMedium)
                            StatusChip("Đã mời vào", ChipTone.Info)
                        }
                    }
                }
            }

            ErrorBanner(s.error)
        }
    }
}

fun NavGraphBuilder.staffGraph(navController: NavController) {
    composable<ScannerDestination> { ScannerRoute(onBack = navController::popBackStack) }
    composable<QueueControlDestination> { QueueControlRoute(onBack = navController::popBackStack) }
}

@Composable
private fun RideBoard(vm:ScannerViewModel,id:Long){
    var board by remember(id){mutableStateOf<vn.atbm.park.core.network.dto.BoardDto?>(null)}
    var error by remember(id){mutableStateOf("")}
    var calling by remember(id){mutableStateOf(false)}
    val scope=androidx.compose.runtime.rememberCoroutineScope()
    suspend fun refresh(){
        runCatching{vm.api.board(id)}.onSuccess{board=it;error=""}.onFailure{error="Không tải được bảng vận hành"}
    }
    LaunchedEffect(id){refresh();vn.atbm.park.core.data.ParkEvents.events.collect { refresh() }}
    board?.let { b ->
        val vip=b.entries.filter{it.status=="WAITING"&&it.isPriority}.sumOf{it.partySize}
        Text("VIP $vip • Thường ${b.summary.waitingCount-vip} • Đã gọi ${b.summary.calledCount}")
        androidx.compose.material3.Button(onClick={
            calling=true
            scope.launch {
                runCatching{vm.api.callNext(id)}.onSuccess{refresh()}.onFailure{error="Chưa thể gọi lượt"}
                calling=false
            }
        },enabled=!calling){Text("Mời lượt tiếp theo")}
        b.entries.filter{it.status=="CALLED"}.forEach {Text("Đã gọi #${it.id} • ${it.sampleCode.orEmpty()} ${it.partySize} khách")}
        b.bookings.take(5).forEach{Text("Lịch #${it.id} • "+java.time.OffsetDateTime.parse(it.startAt).atZoneSameInstant(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).toLocalTime()+" • ${it.partySize} khách")}
    }
    if(error.isNotBlank())Text(error,color=MaterialTheme.colorScheme.error)
}
