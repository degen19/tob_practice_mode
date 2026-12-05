plugins {
    java
}

group = "tob"
version = "1.0.7"

repositories {
    mavenCentral()
}

val bundledPlugins: Configuration by configurations.creating {
    isTransitive = false
}

dependencies {
    bundledPlugins("tob:tob-plugins:1.0.0")
    implementation("org.ow2.asm:asm:9.7.1")
    implementation("org.ow2.asm:asm-tree:9.7.1")
    implementation("com.google.code.gson:gson:2.11.0")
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
    options.release.set(17)
}

tasks.test {
    useJUnitPlatform()
}

tasks.jar {
    archiveFileName.set("tob-launcher.jar")
    manifest {
        attributes(
            "Main-Class" to "tob.launcher.Launcher",
            "Premain-Class" to "tob.launcher.Agent",
            "Implementation-Version" to project.version,
        )
    }
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    from(bundledPlugins) {
        rename { "tob-plugins.jar" }
    }
    from(configurations.runtimeClasspath.get().map { if (it.isDirectory) it else zipTree(it) }) {
        exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "META-INF/versions/**", "module-info.class")
    }
}
