package vn.atbm.park.core.designsystem

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import vn.atbm.park.core.designsystem.component.DynamicQr
import vn.atbm.park.core.designsystem.theme.ParkTheme
import vn.atbm.park.core.model.QrCode
import java.time.Instant

@RunWith(AndroidJUnit4::class)
class DynamicQrTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun `fetched QR token is rendered as an image`() {
        var calls = 0
        compose.setContent {
            ParkTheme {
                DynamicQr("Vé #1", "Đưa mã cho nhân viên", fetch = {
                    calls++
                    Result.success(QrCode("PK1.payload.signature", Instant.now().plusSeconds(60), 60))
                })
            }
        }
        compose.waitUntil(3_000) { calls > 0 }
        compose.onNodeWithTag("qr_image").assertIsDisplayed()
        compose.onNodeWithText("Vé #1").assertIsDisplayed()
    }

    @Test
    fun `fetch failure shows the error message`() {
        compose.setContent {
            ParkTheme {
                DynamicQr("Vé #2", "x", fetch = { Result.failure(IllegalStateException("Chỉ tạo QR trong ngày tham quan")) })
            }
        }
        compose.waitUntil(3_000) {
            compose.onAllNodes(androidx.compose.ui.test.hasText("Chỉ tạo QR trong ngày tham quan")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun `money is formatted in Vietnamese dong`() {
        assertEquals("250.000 ₫", formatVnd(250_000))
    }
}
