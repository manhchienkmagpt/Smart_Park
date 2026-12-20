plugins {
    id("park.android.feature")
}

android {
    namespace = "vn.atbm.park.feature.staff"
}

dependencies {
    implementation(libs.androidx.activity.compose)
    implementation(project(":core:network"))
}
