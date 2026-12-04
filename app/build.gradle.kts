import com.android.build.api.dsl.ApplicationExtension

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.ksp)
    alias(libs.plugins.detekt)
    jacoco
}

// AGP resolves lint separately from the root buildscript classpath. Constrain
// only this tool configuration; application dependency versions stay untouched.
configurations.matching { it.name == "androidLintTool" }.configureEach {
    listOf(
        "org.bouncycastle:bcprov-jdk18on:1.87",
        "org.bouncycastle:bcpkix-jdk18on:1.87",
        "org.bouncycastle:bcutil-jdk18on:1.87",
        "org.apache.commons:commons-lang3:3.22.0",
        "org.apache.httpcomponents:httpclient:4.5.14",
    ).forEach { coordinate ->
        project.dependencies.constraints.add(name, coordinate) {
            because("Patch vulnerable libraries in AGP's isolated lint tool classpath")
        }
    }
}

extensions.configure<ApplicationExtension>("android") {
    namespace = "com.adsamcik.starlitcoffee"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.adsamcik.starlitcoffee"
        minSdk = 26
        targetSdk = 37
        versionCode = 8
        versionName = "1.6.1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Launcher label, overridden per build type. Release resolves the
        // localized app name; debug uses a literal "(Debug)" marker so the
        // suffixed debug app is distinguishable in the launcher.
        manifestPlaceholders["appLabel"] = "@string/app_name"
    }

    // An optional known-signer keystore lets local builds bind to Mindlayer's
    // signature-protected service. Credentials are never stored in the repository.
    val mindlayerKeystore = providers.gradleProperty("starlit.knownSigner.keystore")
        .orElse(providers.environmentVariable("STARLIT_KNOWN_SIGNER_KEYSTORE"))
        .orNull
        ?.let(rootProject::file)
    val mindlayerStorePassword = providers.gradleProperty("starlit.knownSigner.storePassword")
        .orElse(providers.environmentVariable("STARLIT_KNOWN_SIGNER_STORE_PASSWORD"))
        .orNull
    val mindlayerKeyAlias = providers.gradleProperty("starlit.knownSigner.keyAlias")
        .orElse(providers.environmentVariable("STARLIT_KNOWN_SIGNER_KEY_ALIAS"))
        .orNull
    val mindlayerKeyPassword = providers.gradleProperty("starlit.knownSigner.keyPassword")
        .orElse(providers.environmentVariable("STARLIT_KNOWN_SIGNER_KEY_PASSWORD"))
        .orNull
    val hasMindlayerSigning = mindlayerKeystore?.isFile == true &&
        !mindlayerStorePassword.isNullOrBlank() &&
        !mindlayerKeyAlias.isNullOrBlank() &&
        !mindlayerKeyPassword.isNullOrBlank()
    signingConfigs {
        if (hasMindlayerSigning) {
            create("mindlayerKnownCerts") {
                storeFile = mindlayerKeystore
                storePassword = mindlayerStorePassword
                keyAlias = mindlayerKeyAlias
                keyPassword = mindlayerKeyPassword
            }
        }
    }

    buildTypes {
        debug {
            // Distinct package + launcher label so a debug build installs
            // alongside a release build instead of replacing it.
            applicationIdSuffix = ".debug"
            manifestPlaceholders["appLabel"] = "Starlit Coffee (Debug)"
            if (hasMindlayerSigning) {
                signingConfig = signingConfigs.getByName("mindlayerKnownCerts")
            }
        }
        release {
            // AGP 9.3's unified optimizer enables R8 code shrinking,
            // obfuscation, optimization, and optimized resource shrinking.
            optimization {
                enable = true
                keepRules {
                    files.add(project.file("r8-mlkit.pro"))
                }
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    sourceSets {
        // Expose the exported Room schemas to instrumented tests so
        // MigrationTestHelper can create historical databases and validate
        // migrations against the real schema history (not hand-written copies).
        getByName("androidTest").assets.directories.add("$projectDir/schemas")

        // Pure-JVM corpus/scoring harness shared by both unit tests
        // (src/test) and instrumented tests (src/androidTest). Keep it
        // Android-free so the JVM unit tests can exercise the scoring math
        // deterministically while the on-device tests reuse the same logic.
        getByName("test").kotlin.directories.add("src/sharedTest/kotlin")
        getByName("androidTest").kotlin.directories.add("src/sharedTest/kotlin")
    }

    testOptions {
        unitTests {
            isReturnDefaultValues = true
        }
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = true
        lintConfig = file("lint.xml")
        warningsAsErrors = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        freeCompilerArgs.addAll(
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3ExpressiveApi",
        )
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

detekt {
    config.setFrom(files("$rootDir/config/detekt/detekt.yml"))
    buildUponDefaultConfig = true
    allRules = false
}

tasks.withType<Test> {
    configure<JacocoTaskExtension> {
        isIncludeNoLocationClasses = true
        excludes = listOf("jdk.internal.*")
    }
    doFirst {
        extensions.getByType(JacocoTaskExtension::class.java)
            .destinationFile
            ?.parentFile
            ?.mkdirs()
        binaryResultsDirectory.get().asFile.mkdirs()
    }
}

private fun pushSyntheticCoffeeCorpus(adb: String, corpusDir: File) {
    val metadataFiles = corpusDir.listFiles()
        ?.filter { it.isFile && it.name.endsWith(".metadata.json") }
        ?.sortedBy { it.name }
        .orEmpty()
    val images = corpusDir.listFiles()
        ?.filter { it.isFile && it.extension.lowercase() in listOf("webp", "png", "jpg", "jpeg") }
        ?.sortedBy { it.name }
        .orEmpty()
    require(metadataFiles.isNotEmpty() && images.isNotEmpty()) {
        "Synthetic corpus not found at testdata/synthetic-coffee-bag-corpus/ " +
            "(expected *.metadata.json + sibling image files). See testdata/README.md."
    }

    val deviceDir = "/data/local/tmp/coffee-bags"
    fun adb(vararg args: String) {
        val cmd = listOf(adb) + args.toList()
        val proc = ProcessBuilder(cmd).inheritIO().start()
        require(proc.waitFor() == 0) { "adb command failed: ${cmd.joinToString(" ")}" }
    }

    // Clean first so a stale flat-JPEG layout can never mask a broken push.
    adb("shell", "rm", "-rf", deviceDir)
    adb("shell", "mkdir", "-p", deviceDir)
    (metadataFiles + images).forEach { file ->
        adb("push", file.absolutePath, "$deviceDir/${file.name}")
    }
    println("Pushed ${metadataFiles.size} sidecars + ${images.size} images to $deviceDir")
}

// The standalone push also supports bundled OCR-only runs.
tasks.register("pushTestImages") {
    group = "verification"
    description = "Push the synthetic coffee-bag corpus to a connected device/emulator"
    val adbProvider = androidComponents.sdkComponents.adb
    val corpusDir = rootProject.file("testdata/synthetic-coffee-bag-corpus")
    doLast { pushSyntheticCoffeeCorpus(adbProvider.get().asFile.absolutePath, corpusDir) }
}

private fun runRequiredScanInstrumentation(adb: String, testClass: String, vararg extraArgs: String) {
    val instrumentation = "com.adsamcik.starlitcoffee.debug.test/androidx.test.runner.AndroidJUnitRunner"
    val command = listOf(adb, "shell", "am", "instrument", "-w", "-r") + extraArgs.toList() + listOf(
        "-e", "starlit.quality.required", "true",
        "-e", "class", "com.adsamcik.starlitcoffee.benchmark.$testClass",
        instrumentation,
    )
    val process = ProcessBuilder(command).redirectErrorStream(true).start()
    val output = process.inputStream.bufferedReader().use { it.readText() }
    val exitCode = process.waitFor()
    print(output)

    // adb can exit successfully after an assertion failure or an assumption skip.
    val successfulTests = Regex("(?m)^INSTRUMENTATION_STATUS_CODE: 0\\r?$").findAll(output).count()
    val finished = Regex("(?m)^OK \\(1 test\\)\\r?$").containsMatchIn(output)
    check(exitCode == 0 && successfulTests == 1 && finished) {
        "$testClass did not execute one passing test on the selected device. See the instrumentation output above."
    }
}

val validateScanBenchmarkDevice = tasks.register("validateScanBenchmarkDevice") {
    group = "verification"
    description = "Check Mindlayer device eligibility before staging the live scan benchmark"
    dependsOn("installDebug", "installDebugAndroidTest")
    val adbProvider = androidComponents.sdkComponents.adb
    doLast {
        runRequiredScanInstrumentation(adbProvider.get().asFile.absolutePath, "MindlayerBenchmarkDeviceGateTest")
    }
}

// Run the instrumented bag-scan LLM benchmark the RELIABLE way.
//
// `connectedDebugAndroidTest` UNINSTALLS the app after every run, which wipes the
// OCR fixtures the capture step writes to the app's external files dir — so
// running capture and benchmark as two separate `connectedAndroidTest`
// invocations silently loses the fixtures in between (run-as then reports
// "unknown package"). This task installs both APKs ONCE and drives the
// instrumentation directly via `adb am instrument`, so the app — and its
// fixtures — survive across the capture and benchmark passes.
//
//   .\gradlew.bat scanBenchmark                 # text-only: capture OCR fixtures, then benchmark
//   .\gradlew.bat scanBenchmark -PskipCapture   # reuse existing fixtures (prompt-only iteration)
//   .\gradlew.bat scanBenchmark -PfullPipeline  # text->vision->combine, ONE bag per process (curated subset)
//   .\gradlew.bat scanBenchmark -PfullPipeline -PbagIds=scb-001-en-q0,scb-003-cs-q2
//   .\gradlew.bat scanBenchmark -PfullPipeline -PallBags   # every automation-ready bag (slow: ~3-4 min/bag)
//   .\gradlew.bat scanBenchmark -PfullPipeline -PknownVocab # also ground passes with the collection vocabulary
//   .\gradlew.bat scanBenchmark -PfullPipeline -Pstitch     # composite front+back into one image for the vision pass
//   .\gradlew.bat scanBenchmark -PfullPipeline -PselfConsistency=3  # vote the text pass over N samples (text only)
//
// The per-field quality report(s) are pulled to build/reports/scan-benchmark/.
// Full-pipeline mode runs one bag per `am instrument` invocation because the
// on-device vision pass has a hard one-multimodal-inference-per-process budget.
tasks.register("scanBenchmark") {
    group = "verification"
    description = "Install once + run OCR capture and the LLM benchmark via am instrument (no uninstall between runs)"
    dependsOn(validateScanBenchmarkDevice)

    val adbProvider = androidComponents.sdkComponents.adb
    val skipCapture = project.hasProperty("skipCapture")
    val fullPipeline = project.hasProperty("fullPipeline")
    val allBags = project.hasProperty("allBags")
    val knownVocab = project.hasProperty("knownVocab")
    val stitch = project.hasProperty("stitch")
    val selfConsistency = (project.findProperty("selfConsistency") as String?)?.takeIf { it.toIntOrNull() != null }
    val explicitBagIds = (project.findProperty("bagIds") as String?)
        ?.split(",")?.map { it.trim() }?.filter { it.isNotBlank() }
    val corpusDir = rootProject.file("testdata/synthetic-coffee-bag-corpus")
    // Curated spread across languages (en/cs/it/de/fr) and capture tiers (Q0-Q3)
    // for a tractable (~20-30 min) full-pipeline run; override with -PbagIds / -PallBags.
    val curatedSubset = listOf(
        "scb-001-en-q0", "scb-003-cs-q2", "scb-004-it-q3",
        "scb-007-de-q0", "scb-013-fr-q1", "scb-021-en-q3",
    )
    val reportOut = layout.buildDirectory.dir("reports/scan-benchmark")

    doLast {
        val adb = adbProvider.get().asFile.absolutePath
        pushSyntheticCoffeeCorpus(adb, corpusDir)
        val appId = "com.adsamcik.starlitcoffee.debug"
        val deviceFixturesDir = "/sdcard/Android/data/$appId/files/coffee-bags-fixtures"

        fun adb(vararg args: String, allowFailure: Boolean = false): Int {
            val cmd = listOf(adb) + args.toList()
            val code = ProcessBuilder(cmd).inheritIO().start().waitFor()
            require(allowFailure || code == 0) { "adb command failed: ${cmd.joinToString(" ")}" }
            return code
        }

        fun instrument(testClass: String, vararg extraArgs: String) {
            runRequiredScanInstrumentation(adb, testClass, *extraArgs)
        }

        // Let the on-device Mindlayer AI service run unattended (debug builds
        // expose an auto-accept receiver). Harmless no-op if already enabled.
        // Broadcast to BOTH the pre-rename and post-rename service package
        // names (mirrors the AndroidManifest <queries> dual-package fix):
        // the SDK's actual bound component depends on which Mindlayer build
        // is installed, and targeting only one name silently no-ops against
        // the other, leaving fresh consent ungranted with no visible error.
        listOf("com.adsamcik.mindlayer.service.debug", "com.adsamcik.mindlayer.debug").forEach { pkg ->
            adb(
                "shell", "am", "broadcast", "-n",
                "$pkg/com.adsamcik.mindlayer.service.security.DebugAutoAcceptReceiver",
                "-a", "com.adsamcik.mindlayer.debug.SET_AUTO_ACCEPT", "--ez", "enabled", "true",
                allowFailure = true,
            )
        }

        if (skipCapture) {
            println("scanBenchmark: -PskipCapture set — reusing existing OCR fixtures")
        } else {
            println("scanBenchmark: capturing OCR fixtures (OcrFixtureCaptureTest)…")
            instrument("OcrFixtureCaptureTest")
        }

        val outDir = reportOut.get().asFile.apply { mkdirs() }
        fun pull(baseName: String) = listOf("txt", "json").forEach { ext ->
            adb("pull", "$deviceFixturesDir/$baseName.$ext", "${outDir.absolutePath}/$baseName.$ext", allowFailure = true)
        }

        if (fullPipeline) {
            val bagIds = when {
                explicitBagIds != null -> explicitBagIds
                allBags -> corpusDir.listFiles()
                    ?.filter { it.isFile && it.name.endsWith(".metadata.json") }
                    ?.map { it.name.substringBefore('_') }
                    ?.sorted().orEmpty()
                else -> curatedSubset
            }
            require(bagIds.isNotEmpty()) { "No bag ids resolved for the full-pipeline run." }

            // Fresh accumulator: each per-bag process appends one JSONL line.
            adb("shell", "rm", "-f", "$deviceFixturesDir/full-pipeline-records.jsonl", allowFailure = true)
            println("scanBenchmark: full pipeline over ${bagIds.size} bag(s), one process each (vision budget is per-process)…")
            bagIds.forEachIndexed { index, bagId ->
                println("  [${index + 1}/${bagIds.size}] $bagId")
                val extra = buildList {
                    add("-e"); add("bagId"); add(bagId)
                    if (knownVocab) { add("-e"); add("knownVocab"); add("true") }
                    if (stitch) { add("-e"); add("stitch"); add("true") }
                    if (selfConsistency != null) { add("-e"); add("selfConsistency"); add(selfConsistency) }
                }
                instrument("FullPipelineBenchmarkTest", *extra.toTypedArray())
            }
            println("scanBenchmark: aggregating full-pipeline records…")
            instrument("FullPipelineAggregateTest")

            pull("full-pipeline-text-only")
            pull("full-pipeline-combined")
            adb(
                "pull", "$deviceFixturesDir/full-pipeline-delta.txt",
                "${outDir.absolutePath}/full-pipeline-delta.txt", allowFailure = true,
            )
            println("scanBenchmark: full-pipeline reports pulled to $outDir")
        } else {
            println("scanBenchmark: running text-only LLM benchmark (LlmCorpusBenchmarkTest)…")
            instrument("LlmCorpusBenchmarkTest")
            pull("llm-fixture-quality-report")
            println("scanBenchmark: report pulled to $outDir")
        }
    }
}

tasks.register("verifyReleaseOptimization") {
    group = "verification"
    description = "Build the release APK and verify R8 code/resource optimization artifacts"
    dependsOn("assembleRelease")

    doLast {
        val apk = layout.buildDirectory
            .file("outputs/apk/release/app-release-unsigned.apk")
            .get()
            .asFile
        val reportDirectory = layout.buildDirectory
            .dir("outputs/mapping/release")
            .get()
            .asFile
        val requiredReports = listOf(
            reportDirectory.resolve("configuration.txt"),
            reportDirectory.resolve("mapping.txt"),
            reportDirectory.resolve("resources.txt"),
            reportDirectory.resolve("usage.txt"),
        )
        val missingArtifacts = (listOf(apk) + requiredReports)
            .filterNot { it.isFile && it.length() > 0L }
        check(missingArtifacts.isEmpty()) {
            "Release optimization did not produce: " +
                missingArtifacts.joinToString { it.relativeTo(projectDir).path }
        }

        val obfuscatedClasses = requiredReports
            .first { it.name == "mapping.txt" }
            .useLines { lines ->
                lines.count { line ->
                    if (line.startsWith(' ') || !line.endsWith(':') || " -> " !in line) {
                        false
                    } else {
                        val (original, optimized) = line.dropLast(1).split(" -> ", limit = 2)
                        original != optimized
                    }
                }
            }
        check(obfuscatedClasses > 0) {
            "R8 mapping contains no renamed classes; release obfuscation is not active"
        }

        val apkSizeMiB = apk.length().toDouble() / (1024.0 * 1024.0)
        println("Verified optimized release: %.2f MiB, %,d obfuscated classes".format(apkSizeMiB, obfuscatedClasses))
    }
}

dependencies {
    // Compose BOM
    val composeBom = platform(libs.compose.bom)
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)
    implementation(libs.compose.animation)

    // AndroidX
    implementation(libs.core.ktx)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.ktx)
    implementation(libs.lifecycle.process)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.compose)

    // Navigation
    implementation(libs.navigation.compose)

    // DataStore
    implementation(libs.datastore.preferences)

    // EXIF metadata
    implementation(libs.exifinterface)

    // Room
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    // ML Kit Barcode Scanning
    implementation(libs.mlkit.barcode)
    // Bundled deterministic OCR keeps basic label recognition available when
    // Mindlayer is absent, unsupported, not authorized, or still being set up.
    // Mindlayer remains the preferred OCR/enrichment path when enabled.
    implementation(libs.mlkit.text.recognition)

    // OpenCV (image preprocessing for OCR)
    implementation(libs.opencv)

    // CameraX
    implementation(libs.camera.core)
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.view)

    // Coroutines
    implementation(libs.coroutines.android)

    // WorkManager (durable background extraction)
    implementation(libs.work.runtime.ktx)

    // Serialization
    implementation(libs.kotlinx.serialization.json)

    // Mindlayer on-device LLM SDK
    implementation(libs.mindlayer.sdk)

    // Tracebox owns production logging, failure capture, local diagnostics,
    // and the reviewed share/save flow. Native capture stays an explicit opt-in.
    implementation(libs.tracebox.runtime)
    implementation(libs.tracebox.native)
    implementation(libs.tracebox.ui.compose)
    coreLibraryDesugaring(libs.desugar.jdk.libs.nio)

    // Testing
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
    androidTestImplementation(libs.room.testing)
    androidTestImplementation(libs.junit.ext)
    androidTestImplementation(libs.espresso.core)
    androidTestImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.tooling)
    debugImplementation(libs.compose.ui.test.manifest)
}
