package vn.atbm.park.core.security

import android.os.Build
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Tín hiệu thiết bị đã root — chỉ là tín hiệu rủi ro để cảnh báo, không phải rào chắn tuyệt đối
 * (skill root-jailbreak-detection). Mọi quyết định bảo mật thật vẫn nằm ở server.
 */
interface DeviceIntegrity {
    fun looksRooted(): Boolean
}

@Singleton
internal class HeuristicDeviceIntegrity @Inject constructor() : DeviceIntegrity {
    override fun looksRooted(): Boolean {
        if (Build.TAGS?.contains("test-keys") == true) return true
        return SU_PATHS.any { File(it).exists() }
    }

    private companion object {
        val SU_PATHS = listOf(
            "/system/bin/su", "/system/xbin/su", "/sbin/su", "/system/app/Superuser.apk",
            "/data/local/xbin/su", "/data/local/bin/su", "/system/sd/xbin/su",
        )
    }
}
