/* Lucian UX/UI Prompt #216 (Staggered hero entrance), #339 (Drag-and-snap card carousel),
 * #425 (CTA card), #447 (Day–night dark mode toggle)
 * MIT License (c) 2026 Seokwoooo · https://lucianlabs.dev/uxui-prompt/
 * Smart Park Mobile Landing Page combining real park data, attraction photography, and spring motion.
 */
package vn.atbm.park.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.EventNote
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Attractions
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.FamilyRestroom
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import vn.atbm.park.core.data.RideRepository
import vn.atbm.park.core.data.TicketRepository
import vn.atbm.park.core.data.WalletRepository
import vn.atbm.park.core.designsystem.component.ChipTone
import vn.atbm.park.core.designsystem.component.DayNightThemeToggle
import vn.atbm.park.core.designsystem.component.ErrorBanner
import vn.atbm.park.core.designsystem.component.IconBadge
import vn.atbm.park.core.designsystem.component.ParkScaffold
import vn.atbm.park.core.designsystem.component.RideBannerImage
import vn.atbm.park.core.designsystem.component.SectionCard
import vn.atbm.park.core.designsystem.component.SmartParkLogoMark
import vn.atbm.park.core.designsystem.component.SmartParkWordmark
import vn.atbm.park.core.designsystem.component.StatusChip
import vn.atbm.park.core.designsystem.component.parkHeroDrawable
import vn.atbm.park.core.designsystem.component.resolveColors
import vn.atbm.park.core.designsystem.display
import vn.atbm.park.core.designsystem.formatVnd
import vn.atbm.park.core.designsystem.parkToday
import vn.atbm.park.core.designsystem.theme.ParkTheme
import vn.atbm.park.core.model.ParkSchedule
import vn.atbm.park.core.model.Permissions
import vn.atbm.park.core.model.Ride
import vn.atbm.park.core.model.RideStatus
import vn.atbm.park.core.model.Role
import vn.atbm.park.core.model.Ticket
import vn.atbm.park.core.model.TicketStatus
import vn.atbm.park.core.model.TicketType
import vn.atbm.park.core.model.User
import vn.atbm.park.feature.admin.AdminDestination
import vn.atbm.park.feature.rides.MyRidesDestination
import vn.atbm.park.feature.rides.RideDetailDestination
import vn.atbm.park.feature.rides.RidesDestination
import vn.atbm.park.feature.staff.QueueControlDestination
import vn.atbm.park.feature.staff.ScannerDestination
import vn.atbm.park.feature.tickets.BuyTicketDestination
import vn.atbm.park.feature.tickets.TicketsDestination
import vn.atbm.park.feature.wallet.WalletDestination
import javax.inject.Inject

@Serializable data object HomeDestination

internal data class HomeLandingExtras(
    val schedule: ParkSchedule? = null,
    val ticketTypes: List<TicketType> = emptyList(),
    val walletBalance: Long? = null,
)

internal data class HomeLandingState(
    val rides: List<Ride> = emptyList(),
    val tickets: List<Ticket> = emptyList(),
    val schedule: ParkSchedule? = null,
    val ticketTypes: List<TicketType> = emptyList(),
    val walletBalance: Long? = null,
)

@HiltViewModel
internal class HomeViewModel @Inject constructor(
    private val rideRepository: RideRepository,
    private val ticketRepository: TicketRepository,
    private val walletRepository: WalletRepository,
    private val session:vn.atbm.park.core.data.SessionRepository,
) : ViewModel() {
    private val extras = MutableStateFlow(HomeLandingExtras())

    val state: StateFlow<HomeLandingState> = combine(
        rideRepository.rides,
        ticketRepository.tickets,
        extras,
    ) { rides, tickets, ext ->
        HomeLandingState(
            rides = rides,
            tickets = tickets,
            schedule = ext.schedule,
            ticketTypes = ext.ticketTypes,
            walletBalance = ext.walletBalance,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeLandingState())

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            val current=(session.state.value as? vn.atbm.park.core.data.SessionState.SignedIn)?.user
            val ridesDef = async { rideRepository.refreshRides() }
            val ticketsDef = async { if(current?.role==Role.VISITOR) ticketRepository.refreshTickets() }
            val schedDef = async { ticketRepository.schedule() }
            val typesDef = async { ticketRepository.ticketTypes() }
            val balDef = async { if(current?.role==Role.VISITOR) walletRepository.balance() else null }

            ridesDef.await()
            ticketsDef.await()
            extras.update {
                HomeLandingExtras(
                    schedule = schedDef.await().getOrNull() ?: it.schedule,
                    ticketTypes = typesDef.await().getOrNull()?.filter { t -> t.isActive } ?: it.ticketTypes,
                    walletBalance = balDef.await()?.getOrNull() ?: it.walletBalance,
                )
            }
        }
    }
}

private data class QuickActionItem(
    val label: String,
    val icon: ImageVector,
    val tone: ChipTone,
    val destination: Any,
)

private fun quickActionsFor(user: User): List<QuickActionItem> = buildList {
    if (user.can(Permissions.TICKET_PURCHASE)) {
        add(QuickActionItem("Mua vé", Icons.Filled.ConfirmationNumber, ChipTone.Info, BuyTicketDestination))
        add(QuickActionItem("Lượt chơi", Icons.AutoMirrored.Filled.EventNote, ChipTone.Success, MyRidesDestination))
    }
    add(QuickActionItem("Trò chơi", Icons.Filled.Attractions, ChipTone.Warning, RidesDestination))
    if (user.can(Permissions.WALLET_OWN)) {
        add(QuickActionItem("Ví Smart", Icons.Filled.AccountBalanceWallet, ChipTone.Success, WalletDestination))
    }
    if (user.can(Permissions.SCAN_GATE)) {
        add(QuickActionItem("Quét QR", Icons.Filled.QrCodeScanner, ChipTone.Info, ScannerDestination))
    }
    if (user.can(Permissions.QUEUE_MANAGE)) {
        add(QuickActionItem("Điều phối", Icons.Filled.People, ChipTone.Warning, ScannerDestination))
    }

}

@Composable
internal fun HomeScreen(
    user: User,
    warning: String?,
    serverUrl: String = vn.atbm.park.core.network.BuildConfig.BASE_URL,
    onNavigate: (Any) -> Unit,
) {
    if (user.role==Role.ADMIN || user.assignedStationType=="COUNTER" || user.role==Role.STAFF && user.assignedStationType==null) {
        Column(Modifier.fillMaxSize().padding(24.dp),verticalArrangement=Arrangement.Center) {
            Text("Smart Park",style=MaterialTheme.typography.headlineMedium)
            Text(if(user.role==Role.STAFF && user.assignedStationType==null) "Liên hệ quản trị viên để nhận chốt trực." else "Đăng nhập Web Portal để vận hành: "+serverUrl)
            if(user.role==Role.ADMIN) androidx.compose.material3.Button(onClick={onNavigate(ScannerDestination)}){Text("Mở máy soát vé nhanh")}
        }
        return
    }
    val vm: HomeViewModel = hiltViewModel()
    androidx.compose.runtime.LaunchedEffect(vm) { vn.atbm.park.core.data.ParkEvents.events.collect { vm.refresh() } }
    val s by vm.state.collectAsStateWithLifecycle()

    val today = parkToday()
    val activeTodayTickets = remember(s.tickets, today) {
        s.tickets.count {
            it.visitDate == today && it.status in setOf(TicketStatus.ISSUED, TicketStatus.CHECKED_IN)
        }
    }

    // Hiệu ứng vào trang phân tầng nhẹ nhàng từ Lucian #216 (Staggered hero entrance)
    val heroEnter = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        heroEnter.animateTo(1f, tween(durationMillis = 520, easing = FastOutSlowInEasing))
    }

    ParkScaffold(
        title = "Smart Park",
        subtitle = "Khám phá công viên giải trí thông minh",
        titleContent = { SmartParkWordmark(markSize = 28.dp) },
        actions = {
            DayNightThemeToggle(modifier = Modifier.padding(end = 12.dp), width = 76.dp, height = 34.dp)
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            if (warning != null) {
                item {
                    ErrorBanner(warning, Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                }
            }

            // 1. HERO SHOWCASE SECTION (Lucian #216)
            item {
                LandingHeroSection(
                    user = user,
                    schedule = s.schedule,
                    rides = s.rides,
                    activeTodayTickets = activeTodayTickets,
                    walletBalance = s.walletBalance,
                    enterProgress = heroEnter.value,
                    onNavigate = onNavigate,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }

            // 2. QUICK ACCESS STRIP
            item {
                QuickActionStrip(
                    items = remember(user.id, user.permissions) { quickActionsFor(user) },
                    onNavigate = onNavigate,
                )
            }

            // 3. FEATURED RIDES DRAG-AND-SNAP CAROUSEL (Lucian #339)
            if (s.rides.isNotEmpty()) {
                item {
                    FeaturedRidesCarouselSection(
                        rides = s.rides,
                        onOpenRide = { rideId -> onNavigate(RideDetailDestination(rideId)) },
                        onSeeAll = { onNavigate(RidesDestination) },
                    )
                }
            }

            // 4. SIGNATURE THEMED ZONES SHOWCASE
            item {
                ParkZonesSection(
                    rides = s.rides,
                    onExploreRides = { onNavigate(RidesDestination) },
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }

            // 5. 3-STEP VISITOR EXPERIENCE GUIDE
            item {
                HowItWorksSection(modifier = Modifier.padding(horizontal = 16.dp))
            }

            // 6. TICKET PASSES SHOWCASE (khi có dữ liệu hạng vé)
            if (s.ticketTypes.isNotEmpty() && user.can(Permissions.TICKET_PURCHASE)) {
                item {
                    TicketPassesPreviewSection(
                        types = s.ticketTypes,
                        onBuy = { onNavigate(BuyTicketDestination) },
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
            }

            // 7. GLOWING CALL-TO-ACTION BANNER (Lucian #425)
            item {
                LandingGlowCtaSection(
                    user = user,
                    onNavigate = onNavigate,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
        }
    }
}

@Composable
private fun LandingHeroSection(
    user: User,
    schedule: ParkSchedule?,
    rides: List<Ride>,
    activeTodayTickets: Int,
    walletBalance: Long?,
    enterProgress: Float,
    onNavigate: (Any) -> Unit,
    modifier: Modifier = Modifier,
) {
    val primaryCta: Pair<String, Any> = when {
        user.role == Role.ADMIN && user.can(Permissions.USER_MANAGE) -> "Mở trang quản lý" to AdminDestination
        user.can(Permissions.SCAN_GATE) -> "Bật máy soát vé" to ScannerDestination
        activeTodayTickets > 0 -> "Mở vé vào cổng ($activeTodayTickets)" to TicketsDestination
        user.can(Permissions.TICKET_PURCHASE) -> "Đặt vé ngay" to BuyTicketDestination
        else -> "Khám phá trò chơi" to RidesDestination
    }

    val openCount = remember(rides) { rides.count { it.status == RideStatus.OPEN } }
    val statusText = when {
        schedule?.isClosed == true -> "Hôm nay tạm nghỉ bảo trì"
        schedule != null -> "Đang mở cửa • ${schedule.openTime} – ${schedule.closeTime}"
        else -> "Mở cửa hằng ngày • 08:00 – 22:00"
    }
    val isOpen = schedule?.isClosed != true

    Card(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                alpha = 0.35f + 0.65f * enterProgress
                translationY = (1f - enterProgress) * 24f
            },
        shape = RoundedCornerShape(28.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
    ) {
        Box(Modifier.fillMaxWidth()) {
            // Ảnh toàn cảnh công viên rực rỡ làm nền Hero
            Image(
                painter = painterResource(parkHeroDrawable()),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
            // Lớp phủ điện ảnh Navy -> Cyan bảo đảm tương phản chữ trắng > 8:1
            Box(
                Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color(0xCC0B132B),
                                Color(0xB3092C4C),
                                Color(0xF20B132B),
                            ),
                        ),
                    ),
            )

            Column(
                Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Badge trạng thái mở cửa có chấm sáng (.u216-bd)
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        color = Color.White.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f)),
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Row(
                            Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            Box(
                                Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(if (isOpen) Color(0xFF34D399) else Color(0xFFF87171)),
                            )
                            Text(statusText, color = Color.White, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    SmartParkLogoMark(size = 30.dp, tint = Color.White)
                }

                Spacer(Modifier.height(4.dp))

                Text(
                    "Xin chào ${user.fullName},",
                    style = MaterialTheme.typography.labelLarge,
                    color = Color(0xFF38BDF8),
                )
                Text(
                    "Một chạm mở trọn ngày vui tại Smart Park",
                    style = MaterialTheme.typography.headlineLarge,
                    color = Color.White,
                )
                Text(
                    "Đặt vé điện tử tức thì, xem thời gian chờ trực tiếp và giữ chỗ trò chơi yêu thích mà không cần đứng xếp hàng.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.86f),
                )

                // Hai nút hành động chính / phụ (.u216-ct)
                Row(
                    Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = { onNavigate(primaryCta.second) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF02AED4),
                            contentColor = Color.White,
                        ),
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.weight(1.15f).heightIn(min = 48.dp),
                    ) {
                        Text(primaryCta.first, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { onNavigate(if (user.role == Role.VISITOR) MapDestination else RidesDestination) },
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.45f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        Text(if (user.role == Role.VISITOR) "Bản đồ" else "Xem trò chơi", fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }

                // Thanh kính mờ tóm tắt thông tin thực tế
                Surface(
                    color = Color.White.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        HeroMiniStat(
                            label = "Trò chơi mở",
                            value = if (rides.isEmpty()) "6 khu" else "$openCount/${rides.size} hoạt động",
                        )
                        if (walletBalance != null && user.can(Permissions.WALLET_OWN)) {
                            HeroMiniStat(
                                label = "Số dư ví",
                                value = formatVnd(walletBalance),
                                alignEnd = true,
                            )
                        } else {
                            HeroMiniStat(
                                label = "Hôm nay",
                                value = parkToday().display(),
                                alignEnd = true,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroMiniStat(label: String, value: String, alignEnd: Boolean = false) {
    Column(horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.72f))
        Text(value, style = MaterialTheme.typography.titleSmall, color = Color.White, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun QuickActionStrip(
    items: List<QuickActionItem>,
    onNavigate: (Any) -> Unit,
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(items, key = { it.label }) { action ->
            val palette = action.tone.resolveColors()
            Surface(
                onClick = { onNavigate(action.destination) },
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.width(86.dp),
            ) {
                Column(
                    Modifier.padding(vertical = 12.dp, horizontal = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    IconBadge(
                        icon = action.icon,
                        containerColor = palette.container,
                        contentColor = palette.content,
                        size = 44.dp,
                        iconSize = 22.dp,
                    )
                    Text(
                        action.label,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

/**
 * Băng chuyền kéo-và-khớp thẻ trò chơi nổi bật kèm nút mũi tên điều hướng & thanh tiến độ —
 * chuyển thể từ Lucian UX/UI Prompt #339 (Drag-and-snap card carousel).
 */
@Composable
private fun FeaturedRidesCarouselSection(
    rides: List<Ride>,
    onOpenRide: (Long) -> Unit,
    onSeeAll: () -> Unit,
) {
    val listState = rememberLazyListState()
    val snapFling = rememberSnapFlingBehavior(lazyListState = listState)
    val scope = rememberCoroutineScope()

    val firstIndex by remember { derivedStateOf { listState.firstVisibleItemIndex } }
    val canPrev = firstIndex > 0
    val canNext = firstIndex < (rides.size - 1).coerceAtLeast(0)
    val progress by animateFloatAsState(
        targetValue = if (rides.size <= 1) 1f else ((firstIndex + 1).toFloat() / rides.size).coerceIn(0.18f, 1f),
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "u339_progress",
    )

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Trò chơi nổi bật", style = MaterialTheme.typography.titleLarge)
                Text(
                    "Vuốt ngang để khám phá & đặt lượt nhanh",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(
                onClick = {
                    scope.launch { listState.animateScrollToItem((firstIndex - 1).coerceAtLeast(0)) }
                },
                enabled = canPrev,
                colors = IconButtonDefaults.iconButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                ),
                modifier = Modifier.size(36.dp),
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Trước", modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(6.dp))
            IconButton(
                onClick = {
                    scope.launch { listState.animateScrollToItem((firstIndex + 1).coerceAtMost(rides.lastIndex)) }
                },
                enabled = canNext,
                colors = IconButtonDefaults.iconButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                ),
                modifier = Modifier.size(36.dp),
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Tiếp", modifier = Modifier.size(18.dp))
            }
            TextButton(onClick = onSeeAll) {
                Text("Tất cả", fontWeight = FontWeight.Bold)
            }
        }

        LazyRow(
            state = listState,
            flingBehavior = snapFling,
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(rides, key = { it.id }) { ride ->
                FeaturedRideSnapCard(
                    ride = ride,
                    onClick = { onOpenRide(ride.id) },
                )
            }
        }

        // Thanh tiến độ trượt ngang (.u339-pg)
        Box(
            Modifier
                .padding(horizontal = 16.dp)
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(MaterialTheme.colorScheme.outlineVariant),
        ) {
            Box(
                Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(progress)
                    .clip(RoundedCornerShape(2.dp))
                    .background(MaterialTheme.colorScheme.primary),
            )
        }
    }
}

@Composable
private fun FeaturedRideSnapCard(
    ride: Ride,
    onClick: () -> Unit,
) {
    val isOpen = ride.status == RideStatus.OPEN
    Card(
        onClick = onClick,
        modifier = Modifier.width(272.dp),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    ) {
        Column {
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 10f),
            ) {
                RideBannerImage(
                    rideName = ride.name,
                    imageUrl = ride.imageUrl,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color(0x40000000), Color.Transparent, Color(0xBF0B132B)),
                            ),
                        ),
                )
                Row(
                    Modifier.fillMaxWidth().padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top,
                ) {
                    StatusChip(
                        text = if (isOpen) "Đang mở" else "Tạm nghỉ",
                        tone = if (isOpen) ChipTone.Success else ChipTone.Neutral,
                    )
                    Surface(
                        color = Color(0xCC0B132B),
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Text(
                            if (ride.price == 0L) "Miễn phí" else formatVnd(ride.price),
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
                Row(
                    Modifier
                        .align(Alignment.BottomStart)
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(Icons.Filled.AccessTime, null, tint = Color(0xFF38BDF8), modifier = Modifier.size(14.dp))
                    Text(
                        if (ride.waitingCount == 0) "Vào chơi ngay • Không phải chờ"
                        else "Chờ ~${ride.estimatedWaitMinutes} phút (${ride.waitingCount} khách)",
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            Column(
                Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    ride.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    ride.description.ifBlank { "Trải nghiệm hấp dẫn tại ${ride.zone}" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    Modifier.padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Filled.Place, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(15.dp))
                    Text(
                        "${ride.zone} • ${ride.durationMinutes} phút",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

private data class ZoneShowcase(
    val name: String,
    val tagline: String,
    val icon: ImageVector,
    val tone: ChipTone,
)

@Composable
private fun ParkZonesSection(
    rides: List<Ride>,
    onExploreRides: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val zones = listOf(
        ZoneShowcase("Vùng Phiêu lưu", "Tốc độ cao & vòng xoắn nghẹt thở", Icons.Filled.LocalFireDepartment, ChipTone.Danger),
        ZoneShowcase("Vùng Nước", "Vượt thác mát lạnh sảng khoái", Icons.Filled.WaterDrop, ChipTone.Info),
        ZoneShowcase("Vùng Gia đình", "Vui nhộn cho mọi lứa tuổi", Icons.Filled.FamilyRestroom, ChipTone.Success),
        ZoneShowcase("Vùng Trung tâm", "Ngắm toàn cảnh từ trên cao", Icons.Filled.Attractions, ChipTone.Info),
        ZoneShowcase("Vùng Bí ẩn", "Hành trình kỳ bí đầy bất ngờ", Icons.Filled.DarkMode, ChipTone.Warning),
    )

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Khám phá các vùng chủ đề", style = MaterialTheme.typography.titleLarge)
        zones.chunked(2).forEach { rowItems ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                rowItems.forEach { z ->
                    val count = rides.count { it.zone.contains(z.name.removePrefix("Vùng "), ignoreCase = true) }
                    val palette = z.tone.resolveColors()
                    SectionCard(
                        modifier = Modifier.weight(1f),
                        onClick = onExploreRides,
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconBadge(
                                icon = z.icon,
                                containerColor = palette.container,
                                contentColor = palette.content,
                                size = 40.dp,
                                iconSize = 20.dp,
                            )
                            if (count > 0) {
                                StatusChip("$count trò", z.tone)
                            }
                        }
                        Text(z.name, style = MaterialTheme.typography.titleMedium)
                        Text(
                            z.tagline,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            minLines = 2,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HowItWorksSection(modifier: Modifier = Modifier) {
    val steps = listOf(
        Triple("01", "Chọn vé trong vài giây", "Mua vé cá nhân hoặc gia đình trực tiếp bằng Ví Smart Park, không cần xếp hàng tại quầy."),
        Triple("02", "Chạm mã qua cổng nhanh", "Mở vé điện tử trên màn hình điện thoại để đi thẳng qua cổng soát vé tự động."),
        Triple("03", "Lấy số chờ trò chơi từ xa", "Đặt trước khung giờ hoặc nhận số thứ tự hàng chờ ảo để thảnh thơi dạo mát tới khi đến lượt."),
    )
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("3 bước vui chơi thảnh thơi", style = MaterialTheme.typography.titleLarge)
        SectionCard {
            steps.forEachIndexed { idx, (num, title, desc) ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.size(40.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                num,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(title, style = MaterialTheme.typography.titleMedium)
                        Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (idx < steps.lastIndex) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant,
                        modifier = Modifier.padding(vertical = 4.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun TicketPassesPreviewSection(
    types: List<TicketType>,
    onBuy: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Hạng vé tham quan", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            TextButton(onClick = onBuy) { Text("Đặt vé", fontWeight = FontWeight.Bold) }
        }
        types.take(3).forEach { type ->
            val isVip = type.code.contains("VIP", ignoreCase = true)
            SectionCard(onClick = onBuy) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    IconBadge(
                        icon = if (isVip) Icons.Filled.AutoAwesome else Icons.Filled.ConfirmationNumber,
                        containerColor = if (isVip) ParkTheme.colors.warning.container else MaterialTheme.colorScheme.primaryContainer,
                        contentColor = if (isVip) ParkTheme.colors.warning.content else MaterialTheme.colorScheme.primary,
                    )
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(type.name, style = MaterialTheme.typography.titleMedium)
                            if (isVip) StatusChip("Nổi bật", ChipTone.Warning)
                        }
                        if (type.description.isNotBlank()) {
                            Text(
                                type.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Text(
                        formatVnd(type.price),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.ExtraBold,
                    )
                }
            }
        }
    }
}

/**
 * Thẻ CTA cuối trang với vệt ánh sáng mềm và nút bấm đàn hồi squish —
 * chuyển thể từ Lucian UX/UI Prompt #425 (CTA card).
 */
@Composable
private fun LandingGlowCtaSection(
    user: User,
    onNavigate: (Any) -> Unit,
    modifier: Modifier = Modifier,
) {
    val ext = ParkTheme.colors
    val (headline, buttonText, target) = when {
        user.role == Role.ADMIN && user.can(Permissions.USER_MANAGE) ->
            Triple("Theo dõi toàn bộ hoạt động Smart Park theo thời gian thực", "Mở bảng quản lý", AdminDestination)
        user.can(Permissions.SCAN_GATE) ->
            Triple("Sẵn sàng đón khách tại cổng và các khu trò chơi", "Mở máy soát vé", ScannerDestination)
        user.can(Permissions.TICKET_PURCHASE) ->
            Triple("Sẵn sàng cho chuyến phiêu lưu đáng nhớ tại Smart Park?", "Mua vé tham quan ngay", BuyTicketDestination)
        else ->
            Triple("Khám phá mọi trò chơi hấp dẫn đang chờ đón bạn", "Xem danh sách trò chơi", RidesDestination)
    }

    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val btnScale by animateFloatAsState(
        targetValue = if (pressed) 0.92f else 1f,
        animationSpec = spring(dampingRatio = 0.52f, stiffness = Spring.StiffnessMedium),
        label = "u425_squish",
    )

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(26.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.linearGradient(listOf(ext.heroStart, ext.heroMid, ext.heroEnd)))
                .drawWithContent {
                    // Đốm sáng hào quang mềm góc trái trên & phải dưới (.u425-cd i.b1, i.b2)
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color(0x5538BDF8), Color.Transparent),
                            center = Offset(size.width * 0.15f, size.height * 0.15f),
                            radius = size.width * 0.55f,
                        ),
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color(0x457EE8C0), Color.Transparent),
                            center = Offset(size.width * 0.88f, size.height * 0.85f),
                            radius = size.width * 0.5f,
                        ),
                    )
                    drawContent()
                }
                .padding(horizontal = 24.dp, vertical = 26.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SmartParkLogoMark(size = 36.dp, tint = Color.White)
            Text(
                headline,
                style = MaterialTheme.typography.headlineSmall,
                color = Color.White,
                textAlign = TextAlign.Center,
            )
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = Color.White,
                shadowElevation = 6.dp,
                modifier = Modifier
                    .scale(btnScale)
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(
                        interactionSource = interactionSource,
                        indication = null,
                    ) { onNavigate(target) },
            ) {
                Row(
                    Modifier.padding(horizontal = 22.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        buttonText,
                        style = MaterialTheme.typography.labelLarge,
                        color = Color(0xFF11172D),
                        fontWeight = FontWeight.ExtraBold,
                    )
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        tint = Color(0xFF0284C7),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}
