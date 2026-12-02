plugins {
    id("park.android.library")
    id("park.android.compose")
}

android {
    namespace = "vn.atbm.park.core.designsystem"
}

dependencies {
    api(project(":core:model"))
    implementation(libs.zxing.core)
    api(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
}
