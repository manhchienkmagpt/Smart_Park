plugins {
    id("park.android.feature")
}

android {
    namespace = "vn.atbm.park.feature.rides"
}

dependencies {
    implementation(project(":core:network"))
    implementation(project(":feature:wallet"))
}
