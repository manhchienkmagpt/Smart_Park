plugins {
    id("park.android.feature")
}

android {
    namespace = "vn.atbm.park.feature.staff"
}

dependencies {
    implementation(libs.androidx.activity.compose)
    implementation(libs.camerax.camera2)
    implementation(libs.camerax.lifecycle)
    implementation(libs.camerax.view)
    implementation(libs.mlkit.barcode)
}

dependencies {
    implementation(project(":core:network"))
}
