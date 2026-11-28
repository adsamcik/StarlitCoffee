import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import org.gradle.process.CommandLineArgumentProvider

buildscript {
    dependencies {
        constraints {
            // AGP's transitive tooling dependencies need security fixes. Keep
            // these constraints on the build classpath, outside the app graph.
            add("classpath", "org.bouncycastle:bcprov-jdk18on:1.87") {
                because("Fix GHSA-9pwp-9qqc-pr26, GHSA-qp49-qgx5-5m26 and GHSA-c3fc-8qff-9hwx")
            }
            add("classpath", "org.bouncycastle:bcpkix-jdk18on:1.87") {
                because("Fix GHSA-wg6q-6289-32hp and align Bouncy Castle modules")
            }
            add("classpath", "org.bouncycastle:bcutil-jdk18on:1.87") {
                because("Keep Bouncy Castle utility and provider modules at the same version")
            }
            add("classpath", "org.bitbucket.b_c:jose4j:0.9.7") {
                because("Fix compressed JWE denial of service, GHSA-3677-xxcr-wjqv")
            }
            add("classpath", "org.jdom:jdom2:2.0.6.1") {
                because("Fix XML external entity injection, GHSA-2363-cqg2-863c")
            }
            add("classpath", "org.apache.commons:commons-lang3:3.22.0") {
                because("Fix uncontrolled recursion, GHSA-j288-q9x7-2f5v")
            }
        }
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.compose.compiler) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.detekt) apply false
}

// Reuse AGP's bundletool and runtime dependencies for an offline local check.
val bundletoolClasspath = buildscript.configurations.named("classpath")
val releaseBundle = project(":app").layout.buildDirectory.file("outputs/bundle/release/app-release.aab")
val localReleaseApks = layout.buildDirectory.file("outputs/play-local/starlit-coffee-release-local-debug.apks")

val validateReleaseBundle by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "Validate the unsigned release App Bundle with bundletool."
    dependsOn(":app:bundleRelease")
    classpath(bundletoolClasspath)
    mainClass.set("com.android.tools.build.bundletool.BundleToolMain")
    inputs.file(releaseBundle)
    argumentProviders.add(CommandLineArgumentProvider {
        listOf("validate", "--bundle=${releaseBundle.get().asFile.absolutePath}")
    })
}

val buildLocalReleaseApks by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "Build a debug-signed APK set for local testing of the release App Bundle."
    dependsOn(validateReleaseBundle)
    classpath(bundletoolClasspath)
    mainClass.set("com.android.tools.build.bundletool.BundleToolMain")
    inputs.file(releaseBundle)
    // The local debug signer can change outside Gradle.
    doFirst { localReleaseApks.get().asFile.parentFile.mkdirs() }
}

project(":app").run {
    plugins.withId("com.android.application") {
        val aapt2 = extensions.getByType<ApplicationAndroidComponentsExtension>()
            .sdkComponents.aapt2.flatMap { it.executable }
        buildLocalReleaseApks.configure {
            inputs.file(aapt2)
            argumentProviders.add(CommandLineArgumentProvider {
                listOf(
                    "build-apks",
                    "--bundle=${releaseBundle.get().asFile.absolutePath}",
                    "--output=${localReleaseApks.get().asFile.absolutePath}",
                    "--aapt2=${aapt2.get().asFile.absolutePath}",
                    "--overwrite",
                )
            })
        }
    }
}

// Check the exact published versions using the same credentials as dependency
// resolution. No cached/local artifacts can hide missing registry access.
val packageCredentialSource = extra["githubPackagesCredentialSource"] as String
@Suppress("UNCHECKED_CAST")
val packageRepositories = extra["githubPackageRepositories"] as List<List<String>>
val packageAuthChecks = listOf(
    Triple("MindlayerGitHubPackages", "com/adsamcik/mindlayer/sdk", libs.versions.mindlayer.get()),
    Triple("TraceboxGitHubPackages", "io/github/tracebox/tracebox", libs.versions.tracebox.get()),
).map { (repositoryName, artifactPath, version) ->
    val (_, repositoryUrl, username, token) = packageRepositories.single { it.first() == repositoryName }
    val artifactName = artifactPath.substringAfterLast('/')
    listOf(
        repositoryName.removeSuffix("GitHubPackages"),
        "$repositoryUrl/$artifactPath/$version/$artifactName-$version.pom",
        username,
        token,
    )
}

tasks.register("checkGitHubPackagesAuth") {
    group = "verification"
    description = "Verify access to the configured Mindlayer and Tracebox package versions."
    notCompatibleWithConfigurationCache("Authentication is checked live, using current credentials.")
    doLast {
        logger.lifecycle("GitHub Packages credential source: $packageCredentialSource")
        val failures = mutableListOf<String>()
        for ((name, endpoint, username, token) in packageAuthChecks) {
            if (token.isBlank()) {
                failures.add("$name: no credential. Run .\\scripts\\setup-github-packages.ps1; " +
                    "check that Gradle can find gh and access its credential store.")
                continue
            }
            val connection = java.net.URI(endpoint).toURL().openConnection() as java.net.HttpURLConnection
            try {
                connection.requestMethod = "HEAD"
                connection.connectTimeout = 10_000
                connection.readTimeout = 10_000
                connection.instanceFollowRedirects = false
                val basic = java.util.Base64.getEncoder().encodeToString("$username:$token".toByteArray(Charsets.UTF_8))
                connection.setRequestProperty("Authorization", "Basic $basic")
                val status = connection.responseCode
                if (status == 200) {
                    logger.lifecycle("$name: package access verified (HTTP 200)")
                } else {
                    val recovery = when (status) {
                        401 -> "Credential rejected. Use a classic token with read:packages. " +
                            "Replace/remove an explicit GH_TOKEN or GITHUB_TOKEN override if it is stale; " +
                            "for GitHub CLI run gh auth refresh --hostname github.com --scopes read:packages."
                        403 -> "Credential lacks package access. Check read:packages, repository access, " +
                            "and organization SSO; CI tokens must have access to both dependency repositories."
                        404 -> "Version is missing or inaccessible. Check the package version, GITHUB_OWNER, and account access."
                        else -> "Registry request failed. Check connectivity and GitHub Packages availability."
                    }
                    failures.add("$name: HTTP $status. $recovery")
                }
            } catch (_: java.io.IOException) {
                failures.add("$name: could not reach GitHub Packages. Check network/proxy settings and retry.")
            } finally {
                connection.disconnect()
            }
        }
        if (failures.isNotEmpty()) throw GradleException(failures.joinToString("\n"))
    }
}
