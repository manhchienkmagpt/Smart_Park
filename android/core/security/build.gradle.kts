plugins {
    id("park.android.library")
    id("park.android.hilt")
}

android {
    namespace = "vn.atbm.park.core.security"
}

dependencies {
    implementation(libs.datastore.preferences)
    implementation(libs.kotlinx.coroutines.android)
}
