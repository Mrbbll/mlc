plugins {
    id("io.papermc.paperweight.userdev") version "2.0.0-beta.24"
}

dependencies {
    paperweight.paperDevBundle("26.3.build.+")
    // PacketEvents is bundled and relocated by mlc-core. Netty is provided by Paper.
    compileOnly("com.github.retrooper:packetevents-api:2.14.0")
    compileOnly("io.netty:netty-transport:4.2.16.Final")
    compileOnly("io.netty:netty-buffer:4.2.16.Final")
    testImplementation("com.github.retrooper:packetevents-api:2.14.0") {
        isTransitive = false
    }
    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.11.4")
}

tasks.named<Test>("test") {
    useJUnitPlatform()
}
