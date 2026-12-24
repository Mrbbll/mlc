plugins {
    id("net.fabricmc.fabric-loom") version "1.18.4"
}

dependencies {
    minecraft("com.mojang:minecraft:26.3")
    implementation("net.fabricmc:fabric-loader:0.20.1")
    implementation("net.fabricmc.fabric-api:fabric-api:0.170.0+26.3")
    implementation(project(":mlc-common"))
}

tasks.processResources {
    inputs.property("version", project.version)
    filesMatching("fabric.mod.json") {
        expand("version" to project.version)
    }
}

tasks.jar {
    from(project(":mlc-common").sourceSets.main.get().output)
}

val copyClientJar = tasks.register<Copy>("copyClientJar") {
    from(tasks.jar)
    into(rootProject.layout.projectDirectory.dir("target"))
}

tasks.build { dependsOn(copyClientJar) }
