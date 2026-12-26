// :adapters — the platform "hands". iOS-only in the spike; androidMain later.
// Depends on :core/:run, never on :composeApp. No JVM target: nothing here is unit-testable off-device.
plugins {
    alias(libs.plugins.kotlinMultiplatform)
}

kotlin {
    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonMain.dependencies {
            api(project(":core"))
            api(project(":run"))
            api(libs.kotlinx.coroutines.core)
        }
    }
}
