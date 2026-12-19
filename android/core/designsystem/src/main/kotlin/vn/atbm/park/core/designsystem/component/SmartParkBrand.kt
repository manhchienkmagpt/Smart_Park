package vn.atbm.park.core.designsystem.component

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import vn.atbm.park.core.designsystem.R
import vn.atbm.park.core.designsystem.theme.ParkTheme

/** Biểu tượng ghim mạch điện tử chính thức của Smart Park, tự động đổi sắc độ theo nền Sáng / Tối. */
@Composable
fun SmartParkLogoMark(
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
    tint: Color = ParkTheme.colors.brandPark,
) {
    Image(
        painter = painterResource(R.drawable.ic_smart_park_mark),
        contentDescription = "Smart Park",
        colorFilter = ColorFilter.tint(tint),
        contentScale = ContentScale.Fit,
        modifier = modifier.size(size),
    )
}

/** Huy hiệu squircle nền sáng chứa nguyên bản biểu tượng Navy #11172D của Smart Park. */
@Composable
fun SmartParkLogoBadge(
    modifier: Modifier = Modifier,
    size: Dp = 54.dp,
    cornerRadius: Dp = 16.dp,
) {
    Surface(
        modifier = modifier.size(size),
        shape = RoundedCornerShape(cornerRadius),
        color = Color.White,
        border = BorderStroke(1.5.dp, ParkTheme.colors.brandSmart.copy(alpha = 0.35f)),
        shadowElevation = 4.dp,
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(7.dp)) {
            Image(
                painter = painterResource(R.drawable.ic_smart_park_mark),
                contentDescription = "Smart Park",
                colorFilter = ColorFilter.tint(Color(0xFF11172D)),
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(size - 14.dp),
            )
        }
    }
}

/** Cụm nhận diện thương hiệu gồm biểu tượng ghim + chữ "Smart" (Cyan) "Park" (Navy/White). */
@Composable
fun SmartParkWordmark(
    modifier: Modifier = Modifier,
    showMark: Boolean = true,
    markSize: Dp = 30.dp,
    textStyle: TextStyle = MaterialTheme.typography.titleLarge,
) {
    val ext = ParkTheme.colors
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (showMark) {
            SmartParkLogoMark(size = markSize, tint = ext.brandPark)
        }
        Text(
            text = buildAnnotatedString {
                withStyle(SpanStyle(color = ext.brandSmart, fontWeight = FontWeight.ExtraBold)) {
                    append("Smart ")
                }
                withStyle(SpanStyle(color = ext.brandPark, fontWeight = FontWeight.ExtraBold)) {
                    append("Park")
                }
            },
            style = textStyle,
        )
    }
}

/** Trả về ảnh chụp thực tế đóng gói sẵn theo tên trò chơi để hiển thị tức thì 0ms và không phụ thuộc mạng ngoài. */
@DrawableRes
fun localRideDrawableFor(rideName: String): Int? {
    val n = rideName.lowercase()
    return when {
        "tháp rơi" in n -> R.drawable.img_ride_droptower
        "đĩa bay" in n -> R.drawable.img_ride_disk
        "trượt nước" in n -> R.drawable.img_ride_slide
        "vượt sóng" in n -> R.drawable.img_ride_rapids
        "tàu hỏa" in n -> R.drawable.img_ride_train
        "mê cung" in n -> R.drawable.img_ride_mirrors
        "5d" in n -> R.drawable.img_ride_cinema
        "khinh khí" in n -> R.drawable.img_ride_balloon
        "trên không" in n -> R.drawable.img_ride_swings
        "tàu lượn" in n || "siêu tốc" in n || "coaster" in n -> R.drawable.img_ride_rollercoaster
        "đu quay" in n || "khổng lồ" in n || "ferris" in n -> R.drawable.img_ride_ferriswheel
        "thác nước" in n || "vượt thác" in n -> R.drawable.img_ride_waterfall
        "nhà ma" in n || "bí ẩn" in n || "ám" in n -> R.drawable.img_ride_hauntedhouse
        "xe điện" in n || "xe đụng" in n || "bumper" in n -> R.drawable.img_ride_bumpercar
        "ngựa gỗ" in n || "vòng quay" in n || "carousel" in n -> R.drawable.img_ride_carousel
        else -> null
    }
}

@DrawableRes
fun parkHeroDrawable(): Int = R.drawable.img_park_hero

/**
 * Hiển thị ảnh bìa trò chơi sắc nét: ưu tiên ảnh chụp thực tế đóng gói sẵn cho các trò chơi của Smart Park,
 * đồng thời hỗ trợ tải URL ảnh tuỳ chỉnh cho các trò chơi mới do Quản lý thêm về sau.
 */
@Composable
fun RideBannerImage(
    rideName: String,
    imageUrl: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
) {
    val localRes = when (imageUrl) {
        "/app/park/img_ride_rollercoaster.jpg" -> R.drawable.img_ride_rollercoaster
        "/app/park/img_ride_ferriswheel.jpg" -> R.drawable.img_ride_ferriswheel
        "/app/park/img_ride_waterfall.jpg" -> R.drawable.img_ride_waterfall
        "/app/park/img_ride_hauntedhouse.jpg" -> R.drawable.img_ride_hauntedhouse
        "/app/park/img_ride_bumpercar.jpg" -> R.drawable.img_ride_bumpercar
        "/app/park/img_ride_carousel.jpg" -> R.drawable.img_ride_carousel
        "/app/park/img_ride_droptower.jpg" -> R.drawable.img_ride_droptower
        "/app/park/img_ride_disk.jpg" -> R.drawable.img_ride_disk
        "/app/park/img_ride_slide.jpg" -> R.drawable.img_ride_slide
        "/app/park/img_ride_rapids.jpg" -> R.drawable.img_ride_rapids
        "/app/park/img_ride_train.jpg" -> R.drawable.img_ride_train
        "/app/park/img_ride_mirrors.jpg" -> R.drawable.img_ride_mirrors
        "/app/park/img_ride_cinema.jpg" -> R.drawable.img_ride_cinema
        "/app/park/img_ride_balloon.jpg" -> R.drawable.img_ride_balloon
        "/app/park/img_ride_swings.jpg" -> R.drawable.img_ride_swings
        else -> localRideDrawableFor(rideName)
    }
    val customRemoteUrl = imageUrl?.takeIf {
        it.startsWith("https://") && "picsum.photos" !in it
    }
    Box(modifier = modifier) {
        Image(
            painter = painterResource(localRes ?: R.drawable.img_park_hero),
            contentDescription = rideName,
            contentScale = contentScale,
            modifier = Modifier.fillMaxSize(),
        )
        if (customRemoteUrl != null) {
            AsyncImage(
                model = customRemoteUrl,
                contentDescription = rideName,
                contentScale = contentScale,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
