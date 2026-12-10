plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
}

// Optional local workspace output directory; a standalone clone uses Gradle defaults.
providers.gradleProperty("repod.buildRoot").orNull?.let { output ->
    allprojects {
        layout.buildDirectory.set(file(output).resolve(if (this == rootProject) "root" else name))
    }
}
