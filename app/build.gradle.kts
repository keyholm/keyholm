import com.android.build.api.variant.DeviceTestBuilder
import com.android.build.api.variant.HostTestBuilder

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.google.protobuf")
    id("dev.detekt")
}

dependencyLocking {
    lockMode.set(LockMode.STRICT)
}

configurations.configureEach {
    exclude(group = "androidx.appcompat", module = "appcompat")
    // staging is a release-like build with debug signing essentially
    if (isCanBeResolved &&
        !name.startsWith("staging") &&
        (name.endsWith("CompileClasspath") || name.endsWith("RuntimeClasspath"))
    ) {
        resolutionStrategy.activateDependencyLocking()
    }
}

androidComponents {
    beforeVariants(selector().withBuildType("staging")) { variant ->
        variant.hostTests[HostTestBuilder.UNIT_TEST_TYPE]?.enable = false
        variant.deviceTests[DeviceTestBuilder.ANDROID_TEST_TYPE]?.enable = false
        variant.enableLint = false
    }
    onVariants { variant ->
        val apkName =
            if (variant.buildType == "release") "keyholm-unsigned.apk" else "keyholm.apk"
        variant.outputs.forEach { output ->
            (output as? com.android.build.api.variant.impl.VariantOutputImpl)
                ?.outputFileName
                ?.set(apkName)
        }
    }
}

tasks.withType<Test> {
    useJUnitPlatform()
    testLogging {
        events("passed", "skipped", "failed")
    }
}

protobuf {
    protoc {
        artifact = "com.google.protobuf:protoc:4.37.1"
    }
    generateProtoTasks {
        all().forEach { task ->
            task.builtins {
                create("java") {
                    option("lite")
                }
            }
        }
    }
}

android {
    namespace = "app.keyholm"
    compileSdk {
        version =
            release(37) {
                minorApiLevel = 2
            }
    }
    buildToolsVersion = "37.0.0"

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    defaultConfig {
        applicationId = "app.keyholm"
        minSdk = 35
        targetSdk = 37
        versionCode = 15
        versionName = "0.5.0"
        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    androidResources {
        localeFilters += "en"
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = null
        }
        create("staging") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            applicationIdSuffix = ".debug"
            matchingFallbacks += "release"
        }
    }

    sourceSets.named("staging") {
        res.directories += "src/debug/res"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_25
        targetCompatibility = JavaVersion.VERSION_25
    }
    buildFeatures {
        compose = true
    }
    testOptions {
        // Robolectric needs the merged manifest and resources to host Compose content.
        unitTests.isIncludeAndroidResources = true
    }
    packaging {
        jniLibs {
            // AGP's bundled NDK strip tool chokes on this prebuilt native lib
            // (transitive via androidx.core-ktx/Compose UI's PathIterator support).
            keepDebugSymbols.add("**/libandroidx.graphics.path.so")
            // Prebuilt and already stripped; ships via androidx.datastore:datastore.
            keepDebugSymbols.add("**/libdatastore_shared_counter.so")
            // Already stripped by cargo (strip = true in the release profile).
            keepDebugSymbols.add("**/libpxp_crypto.so")
        }
        resources {
            excludes += "google/protobuf/*.proto"
            excludes += "**/*.kotlin_builtins"
        }
    }
    lint {
        disable += "ChromeOsAbiSupport"
        baseline = file("lint-baseline.xml")
        if (providers.gradleProperty("checkDependencyVersions").isPresent) {
            enable += "NewerVersionAvailable"
        } else {
            disable += "GradleDependency"
        }
        warningsAsErrors = true
        abortOnError = true
    }
}

kotlin {
    compilerOptions {
        allWarningsAsErrors = true
    }
}

// Robolectric reflects into JDK internals that JPMS keeps closed by default.
tasks.withType<Test>().configureEach {
    jvmArgs(
        "--enable-native-access=ALL-UNNAMED",
        "--sun-misc-unsafe-memory-access=allow",
        "--add-opens=java.base/java.lang=ALL-UNNAMED",
        "--add-opens=java.base/java.lang.ref=ALL-UNNAMED",
        "--add-opens=java.base/java.io=ALL-UNNAMED",
        "--add-opens=java.base/java.net=ALL-UNNAMED",
        "--add-opens=java.base/java.security=ALL-UNNAMED",
        "--add-opens=java.base/java.text=ALL-UNNAMED",
        "--add-opens=java.base/java.util=ALL-UNNAMED",
        "--add-opens=java.base/jdk.internal.access=ALL-UNNAMED",
    )
}

composeCompiler {
    // com.google.protobuf.ByteString is immutable but the compiler can't tell (external
    // abstract class). This makes classes holding it infer as stable at the class level.
    // It does NOT fix lambda-capture identity comparison - those types still need an
    // explicit @Immutable/@Stable (see PasskeyRecord).
    stabilityConfigurationFiles.add(rootProject.layout.projectDirectory.file("compose_stability.conf"))
}

detekt {
    source.setFrom("src/main/java")
    config.setFrom(rootProject.file("config/detekt/detekt.yml"))
    baseline = rootProject.file("config/detekt/baseline.xml")
    buildUponDefaultConfig = true
    parallel = true
    ignoredBuildTypes.addAll("debug", "staging")
}

tasks.named("check") {
    dependsOn("detektMain")
}

dependencies {
    implementation("androidx.core:core:1.20.0")
    implementation("androidx.activity:activity:1.13.1")
    implementation("androidx.credentials:credentials:1.6.0")
    implementation("androidx.datastore:datastore-preferences:1.3.0")
    implementation("androidx.datastore:datastore:1.3.0")
    implementation("androidx.datastore:datastore-tink:1.3.0")
    implementation("com.google.crypto.tink:tink-android:1.24.0")
    implementation("org.bouncycastle:bcprov-jdk18on:1.87")
    implementation("com.google.protobuf:protobuf-javalite:4.37.1")
    implementation("androidx.biometric:biometric:1.4.0")
    implementation("androidx.biometric:biometric-compose:1.4.0")
    implementation("com.upokecenter:cbor:4.5.6")
    implementation("com.caverock:androidsvg-aar:1.4")
    implementation(project(":publicsuffixlist"))
    implementation(project(":pxp"))

    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-process:2.11.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    debugImplementation("androidx.compose.ui:ui-tooling")

    debugImplementation("androidx.compose.ui:ui-test-manifest")

    implementation("androidx.navigation3:navigation3-runtime:1.2.2")
    implementation("androidx.navigation3:navigation3-ui:1.2.2")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-core:1.13.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    implementation("com.google.zxing:core:3.6.0")
    implementation("co.touchlab:kermit:2.2.1")
    implementation("io.arrow-kt:arrow-core:2.4.0")

    testImplementation(platform("org.junit:junit-bom:6.1.3"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testImplementation("com.google.truth:truth:1.4.5")

    // Robolectric tests (anything touching a real Context) run on JUnit 4 via the
    // vintage engine, alongside the JUnit 5/Jupiter tests above on the same platform runner.
    testImplementation("junit:junit:4.13.2")
    testRuntimeOnly("org.junit.vintage:junit-vintage-engine")
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("androidx.compose.ui:ui-test-junit4")
}
