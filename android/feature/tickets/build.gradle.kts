plugins {
    id("park.android.feature")
}

android {
    namespace = "vn.atbm.park.feature.tickets"
}

dependencies {
    implementation(project(":core:network"))
    implementation(project(":feature:wallet"))
}
