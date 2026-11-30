plugins {
    id("puklic.jvm-library")
}

dependencies {
    implementation(projects.shared.platformApi)
    implementation(projects.desktop.platformTray)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kermit)
    // StatusNotifierItem tray (org.kde.StatusNotifierItem + com.canonical.dbusmenu) over the session bus.
    implementation(libs.dbus.java.core)
    implementation(libs.dbus.java.transport.jnr.unixsocket)
    testImplementation(libs.kotest.assertions.core)
    testImplementation(libs.kotest.runner.junit5)
    testImplementation(libs.kotlinx.coroutines.test)
}
