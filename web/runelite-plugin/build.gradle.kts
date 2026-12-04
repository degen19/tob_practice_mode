plugins {
    java
}

group = "tob"
version = "1.0.0"

val runeliteVersion = "1.13.7"

repositories {
    maven("https://repo.runelite.net")
    mavenCentral()
}

dependencies {
    compileOnly("net.runelite:client:$runeliteVersion")
    testImplementation("net.runelite:client:$runeliteVersion")
    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(21))
    }
}

tasks.withType<JavaCompile> {
    options.release.set(11)
    options.compilerArgs.add("-Xlint:deprecation")
}

tasks.test {
    useJUnitPlatform()
}

tasks.jar {
    archiveFileName.set("tob-plugins.jar")
}
