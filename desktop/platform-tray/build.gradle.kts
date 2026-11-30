plugins {
    id("puklic.jvm-library")
}

dependencies {
    api(projects.shared.platformApi)
    implementation(libs.kermit)
}
