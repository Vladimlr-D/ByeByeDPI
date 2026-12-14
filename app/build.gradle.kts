import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val snapshotTests = providers.gradleProperty("netevolveUiSnapshots").isPresent
val netevolveRound = providers.gradleProperty("netevolveRound").get().toInt()
val naeAlgorithm = providers.gradleProperty("netevolveAlgorithm").get().toInt()
require(netevolveRound > 0 && naeAlgorithm >= 11)

val abis = setOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64")

android {
    namespace = "io.github.romanvht.byedpi"
    //noinspection GradleDependency
    compileSdk = 36
    buildToolsVersion = "35.0.0"
    ndkVersion = "27.1.12297006"

    defaultConfig {
        applicationId = "io.github.romanvht.byedpi.lab"
        minSdk = 21
        //noinspection OldTargetApi
        targetSdk = 34
        versionCode = 1882
        versionName = "R${netevolveRound}.${versionCode} • N.A.E. ${naeAlgorithm}"
        buildConfigField("int", "NAE_ALGORITHM", naeAlgorithm.toString())

        val sourceCommit = providers.gradleProperty("netevolveSourceCommit").orNull
            ?.takeIf { it.matches(Regex("[a-f0-9]{40}")) }.orEmpty()
        buildConfigField("String", "BENCHMARK_SOURCE_COMMIT", "\"$sourceCommit\"")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ndk {
            abiFilters.addAll(abis)
        }
    }

    if (snapshotTests) {
        testOptions.unitTests.isIncludeAndroidResources = true
        sourceSets.getByName("test").java.srcDir("src/uiSnapshotTest/java")
    }

    buildFeatures {
        buildConfig = true
        viewBinding = true
    }

    buildTypes {
        release {
            buildConfigField("String", "VERSION_NAME",  "\"${defaultConfig.versionName}\"")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            isMinifyEnabled = true
            isShrinkResources = true
        }
        debug {
            buildConfigField("String", "VERSION_NAME",  "\"${defaultConfig.versionName}\"")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_1_8)
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    // https://android.izzysoft.de/articles/named/iod-scan-apkchecks?lang=en#blobs
    dependenciesInfo {
        // Disables dependency metadata when building APKs.
        includeInApk = false
        // Disables dependency metadata when building Android App Bundles.
        includeInBundle = false
    }

    splits {
        abi {
            isEnable = true
            reset()
            include(*abis.toTypedArray())
            isUniversalApk = true
        }
    }
}

dependencies {
    //noinspection GradleDependency
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.fragment:fragment-ktx:1.8.9")
    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.4")
    implementation("androidx.preference:preference-ktx:1.2.1")
    implementation("com.google.android.material:material:1.13.0")
    implementation("com.google.code.gson:gson:2.14.0")
    testImplementation("junit:junit:4.13.2")
    if (snapshotTests) testImplementation("org.robolectric:robolectric:4.15.1")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
}

tasks.register<Exec>("runNdkBuild") {
    group = "build"

    val ndkDir = android.ndkDirectory
    executable = if (System.getProperty("os.name").startsWith("Windows", ignoreCase = true)) {
        "$ndkDir\\ndk-build.cmd"
    } else {
        "$ndkDir/ndk-build"
    }
    setArgs(listOf(
        "NDK_PROJECT_PATH=build/intermediates/ndkBuild",
        "NDK_LIBS_OUT=src/main/jniLibs",
        "APP_BUILD_SCRIPT=src/main/jni/Android.mk",
        "NDK_APPLICATION_MK=src/main/jni/Application.mk"
    ))

    println("Command: $commandLine")
}

tasks.preBuild {
    dependsOn("runNdkBuild")
}

if (snapshotTests) {
    tasks.withType<Test>().configureEach {
        // Multiple Robolectric SDK sandboxes coexist with the bounded 8 MiB
        // import regression. Size the host test JVM, not the Android process.
        maxHeapSize = "1536m"
        maxParallelForks = 1
        systemProperty("robolectric.dependency.repo.url",
            if (System.getenv("NETEVOLVE_CI_MAVEN_MIRROR") == "google")
                "https://maven-central.storage-download.googleapis.com/maven2/"
            else "https://repo.maven.apache.org/maven2")
        systemProperty("netevolve.snapshot.dir", layout.buildDirectory.dir("round2-snapshots").get().asFile.path)
        providers.gradleProperty("netevolveRobolectricSdk").orNull?.let {
            systemProperty("robolectric.offline", "true")
            systemProperty("robolectric.dependency.dir", it)
        }
    }
}
