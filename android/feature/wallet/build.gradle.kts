plugins {
    id("park.android.feature")
}

android {
    namespace = "vn.atbm.park.feature.wallet"
}

dependencies {
    implementation(project(":core:network"))
}
