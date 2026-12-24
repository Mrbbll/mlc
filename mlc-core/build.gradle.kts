plugins {
    alias(libs.plugins.shadow)
}

val mockitoAgent = configurations.create("mockitoAgent") {
    isTransitive = false
}

dependencies {
    implementation("com.google.code.gson:gson:2.11.0")
    implementation("com.github.retrooper:packetevents-spigot:2.14.0")
    compileOnly(libs.vault) {
        exclude("org.bukkit", "bukkit")
    }
    compileOnly(libs.placeholderapi)
    // BetterModel 由服务器提供，插件中只使用其接口。
    compileOnly("io.github.toxicity188:bettermodel-bukkit-api:3.7.1")
    compileOnly("com.fastasyncworldedit:FastAsyncWorldEdit-Core:2.16.3")
    compileOnly("com.fastasyncworldedit:FastAsyncWorldEdit-Bukkit:2.16.3") {
        isTransitive = false
    }
    implementation(libs.adventure.minimessage)
    implementation(libs.hikari)
    implementation(libs.sqlite)

    implementation(project(":mlc-common"))
    // Bundle subproject code into this plugin
    implementation(project(":mlc-domain"))
    implementation(project(":mlc-waystone"))
    implementation(project(":mlc-styte"))
    implementation(project(":mlc-bot"))
    implementation(project(":mlc-network"))
    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
    testCompileOnly("io.papermc.paper:paper-api:26.3.build.+")
    testImplementation("org.mockito:mockito-core:5.24.0")
    mockitoAgent("org.mockito:mockito-core:5.24.0")
    testRuntimeOnly(files(sourceSets.main.get().compileClasspath))
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
    // 允许 SQLite 在测试进程中加载本地库，避免 Java 25 的本地访问警告。
    jvmArgs("--enable-native-access=ALL-UNNAMED")
    jvmArgumentProviders.add(CommandLineArgumentProvider {
        listOf("-javaagent:${mockitoAgent.singleFile.absolutePath}")
    })
}

tasks {
    shadowJar {
        relocate("com.zaxxer.hikari", "com.mlc.lib.hikari")
        relocate("com.github.retrooper.packetevents", "com.mlc.lib.packetevents.api")
        relocate("io.github.retrooper.packetevents", "com.mlc.lib.packetevents.impl")
        // SQLite 不能用 relocate，因为它的 JNI 原生库无法重定位
        // relocate("org.sqlite", "com.mlc.lib.sqlite")
    }
    build {
        dependsOn("copyJar")
    }
    processResources {
        inputs.property("version", version)
        filesMatching(listOf("**/plugin.yml", "**/paper-plugin.yml")) {
            expand(mapOf("version" to inputs.properties["version"]))
        }
    }
}

// Copy shadow jar to target/
tasks.register<Copy>("copyJar") {
    val outputJarName = "mlc-${project.version}.jar"
    dependsOn(tasks.shadowJar)
    from(tasks.shadowJar.flatMap { it.archiveFile })
    into(rootProject.layout.projectDirectory.dir("target"))
    rename { outputJarName }
}
