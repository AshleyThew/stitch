// The plugin channel announcement a server can tell Stitch by, shared by the Fabric and Forge mods. It works
// on the connection's Netty pipeline alone and names nothing of Minecraft's or of either loader's, so each
// loader's mod bundles it as it is and calls it from its own mixin on Connection.channelActive.
plugins {
    `java-library`
}

repositories {
    mavenCentral()
}

java {
    toolchain.languageVersion = JavaLanguageVersion.of(17)
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
}

dependencies {
    // the game's own Netty: every release from 1.18.2 has 4.1
    compileOnly("io.netty:netty-transport:4.1.82.Final")
    testImplementation("io.netty:netty-codec:4.1.82.Final")
    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.11.4")
}

tasks.test {
    useJUnitPlatform()
}
