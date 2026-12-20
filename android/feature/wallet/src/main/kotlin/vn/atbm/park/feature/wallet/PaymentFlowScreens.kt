package vn.atbm.park.feature.wallet

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.OffsetDateTime
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.*
import org.json.JSONObject
import retrofit2.HttpException
import vn.atbm.park.core.data.ParkEvents
import vn.atbm.park.core.designsystem.component.QrCodeImage
import vn.atbm.park.core.designsystem.component.saveQrToGallery
import vn.atbm.park.core.network.ParkApi
import vn.atbm.park.core.network.dto.*

@HiltViewModel internal class PaymentViewModel @Inject constructor(val api: ParkApi) : ViewModel()

private fun Throwable.description(): String =
    if (this is HttpException)
        runCatching {
                JSONObject(response()?.errorBody()?.string().orEmpty())
                    .getJSONObject("error")
                    .getString("message")
            }
            .getOrNull() ?: "Giao dịch bị từ chối"
    else "Không thể kết nối. Vui lòng thử lại."

@Composable
fun PaymentFlow(
    amount: Long,
    cart: Cart? = null,
    wallet: (() -> Unit)? = null,
    close: () -> Unit,
    success: () -> Unit,
) {
    val api = hiltViewModel<PaymentViewModel>().api
    val scope = rememberCoroutineScope()
    var channels by remember { mutableStateOf<List<ChannelDto>>(emptyList()) }
    var links by remember { mutableStateOf<List<LinkedDto>>(emptyList()) }
    var channel by remember { mutableStateOf<ChannelDto?>(null) }
    var source by remember { mutableStateOf<LinkedDto?>(null) }
    var intent by remember { mutableStateOf<IntentDto?>(null) }
    var allowWallet by remember { mutableStateOf(false) }
    var allowLinked by remember { mutableStateOf(false) }
    var removeLink by remember { mutableStateOf<LinkedDto?>(null) }
    var linking by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<LinkedDto?>(null) }
    var otp by remember { mutableStateOf("") }
    var account by remember { mutableStateOf("") }
    var bank by remember { mutableStateOf("970422") }
    var holder by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var seconds by remember { mutableLongStateOf(0L) }
    val key = remember(source, channel, cart, amount) { UUID.randomUUID().toString() }
    val confirmKey = remember(intent?.id) { UUID.randomUUID().toString() }
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val uri = LocalUriHandler.current
    var saveNotice by remember(intent?.id) { mutableStateOf("") }
    fun runPayment(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            error = ""
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.description()
            } finally {
                busy = false
            }
        }
    }
    LaunchedEffect(Unit) {
        runPayment {
            val options = api.paymentOptions()
            allowWallet = options.wallet
            allowLinked = options.linked
            channels = api.channels()
            links = api.links().filter { it.status == "ACTIVE" }
            channel = channels.firstOrNull()
            source = links.firstOrNull { allowLinked && it.is_default }
        }
    }
    LaunchedEffect(intent?.id) {
        val id = intent?.id ?: return@LaunchedEffect
        suspend fun sync() {
            try {
                intent = api.intent(id)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
            }
        }
        launch {
            ParkEvents.events.collect { if (it.startsWith("PAYMENT_") || it == "RESYNC") sync() }
        }
        while (isActive) {
            val i = intent ?: break
            val end =
                listOfNotNull(i.expires_at, i.otp_expires_at).minOf {
                    OffsetDateTime.parse(it).toInstant().epochSecond
                }
            seconds = (end - Instant.now().epochSecond).coerceAtLeast(0)
            if (i.status == "SUCCEEDED") {
                success()
                break
            }
            delay(1000)
            if (seconds % 10L == 0L && seconds > 0) sync()
        }
    }
    removeLink?.let { link ->
        AlertDialog(onDismissRequest = { removeLink = null },
            title = { Text("Gỡ liên kết " + link.masked_account + "?") },
            confirmButton = { TextButton(onClick = {
                removeLink = null
                runPayment {
                    api.unlink(link.id)
                    links = links - link
                    source = null
                }
            }) { Text("Xác nhận gỡ") } },
            dismissButton = { TextButton(onClick = { removeLink = null }) { Text("Hủy") } })
    }
    Dialog(
        onDismissRequest = { if (!busy) close() },
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
    ) {
        Surface(shape = MaterialTheme.shapes.extraLarge) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                Text(
                    if (cart == null) "Nạp ví" else "Thanh toán vé",
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    "%,d ₫".format(intent?.amount ?: amount),
                    style = MaterialTheme.typography.headlineMedium,
                )
                val i = intent
                val m = pending
                if (i != null) {
                    if (i.simulated)
                        Text(
                            "MÔ PHỎNG • Không trích tiền thật",
                            color = MaterialTheme.colorScheme.error,
                        )
                    Text(channel?.display_name.orEmpty() + " • " + i.reference_code)
                    Text("Còn %02d:%02d".format(seconds / 60, seconds % 60))
                    when {
                        i.status == "REVIEW" -> Text("Khoản tiền đang được đối soát")
                        i.status !in listOf("PENDING", "AWAITING_CONFIRM") -> Text(i.status)
                        seconds == 0L -> Text("Hết thời gian xác nhận")
                        i.status == "AWAITING_CONFIRM" -> {
                            Text(source?.masked_account.orEmpty() + " → " + channel?.display_name)
                            OutlinedTextField(
                                otp,
                                { otp = it.filter(Char::isDigit).take(6) },
                                label = { Text("OTP email · 3 phút") },
                            )
                            Button(
                                {
                                    runPayment {
                                        intent = api.confirm(i.id, confirmKey, mapOf("otp" to otp))
                                    }
                                },
                                enabled = !busy && otp.length == 6,
                            ) {
                                Text("Xác nhận mô phỏng")
                            }
                        }
                        else -> {
                            i.qr_payload?.let { payload ->
                                QrCodeImage(payload, Modifier.fillMaxWidth(), 230.dp)
                                OutlinedButton(
                                    onClick = {
                                        scope.launch {
                                            saveNotice = ""
                                            error = ""
                                            val res = withContext(Dispatchers.IO) {
                                                saveQrToGallery(
                                                    context = context,
                                                    payload = payload,
                                                    fileNamePrefix = "SmartPark-${i.reference_code}",
                                                )
                                            }
                                            res.fold(
                                                onSuccess = { saveNotice = "Đã lưu ảnh QR vào thư viện ảnh (Pictures/SmartPark)." },
                                                onFailure = { e -> error = e.message ?: "Không lưu được ảnh QR." },
                                            )
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text("Lưu ảnh QR vào thư viện")
                                }
                                if (saveNotice.isNotEmpty()) {
                                    Text(
                                        saveNotice,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                            channel?.let { c ->
                                if (c.account_number != null)
                                    Text(
                                        listOfNotNull(c.bank_name, c.account_number, c.account_name)
                                            .joinToString(" • ")
                                    )
                            }
                            TextButton({ clipboard.setText(AnnotatedString(i.reference_code)) }) {
                                Text("Sao chép nội dung")
                            }
                            i.checkout_url?.let { url ->
                                if (url.startsWith("https://"))
                                    TextButton({ uri.openUri(url) }) { Text("Mở cổng Sandbox") }
                            }
                            Text("Chờ xác nhận tiền về")
                        }
                    }
                    TextButton({ runPayment { intent = api.intent(i.id) } }) {
                        Text("Kiểm tra trạng thái")
                    }
                } else if (m != null) {
                    Text("Liên kết mô phỏng " + m.masked_account)
                    OutlinedTextField(
                        otp,
                        { otp = it.filter(Char::isDigit).take(6) },
                        label = { Text("OTP email") },
                    )
                    Button(
                        {
                            runPayment {
                                source = api.verifyLink(m.id, mapOf("otp" to otp))
                                links = api.links().filter { it.status == "ACTIVE" }
                                pending = null
                                linking = false
                                otp = ""
                                account = ""
                            }
                        },
                        enabled = !busy && otp.length == 6,
                    ) {
                        Text("Xác minh")
                    }
                } else if (linking) {
                    Text("Dữ liệu thử nghiệm • Không nhập thẻ thật")
                    val banks =
                        mapOf(
                            "970422" to "MB",
                            "970436" to "VCB",
                            "970407" to "TCB",
                            "970418" to "BIDV",
                            "970416" to "ACB",
                            "970423" to "TPBank",
                            "970432" to "VPBank",
                            "970415" to "VietinBank",
                            "" to "MoMo",
                        )
                    var expanded by remember { mutableStateOf(false) }
                    Box {
                        TextButton({ expanded = true }) { Text("Chọn nguồn • " + banks[bank]) }
                        DropdownMenu(expanded, { expanded = false }) {
                            banks.forEach { (k, v) ->
                                DropdownMenuItem(
                                    { Text(v) },
                                    {
                                        bank = k
                                        expanded = false
                                    },
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        account,
                        { account = it.filter(Char::isDigit).take(24) },
                        label = { Text(if (bank == "") "SĐT MoMo" else "Số tài khoản") },
                    )
                    OutlinedTextField(holder, { holder = it }, label = { Text("Chủ tài khoản") })
                    Button(
                        {
                            runPayment {
                                pending =
                                    api.link(
                                        mapOf(
                                            "provider" to (if (bank == "") "MOMO" else "BANK"),
                                            "bank_bin" to bank,
                                            "account_number" to account,
                                            "account_holder" to holder,
                                        )
                                    )
                                account = ""
                            }
                        },
                        enabled = !busy && account.length >= 6 && holder.isNotBlank(),
                    ) {
                        Text("Gửi OTP")
                    }
                } else {
                    if (allowWallet) wallet?.let {
                        Button(it, enabled = !busy) { Text("Thanh toán bằng ví Smart Park") }
                    }
                    Text("Phương thức thanh toán", style = MaterialTheme.typography.titleSmall)
                    channels.forEach { c ->
                        FilterChip(
                            channel == c && source == null,
                            { channel = c; source = null },
                            label = { Text(c.display_name) },
                            enabled = !busy,
                        )
                    }
                    if (channels.isEmpty() && !busy) Text("Chưa có kênh nhận tiền đang bật.")
                    if (allowLinked) {
                        Text("Nguồn liên kết • Mô phỏng")
                        links.forEach { l ->
                            FilterChip(
                                source == l,
                                { source = if (source == l) null else l },
                                label = {
                                    Text(
                                        l.provider_name +
                                            " " +
                                            l.masked_account +
                                            if (l.is_default) " ★" else ""
                                    )
                                },
                            )
                            Row {
                                TextButton({
                                    runPayment {
                                        api.defaultLink(l.id)
                                        links = api.links().filter { it.status == "ACTIVE" }
                                        source = links.firstOrNull { it.id == l.id }
                                    }
                                }) {
                                    Text("Mặc định")
                                }
                                TextButton({
                                    removeLink = l
                                }) {
                                    Text("Gỡ liên kết")
                                }
                            }
                        }
                        TextButton({ linking = true }) { Text("+ Liên kết Bank / MoMo") }
                    }
                    Button(
                        {
                            runPayment {
                                intent =
                                    api.pay(
                                        key,
                                        IntentRequest(
                                            if (cart == null) "WALLET_TOPUP" else "TICKET_ORDER",
                                            channel!!.id,
                                            if (cart == null) amount else null,
                                            cart,
                                            source?.id,
                                        ),
                                    )
                            }
                        },
                        enabled =
                            !busy &&
                                channel != null &&
                                (cart != null || amount in 10000L..10000000L),
                    ) {
                        Text(if (source != null) "Gửi OTP mô phỏng" else "Tạo mã thanh toán")
                    }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
                TextButton(close, enabled = !busy) { Text("Đóng") }
            }
        }
    }
}
