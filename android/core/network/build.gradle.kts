import java.util.Properties

plugins {
    id("park.android.library")
    id("park.android.hilt")
    alias(libs.plugins.kotlin.serialization)
}

val localProps = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use(::load)
}
val baseUrl: String = if (providers.gradleProperty("parkDemo").orNull == "true")
    "https://10.0.2.2:18443/"
else localProps.getProperty("park.baseUrl")
    ?: providers.gradleProperty("park.baseUrl").get()

android {
    namespace = "vn.atbm.park.core.network"
    buildFeatures { buildConfig = true }
    defaultConfig {
        require(baseUrl.startsWith("https://")) { "park.baseUrl phải dùng HTTPS" }
        buildConfigField("String", "BASE_URL", "\"$baseUrl\"")
    }
}

// CA nội bộ do service `init` sinh ra (infra/certs/ca.crt) được đóng gói vào app để
// OkHttp CHỈ tin chuỗi chứng chỉ của backend dự án (CA pinning).
val copyParkCa by tasks.registering(Copy::class) {
    val ca = rootProject.file("../infra/certs/ca.crt")
    doFirst {
        require(ca.exists()) {
            "Không thấy ${ca.path}. Chạy `docker compose up -d` ở thư mục gốc để sinh chứng chỉ."
        }
    }
    from(ca)
    into(layout.projectDirectory.dir("src/main/res/raw"))
    rename { "park_ca.pem" }
}
tasks.named("preBuild") { dependsOn(copyParkCa) }

dependencies {
    implementation(project(":core:security"))
    implementation(libs.datastore.preferences)
    api(libs.retrofit)
    implementation(libs.retrofit.kotlinx.serialization)
    api(libs.okhttp)
    implementation(libs.okhttp.logging)
    api(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    testImplementation(libs.okhttp.mockwebserver)
}
