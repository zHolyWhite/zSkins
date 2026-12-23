import io.papermc.paperweight.userdev.ReobfArtifactConfiguration

plugins {
    id("java-library")
    id("io.papermc.paperweight.userdev") version "2.0.0-beta.24"
    id("com.gradleup.shadow") version "9.6.1"
    id("xyz.jpenilla.run-paper") version "3.1.0"
}

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://hub.spigotmc.org/nexus/content/repositories/snapshots/")
}

// Minecraft internals live in src/nms. Everything else compiles against the plain Spigot API,
// so using something that only Paper has is a compile error.
val nms: SourceSet by sourceSets.creating

dependencies {
    paperweight.paperDevBundle("1.20.1-R0.1-SNAPSHOT")
    compileOnly("org.spigotmc:spigot-api:1.20.1-R0.1-SNAPSHOT")
    compileOnly(nms.output)

    // Spigot and Arclight don't have MiniMessage: it goes inside the jar.
    implementation("net.kyori:adventure-text-minimessage:4.14.0")
    implementation("net.kyori:adventure-text-serializer-gson:4.14.0")
    implementation("net.kyori:adventure-text-serializer-legacy:4.14.0")

    testImplementation("org.spigotmc:spigot-api:1.20.1-R0.1-SNAPSHOT")
    testImplementation(platform("org.junit:junit-bom:6.1.3"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

java {
    toolchain.languageVersion = JavaLanguageVersion.of(17)
}

paperweight {
    addServerDependencyTo = setOf(configurations[nms.compileOnlyConfigurationName])
    javaLauncher = javaToolchains.launcherFor { languageVersion = JavaLanguageVersion.of(21) } // only for its own setup
    reobfArtifactConfiguration = ReobfArtifactConfiguration.REOBF_PRODUCTION
}

tasks {
    withType<JavaCompile>().configureEach {
        options.encoding = "UTF-8"
    }

    compileJava {
        options.compilerArgs.addAll(listOf("-Xlint:deprecation", "-Xlint:removal"))
    }

    // Unfinished jars stay out of build/libs: releases upload everything in there.
    jar {
        destinationDirectory = layout.buildDirectory.dir("devlibs")
    }

    shadowJar {
        destinationDirectory = layout.buildDirectory.dir("devlibs")
        mergeServiceFiles()
        from(nms.output)
        relocate("net.kyori", "org.zhw.zskins.libs.kyori") // Paper and some mods bring their own copy
        dependencies {
            exclude(dependency("com.google.code.gson:gson")) // the server has it
            exclude(dependency("org.jetbrains:annotations"))
        }
    }

    reobfJar {
        // The Minecraft version tells it apart from the 1.21.1 and 26.3 jars in releases
        outputJar = layout.buildDirectory.file("libs/zSkins-${project.version}-mc1.20.1.jar")
    }

    assemble {
        dependsOn(reobfJar)
    }

    test {
        useJUnitPlatform()
    }

    runServer {
        // Your plugin's jar is used automatically.
        minecraftVersion("1.20.1")
        jvmArgs("-Xms2G", "-Xmx2G")
    }

    processResources {
        val props = mapOf("version" to project.version.toString())
        inputs.properties(props) // rebuild plugin.yml when the version changes
        filesMatching("plugin.yml") {
            expand(props)
        }
    }
}
