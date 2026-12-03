plugins {
    id("io.papermc.paperweight.userdev") version "2.0.0-beta.24"
}

dependencies {
    paperweight.paperDevBundle("26.3.build.+")
    // PacketEvents is bundled and relocated by mlc-core. Netty is provided by Paper.
    compileOnly("com.github.retrooper:packetevents-api:2.14.0")
    compileOnly("io.netty:netty-transport:4.2.16.Final")
    compileOnly("io.netty:netty-buffer:4.2.16.Final")
}
