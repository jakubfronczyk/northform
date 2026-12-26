// :testSupport — the reducer harness and hand-written-run helpers shared by :run and :replay tests
// (the architecture's test-only module). Depends on :core/:run main; nothing depends on it except
// other modules' test source sets.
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
            api(project(":run"))
            api(libs.kotlinx.coroutines.test) // the one virtual clock for `delay` and the WallClock
            api(kotlin("test")) // the port contracts assert
        }
    }
}
