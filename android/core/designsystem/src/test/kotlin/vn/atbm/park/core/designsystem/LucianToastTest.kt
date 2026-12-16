package vn.atbm.park.core.designsystem

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import vn.atbm.park.core.designsystem.component.LucianToastHost
import vn.atbm.park.core.designsystem.component.showLucianToast
import vn.atbm.park.core.designsystem.theme.ParkTheme

@RunWith(AndroidJUnit4::class)
class LucianToastTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun `popup toast renders message, handles undo morph, and closes on x click`() {
        var actionTriggered = false
        compose.setContent {
            val host = remember { SnackbarHostState() }
            LaunchedEffect(Unit) {
                host.showLucianToast(
                    message = "Đã lưu thay đổi",
                    actionLabel = "Hoàn tác",
                    undoneMessage = "Đã hoàn tác",
                    onAction = { actionTriggered = true },
                )
            }
            ParkTheme(darkTheme = true) {
                LucianToastHost(host)
            }
        }

        compose.onNodeWithText("Đã lưu thay đổi").assertIsDisplayed()
        compose.onNodeWithText("Hoàn tác").assertIsDisplayed().performClick()
        assertTrue(actionTriggered)
        compose.onNodeWithText("Đã hoàn tác").assertIsDisplayed()

        compose.onNodeWithContentDescription("Đóng thông báo").performClick()
        compose.mainClock.advanceTimeBy(400)
        compose.onNodeWithText("Đã hoàn tác").assertDoesNotExist()
    }
}
