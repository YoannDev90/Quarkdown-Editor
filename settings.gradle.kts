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
// Checkout piné sur le merge de la PR ICU Android (main), puis includeBuild.
// ---------------------------------------------------------------------------
// e54eb61 = merge de iamgio/quarkdown#737 (escape } pour ICU Android).
val quarkdownRef = "e54eb619260a1239b3079e928d588674f7aec6ff"
val quarkdownDir = file("quarkdown-src")

if (!quarkdownDir.resolve("settings.gradle.kts").isFile) {
    quarkdownDir.deleteRecursively()
    val commands = listOf(
        listOf("git", "init", quarkdownDir.absolutePath),
        listOf("git", "-C", quarkdownDir.absolutePath, "remote", "add", "origin", "https://github.com/iamgio/quarkdown.git"),
        listOf("git", "-C", quarkdownDir.absolutePath, "fetch", "--depth", "1", "origin", quarkdownRef),
        listOf("git", "-C", quarkdownDir.absolutePath, "checkout", "FETCH_HEAD"),
    )
    for (cmd in commands) {
        val result = ProcessBuilder(cmd)
            .directory(rootDir)
            .redirectErrorStream(true)
            .start()
        val out = result.inputStream.bufferedReader().readText()
        val code = result.waitFor()
        check(code == 0) { "git clone quarkdown failed (${cmd.joinToString(" ")}):\n$out" }
    }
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
