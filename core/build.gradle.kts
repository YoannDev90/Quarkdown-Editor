import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose)
}

kotlin {
    android {
        namespace = "dev.quarkdown.editor"
        compileSdk = 37
        minSdk = 26

        // Exécute aussi commonTest sur la cible Android (sinon seuls les tests
        // desktop tournent et un écart de cible passerait inaperçu).
        withHostTest {}

        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    jvm("desktop") {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    sourceSets {
        commonMain.dependencies {
            // Compose Multiplatform : sur Android, ces artefacts redirigent vers
            // androidx.compose.* — les types sont donc identiques à ceux de :app.
            implementation(libs.compose.multiplatform.runtime)
            implementation(libs.compose.multiplatform.ui)
            implementation(libs.kotlinx.coroutines.core)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            // JUnit 4 : les tests migrés depuis :app sont encore écrits en org.junit.*
            implementation(libs.junit)
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}
