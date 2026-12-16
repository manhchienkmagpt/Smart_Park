package vn.atbm.park.core.model

enum class ScanAction(val label: String) {
    CHECK_IN("Vào cổng"),
    CHECK_OUT("Ra cổng"),
    RIDE("Vào trò chơi"),
}

data class ScanResult(
    val accepted: Boolean,
    val code: String,
    val message: String,
    val holderName: String?,
    val detail: Map<String, String>,
)
