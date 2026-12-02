package vn.atbm.park.core.model

enum class ScanAction(val label: String) {
    CHECK_IN("Check-in cổng"),
    CHECK_OUT("Check-out cổng"),
    RIDE("Vào trò chơi"),
}

data class ScanResult(
    val accepted: Boolean,
    val code: String,
    val message: String,
    val holderName: String?,
    val detail: Map<String, String>,
)
