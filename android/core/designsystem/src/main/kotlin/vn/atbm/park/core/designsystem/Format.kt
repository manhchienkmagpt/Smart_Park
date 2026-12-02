package vn.atbm.park.core.designsystem

import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

val ParkZone: ZoneId = ZoneId.of("Asia/Ho_Chi_Minh")
private val vi = Locale("vi", "VN")
private val dateFmt = DateTimeFormatter.ofPattern("dd/MM/yyyy", vi)
private val timeFmt = DateTimeFormatter.ofPattern("HH:mm", vi)
private val dateTimeFmt = DateTimeFormatter.ofPattern("HH:mm dd/MM/yyyy", vi)

fun formatVnd(amount: Long): String = NumberFormat.getIntegerInstance(vi).format(amount) + " ₫"

fun LocalDate.display(): String = format(dateFmt)

fun Instant.displayTime(): String = atZone(ParkZone).format(timeFmt)

fun Instant.displayDateTime(): String = atZone(ParkZone).format(dateTimeFmt)

fun parkToday(): LocalDate = LocalDate.now(ParkZone)
