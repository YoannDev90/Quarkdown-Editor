pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

// ---------------------------------------------------------------------------
// Quarkdown en source (pas de jars pré-compilés).
// Submodule git piné sur le merge de la PR ICU Android (iamgio/quarkdown#737).
// ---------------------------------------------------------------------------
val quarkdownDir = file("quarkdown-src")

if (!quarkdownDir.resolve("settings.gradle.kts").isFile) {
    throw GradleException(
        "quarkdown-src est absent ou vide.\n" +
            "Initialise le submodule : git submodule update --init quarkdown-src",
    )
}

includeBuild(quarkdownDir.path) {
    dependencySubstitution {
        val modules = listOf(
            "quarkdown-core",
            "quarkdown-stdlib",
            "quarkdown-html",
            "quarkdown-lsp",
            "quarkdown-install-layout-navigator",
            "quarkdown-markdown",
            "quarkdown-plaintext",
            "quarkdown-template",
            "quarkdown-interaction",
            "quarkdown-quarkdoc-reader",
        )
        for (name in modules) {
            substitute(module("com.quarkdown:$name")).using(project(":$name"))
            substitute(module("com.quarkdown:${name}-jvm")).using(project(":$name"))
        }
    }
}

rootProject.name = "Quarkdown"
include(":core")
include(":app")
include(":desktop")
