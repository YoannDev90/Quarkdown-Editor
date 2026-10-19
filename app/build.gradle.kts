plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.quarkdown.android"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.quarkdown.android"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"

        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
    }

    ndkVersion = "27.0.12077973"

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        // VERSION_NAME pour l'écran « À propos » des réglages.
        buildConfig = true
    }

    testOptions {
        unitTests {
            // Assets (html-runtime, qd-docs, demo) accessibles aux tests Robolectric.
            isIncludeAndroidResources = true
        }
    }

    // Les jars Quarkdown embarquent des META-INF de licence identiques en chemin
    // mais différents en contenu : sans exclusion, mergeDebugJavaResource échoue.
    packaging {
        resources {
            excludes += setOf(
                "META-INF/LICENSE",
                "META-INF/LICENSE.txt",
                "META-INF/LICENSE.md",
                "META-INF/NOTICE",
                "META-INF/NOTICE.txt",
                "META-INF/NOTICE.md",
                "META-INF/DEPENDENCIES",
                "META-INF/INDEX.LIST",
                "about.html",
            )
        }
    }

    sourceSets {
        getByName("main") {
            assets.srcDir(layout.buildDirectory.dir("generated/assets").get().asFile)
        }
    }
}

// Les requêtes tree-sitter viennent du submodule tree-sitter-quarkdown et sont
// copiées dans les assets au build (le nommage inline est adapté côté Android).
val copyTreeSitterQueries by tasks.registering {
    val grammarRoot =
        rootProject.file(
            "app/src/main/cpp/grammars/tree-sitter-quarkdown",
        )
    val outputDir = layout.buildDirectory.dir("generated/assets/queries")

    inputs.dir(grammarRoot.resolve("tree-sitter-quarkdown/queries"))
    inputs.dir(grammarRoot.resolve("tree-sitter-quarkdown-inline/queries"))
    outputs.dir(outputDir)

    doLast {
        val dir = outputDir.get().asFile
        dir.mkdirs()
        grammarRoot.resolve("tree-sitter-quarkdown/queries/highlights.scm")
            .copyTo(dir.resolve("highlights.scm"), overwrite = true)
        grammarRoot.resolve("tree-sitter-quarkdown-inline/queries/highlights.scm")
            .copyTo(dir.resolve("highlights_inline.scm"), overwrite = true)
    }
}

// Le runtime HTML (thèmes, libs tierces, script) est un artefact de build du
// module quarkdown-html du submodule quarkdown-src, pas un code à versionner ici.
val syncHtmlRuntime by tasks.registering(Sync::class) {
    group = "build"
    description = "Copie le runtime HTML compilé de quarkdown-html dans les assets de l'app."

    dependsOn(gradle.includedBuild("quarkdown-src").task(":quarkdown-html:bundleThirdParty"))

    from(rootProject.file("quarkdown-src/quarkdown-html/build/install"))
    into(layout.buildDirectory.dir("generated/assets/html-runtime"))
}

// Le catalogue stdlib du LSP (completions + hover) est la doc Dokka générée par
// quarkdoc, pas un contenu à versionner ici.
val syncQdDocs by tasks.registering(Sync::class) {
    group = "build"
    description = "Copie le catalogue de doc stdlib (quarkdoc) dans les assets de l'app."

    dependsOn(gradle.includedBuild("quarkdown-src").task(":quarkdocGenerate"))

    from(rootProject.file("quarkdown-src/build/docs/quarkdown-stdlib"))
    into(layout.buildDirectory.dir("generated/assets/qd-docs"))
}

tasks.named("preBuild") {
    dependsOn(copyTreeSitterQueries)
    dependsOn(syncHtmlRuntime)
    dependsOn(syncQdDocs)
}

dependencies {
    // Logique pure partagée Android ⇄ desktop (editor/diff/files/document/settings).
    implementation(project(":core"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.documentfile)
    implementation(libs.androidx.datastore.preferences)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.core)
    implementation(libs.compose.ui.tooling)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.ktreesitter.android)

    // Quarkdown : source via includeBuild (settings.gradle.kts), pas de jars dans libs/.
    implementation("com.quarkdown:quarkdown-core")
    implementation("com.quarkdown:quarkdown-stdlib")
    implementation("com.quarkdown:quarkdown-html")
    implementation("com.quarkdown:quarkdown-lsp")
    implementation("com.quarkdown:quarkdown-install-layout-navigator")
    implementation("com.quarkdown:quarkdown-markdown")
    implementation("com.quarkdown:quarkdown-plaintext")
    implementation("com.quarkdown:quarkdown-template")
    implementation("com.quarkdown:quarkdown-interaction")
    implementation("com.quarkdown:quarkdown-quarkdoc-reader")
    // lsp4j n'est pas exposé en api par quarkdown-lsp (implementation).
    implementation("org.eclipse.lsp4j:org.eclipse.lsp4j:1.0.0")

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.kotlinx.coroutines.test)
}
