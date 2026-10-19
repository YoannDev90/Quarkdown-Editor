import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

// JavaFX publie ses natives dans des jars classifier par plateforme.
val javafxClassifier = run {
    val osName = System.getProperty("os.name").lowercase()
    val osArch = System.getProperty("os.arch").lowercase()
    val os =
        when {
            osName.startsWith("win") -> "win"
            osName.startsWith("mac") || osName.startsWith("darwin") -> "mac"
            else -> "linux"
        }
    val arm = osArch == "aarch64" || osArch == "arm64"
    if (arm) "$os-aarch64" else os
}

// Meme runtime HTML que :app (themes, KaTeX, highlight.js), copie par Gradle.
val syncHtmlRuntime by tasks.registering(Sync::class) {
    group = "build"
    description = "Copie le runtime HTML de quarkdown-html pour le rendu desktop."
    dependsOn(gradle.includedBuild("quarkdown-src").task(":quarkdown-html:bundleThirdParty"))
    from(rootProject.file("quarkdown-src/quarkdown-html/build/install"))
    into(layout.buildDirectory.dir("install/lib/html"))
}

// Meme demo que :app (source unique : app/src/main/assets), embarque dans le jar
// puis extrait au premier lancement vers ~/.quarkdown/documents (cf. Main.kt).
val syncDemoAssets by tasks.registering(Sync::class) {
    group = "build"
    description = "Copie le demo depuis :app vers les ressources desktop."
    from(rootProject.file("app/src/main/assets"))
    into(layout.buildDirectory.dir("generated/demoAssets"))
}

kotlin {
    jvm("desktop") {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    sourceSets {
        val desktopMain by getting {
            resources.srcDir(layout.buildDirectory.dir("generated/demoAssets"))

            dependencies {
                implementation(project(":core"))
                implementation(compose.desktop.currentOs)
                implementation(libs.compose.multiplatform.material3)
                implementation(libs.kotlinx.coroutines.core)

                // JavaFX WebView : rendu du HTML compile dans l'apercu.
                val javafxVersion = libs.versions.javafx.get()
                for (module in listOf("base", "graphics", "controls", "media", "swing", "web")) {
                    implementation("org.openjfx:javafx-$module:$javafxVersion:$javafxClassifier")
                }

                // Moteur Quarkdown (version ignoree : includeBuild substitue les modules).
                implementation("com.quarkdown:quarkdown-core")
                implementation("com.quarkdown:quarkdown-stdlib")
                implementation("com.quarkdown:quarkdown-html")
                implementation("com.quarkdown:quarkdown-install-layout-navigator")
                implementation("com.quarkdown:quarkdown-markdown")
                implementation("com.quarkdown:quarkdown-plaintext")
                implementation("com.quarkdown:quarkdown-template")
                implementation("com.quarkdown:quarkdown-interaction")
                implementation("com.quarkdown:quarkdown-quarkdoc-reader")
            }
        }
    }
}

compose.desktop {
    application {
        mainClass = "dev.quarkdown.editor.desktop.MainKt"

        nativeDistributions {
            packageName = "Quarkdown"
            packageVersion = "1.0.0"
            description = "Editeur Quarkdown"
            vendor = "Quarkdown"
        }
    }
}

// Property read by QdCompiler: the HTML bundle synced by syncHtmlRuntime.
// The Compose plugin creates these tasks after script evaluation, hence matching/configureEach.
tasks.matching { it.name == "run" || it.name == "desktopJar" }.configureEach {
    dependsOn(syncHtmlRuntime)
}

// Les ressources du demo doivent etre copiees avant leur traitement.
tasks.matching { it.name == "desktopProcessResources" }.configureEach {
    dependsOn(syncDemoAssets)
}
