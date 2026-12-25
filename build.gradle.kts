plugins {
    `java-library`
    alias(libs.plugins.runPaper)
    alias(libs.plugins.shadow)
}

// ============================================================
// Auto-increment patch version (本地构建自动+1；CI 或指定 -PbuildVersion 时保持不变)
// ============================================================
val versionPropsFile = file("version.properties")
var currentVersion = "1.0.0"
if (versionPropsFile.exists()) {
    versionPropsFile.readLines().forEach { line ->
        if (line.startsWith("version=")) {
            currentVersion = line.substringAfter("version=").trim()
        }
    }
}
val overrideVersion = providers.gradleProperty("buildVersion").orNull?.trim()?.takeIf { it.isNotEmpty() }
val isCi = System.getenv("CI")?.equals("true", ignoreCase = true) == true
val newVersion = if (overrideVersion != null) {
    overrideVersion
} else if (isCi) {
    currentVersion
} else {
    val parts = currentVersion.split(".").map { it.toInt() }
    val bumped = "${parts[0]}.${parts[1]}.${parts[2] + 1}"
    versionPropsFile.writeText("version=$bumped\n")
    bumped
}

// Root project produces no jar
tasks.withType<Jar> {
    enabled = false
}

// ============================================================
// Common settings for ALL subprojects
// ============================================================
subprojects {
    apply(plugin = "java-library")
    apply(plugin = "java")

    group = "com.mlc"
    version = newVersion

    repositories {
        mavenCentral()
        maven("https://repo.papermc.io/repository/maven-public/")
        maven("https://repo.extendedclip.com/releases/")
        maven("https://jitpack.io")
        maven("https://repo.bluecolored.de/releases/")
        maven("https://repo.codemc.io/repository/maven-releases/")
    }

    java {
        toolchain.languageVersion.set(JavaLanguageVersion.of(25))
    }

    tasks.withType<JavaCompile> {
        options.encoding = "UTF-8"
        options.compilerArgs.add("-Xlint:deprecation")
        options.release.set(25)
    }

    // Keep client and shared protocol independent of Paper.
    if (name !in setOf("mlc-client", "mlc-common")) dependencies {
        "compileOnly"("io.papermc.paper:paper-api:26.3.build.+")
    }
}

// ============================================================
// runServer configuration
// ============================================================
tasks {
    runServer {
        minecraftVersion("26.3")
    }
}
