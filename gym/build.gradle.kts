// :gym — the gym feature's domain: exercises, sets, plans, and the store port it owns. Pure Kotlin over :core.
// Same shape as :engine. A feature module depends on :core only; adapters (:persistence) depend on it, never the reverse.
plugins {
    alias(libs.plugins.kotlinMultiplatform)
}

kotlin {
    jvm()
    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonMain.dependencies {
            api(project(":core"))
            api(libs.kotlinx.coroutines.core)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.turbine)
        }
    }
}
