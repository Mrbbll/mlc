plugins {
    id("io.papermc.paperweight.userdev") version "2.0.0-beta.24"
}

val mockitoAgent = configurations.create("mockitoAgent") {
    isTransitive = false
}

// Server internals are compile-time only; no Citizens/PracticeBot plugin is required.
dependencies {
    implementation("com.google.code.gson:gson:2.11.0")
    compileOnly("net.luckperms:api:5.5")
    paperweight.paperDevBundle("26.3.build.+")
    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
    testRuntimeOnly(libs.sqlite)
    testImplementation("net.luckperms:api:5.5")
    testImplementation("org.mockito:mockito-core:5.24.0")
    mockitoAgent("org.mockito:mockito-core:5.24.0")
    // Native ground-state references are needed only by the mocked combat-path tests.
    testRuntimeOnly(files(sourceSets.main.get().compileClasspath))
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
    jvmArgs("--enable-native-access=ALL-UNNAMED")
    jvmArgumentProviders.add(CommandLineArgumentProvider {
        listOf("-javaagent:${mockitoAgent.singleFile.absolutePath}")
    })
}

// Compile the standalone Paper smoke plugin without putting it on the JUnit runtime classpath.
val integrationTest = sourceSets.create("integrationTest") {
    compileClasspath += sourceSets.main.get().output + sourceSets.main.get().compileClasspath
}
tasks.test {
    dependsOn(integrationTest.compileJavaTaskName)
}
