# Northform tasks. `just` with no argument lists them. Every recipe explains its flags inline.

default:
    @just --list

# One-time: install pinned tools, then generate the Gradle wrapper (writes gradlew + gradle-wrapper.jar).
bootstrap:
    mise install
    gradle wrapper --gradle-version 9.2.0 --distribution-type bin
    ./gradlew --version

# The green bar: pure-module tests on the JVM. Fast, no Xcode.
test:
    ./gradlew :core:jvmTest :engine:jvmTest :gym:jvmTest :diet:jvmTest :replay:jvmTest :persistence:jvmTest

# Kotlin/Native tests in the iOS simulator (the boot-order test lives here, D9).
test-sim:
    ./gradlew :app:iosSimulatorArm64Test :replay:iosSimulatorArm64Test

# The full suite: every JVM test, then the Compose UI, app and replay tests in the iOS simulator. Needs Xcode.
test-all:
    ./gradlew jvmTest :composeApp:iosSimulatorArm64Test :app:iosSimulatorArm64Test :replay:iosSimulatorArm64Test

# Link the iOS framework without Xcode — proves the Kotlin side builds for device.
link:
    ./gradlew :app:linkDebugFrameworkIosArm64

# Regenerate the Xcode project from iosApp/project.yml (the .xcodeproj is gitignored).
project:
    cd iosApp && xcodegen generate

# Open in Xcode. Then: select the Northform scheme + your iPhone 16e, ⌘R.
open: project
    open iosApp/Northform.xcodeproj

# Seam rule (ADR 0001): Swift may reference only the allow-listed Kotlin symbols in tools/check-seam.sh and no platform decision APIs.
check-seam:
    tools/check-seam.sh

# One theme: no colour, text style, corner radius or semantic size spelled out in the UI outside ui/theme/.
check-style:
    tools/check-style.sh

# Everything the phone has about the app (debug-build log file, runs, crash reports) in one folder.
logs:
    tools/pull-device-logs.sh

# Module rule: a module may depend only on the project modules listed for it in tools/module-edges.txt (new edges change that file in the same PR).
check-edges:
    ./gradlew checkModuleEdges

# Every module has a README saying what it owns, what it may import and where new code goes.
check-modules:
    tools/check-modules.sh

# Every cheap structural rule in one go: the Swift seam, the one theme, the module edges and the module READMEs.
check: check-seam check-style check-edges check-modules
