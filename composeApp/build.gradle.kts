import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.compose.ExperimentalComposeLibrary

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.jetbrainsCompose)
    alias(libs.plugins.composeCompiler)

    alias(libs.plugins.sqldelight)

    alias(libs.plugins.kotlinx.serialization)
}

val webViewerGenDir = layout.buildDirectory.dir("generated/webviewer/kotlin")

kotlin {
    androidTarget {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11)
        }
    }

    jvm("desktop")

    listOf(
        iosArm64(),
        iosSimulatorArm64()
    ).forEach { iosTarget ->
        iosTarget.binaries {
            framework {
                baseName = "ComposeApp"
                isStatic = true
            }

            //extraSpecAttributes["resources"] = "['src/commonMain/resources/**']"
        }
    }

    sourceSets {
        //val desktopMain by getting

        iosMain.dependencies {
            implementation(libs.sqldelight.driver.native)
            // CIO can't do TLS on Kotlin/Native; Darwin uses NSURLSession.
            implementation(libs.ktor.client.darwin)
        }


        androidMain {
            dependencies {
                implementation(libs.compose.ui)
                implementation(libs.compose.ui.tooling.preview)
                implementation(libs.androidx.activity.compose)
                implementation(libs.koin.android)
                // Android Database Driver
                implementation(libs.sqldelight.driver.android)
            }
        }

        val desktopMain by getting {
            dependencies {
                implementation(compose.desktop.currentOs)
                // appdirs has no iOS targets; only used by desktop main.kt
                implementation(libs.appdirs)

                // `-PallDesktopPlatforms` bundles the native UI libraries of every OS, so the
                // uber JAR (packageUberJarForCurrentOS) runs on Linux, Windows and macOS.
                if (project.hasProperty("allDesktopPlatforms")) {
                    implementation(compose.desktop.linux_x64)
                    implementation(compose.desktop.linux_arm64)
                    implementation(compose.desktop.windows_x64)
                    implementation(compose.desktop.macos_x64)
                    implementation(compose.desktop.macos_arm64)
                }

                // Provides Dispatchers.Main (Swing event thread) required by
                // androidx.lifecycle viewModelScope on desktop.
                implementation(libs.kotlinx.coroutines.swing)

                // Sqldeight Desktop Driver
                implementation(libs.sqldelight.driver.sqlite)

                // mDNS discovery for multi-device sync
                implementation(libs.jmdns)
            }
        }

        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }

        commonMain {
            kotlin.srcDir(webViewerGenDir)
        }

        commonMain.dependencies {
            api(project(":syncProtocol"))
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            // Material icons are no longer bundled with compose.material since CMP 1.11
            implementation(compose.materialIconsExtended)
            @OptIn(ExperimentalComposeLibrary::class)
            implementation(compose.components.resources)

            implementation(libs.qrose)

            // Sqldelight coroutines extension
            implementation(libs.sqldelight.coroutines)


            implementation(libs.kotlinx.coroutines)
            api(libs.koin)
            implementation(libs.koin.compose)

            implementation(libs.ksoup)
            implementation(libs.ksoup.network)

            implementation(libs.kotlinx.serialization)

            // JetBrains Compose Multiplatform navigation + lifecycle (replaces precompose)
            implementation(libs.navigation.compose)
            implementation(libs.lifecycle.viewmodel)
            implementation(libs.lifecycle.viewmodel.compose)
            implementation(libs.lifecycle.runtime.compose)

            // Logging
            api(libs.logging)

            // Datetime
            api(libs.kotlinx.datetime)

            // Ktor
            implementation(libs.ktor.client)
            implementation(libs.ktor.client.cio)
            implementation(libs.ktor.client.serialization.json)
            implementation(libs.ktor.client.content.negotiation)
            implementation(libs.ktor.server.core)
            implementation(libs.ktor.server.cio)
            implementation(libs.ktor.server.websockets)
        }
    }
}

android {
    namespace = "de.libf.kordbook"
    compileSdk = libs.versions.android.compileSdk.get().toInt()

    sourceSets["main"].manifest.srcFile("src/androidMain/AndroidManifest.xml")
    sourceSets["main"].res.srcDirs("src/androidMain/res")
    sourceSets["main"].resources.srcDirs("src/commonMain/resources")

    defaultConfig {
        applicationId = "de.libf.kordbook"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        versionCode = 1
        versionName = "1.0"
    }
    buildFeatures {
        compose = true
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    dependencies {
        debugImplementation(libs.compose.ui.tooling)
    }
}

compose.desktop {
    application {
        mainClass = "MainKt"

        nativeDistributions {
            modules("java.sql")

            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
            packageName = "KordBook"
            packageVersion = "1.2.0"

            macOS {
                iconFile.set(project.file("icons/macos.icns"))
            }
            windows {
                iconFile.set(project.file("icons/windows.ico"))
            }
            linux {
                iconFile.set(project.file("icons/linux.png"))
            }
        }
    }
}

compose.resources {
    publicResClass = true
    packageOfResClass = "de.libf.kordbook.resources"
    generateResClass = always
}

sqldelight {
    databases {
        create("ChordsDatabase") {
            packageName = "de.libf.kordbook.data"
        }
    }
}

// Embeds the web viewer (index.html + viewer.js) into a Kotlin source so the master can serve it.
abstract class GenerateWebViewerAssets : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val distDir: DirectoryProperty

    @get:OutputDirectory
    abstract val outDir: DirectoryProperty

    private fun literal(text: String): String {
        val chunks = text.chunked(20000).joinToString(",\n        ") { chunk ->
            val sb = StringBuilder("\"")
            for (c in chunk) when (c) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '$' -> sb.append("\\$")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (c.code < 32 || c.code > 126) sb.append("\\u%04x".format(c.code)) else sb.append(c)
            }
            sb.append('"').toString()
        }
        return "listOf(\n        $chunks\n    ).joinToString(\"\")"
    }

    @TaskAction
    fun generate() {
        val dir = distDir.get().asFile
        val html = dir.resolve("index.html").readText()
        val js = dir.resolve("viewer.js").readText()
        val target = outDir.get().asFile.resolve("de/libf/kordbook/data/sync")
        target.mkdirs()
        target.resolve("WebViewerAssets.kt").writeText(
            "package de.libf.kordbook.data.sync\n\n" +
                "internal object WebViewerAssets {\n" +
                "    val indexHtml: String = ${literal(html)}\n\n" +
                "    val viewerJs: String = ${literal(js)}\n" +
                "}\n"
        )
    }
}

val generateWebViewerAssets = tasks.register<GenerateWebViewerAssets>("generateWebViewerAssets") {
    val dist = project(":webViewer").tasks.named("jsBrowserDistribution")
    dependsOn(dist)
    distDir.set(project(":webViewer").layout.buildDirectory.dir("dist/js/productionExecutable"))
    outDir.set(webViewerGenDir)
}

// Every task reading commonMain sources (Kotlin compiles of all targets, source jars, ...) needs the generated file.
tasks.matching {
    it.name != "generateWebViewerAssets" &&
        ((it.name.startsWith("compile") && it.name.contains("Kotlin")) || it.name.contains("ourcesJar"))
}.configureEach { dependsOn(generateWebViewerAssets) }
