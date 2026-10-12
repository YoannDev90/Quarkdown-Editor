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
// Clone piné sur v2.6.4, patch ICU (} literal), puis includeBuild.
// ---------------------------------------------------------------------------
val quarkdownVersion = "v2.6.4"
val quarkdownDir = file("quarkdown-src")

if (!quarkdownDir.resolve("settings.gradle.kts").isFile) {
    quarkdownDir.deleteRecursively()
    val git = listOf(
        "git",
        "clone",
        "--depth",
        "1",
        "--branch",
        quarkdownVersion,
        "https://github.com/iamgio/quarkdown.git",
        quarkdownDir.absolutePath,
    )
    val result = ProcessBuilder(git)
        .directory(rootDir)
        .redirectErrorStream(true)
        .start()
    val out = result.inputStream.bufferedReader().readText()
    val code = result.waitFor()
    check(code == 0) { "git clone quarkdown failed (exit $code):\n$out" }
}

// Patch source ICU : java.util.regex sur Android rejette `}` non échappé.
// OpenJDK l'accepte ; c'est un bug upstream (lexer/syntaxe regex).
run {
    val css = quarkdownDir.resolve(
        "quarkdown-stdlib/src/commonMain/kotlin/com/quarkdown/stdlib/internal/Css.kt",
    )
    if (css.isFile) {
        val original = css.readText()
        // (?=}) → (?=\}) : } doit être échappé hors classe / quantificateur sous ICU.
        val patched = original.replace("(;|(?=}))", "(;|(?=\\}))")
        if (patched != original) {
            css.writeText(patched)
        }
    }

    // Host JDK 21 vs kotlin jvmTarget 17 du projet Quarkdown.
    val props = quarkdownDir.resolve("gradle.properties")
    if (props.isFile) {
        val text = props.readText()
        if (!text.contains("kotlin.jvm.target.validation.mode")) {
            props.appendText(
                "\n# Host JDK 21 vs kotlin jvmTarget 17 : ignore le mismatch.\n" +
                    "kotlin.jvm.target.validation.mode=ignore\n",
            )
        }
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
include(":app")
