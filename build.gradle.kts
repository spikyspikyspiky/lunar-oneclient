plugins {
    id("net.fabricmc.fabric-loom-remap") version ("1.19.+")
    id("ploceus") version ("1.19.+")
}

group = "lunarviewer"
version = "mod_version"()
base.archivesName = "lunar-oneclient"

ploceus {
    setIntermediaryGeneration(2)
}

java.toolchain.languageVersion = JavaLanguageVersion.of(25)
tasks.compileJava { options.release = 21 }

configurations.configureEach {
    exclude(group = "org.lwjgl.lwjgl")
}

repositories {
    maven("https://repo.polyfrost.org/releases")
    maven("https://maven.cloverclient.com/releases")
    google()
    mavenCentral()
}

dependencies {
    minecraft("com.mojang:minecraft:${"minecraft_version"()}")
    // Ornithe's Feather names, the same build OneConfig uses.
    mappings(ploceus.featherMappings("feather_build"()))

    modImplementation("net.fabricmc:fabric-loader:${"fabric_version"()}")
    ploceus.dependOsl("osl_version"())
    modImplementation("org.polyfrost.oneconfig:${"minecraft_version"()}-ornithe:${"oneconfig_version"()}")
    // OneClient runs LWJGL 3 through Pylon, which keeps LWJGL 2's input/GL11 API; compile against it.
    modCompileOnly("pl.tomgirl:pylon:0.3.0")
    // The master switch on the mod's OneConfig card (ModSwitch); OneConfig 1.10 ships the API.
    compileOnly("org.polyfrost.oneconfig:mod-toggles:1.0.0")
    testImplementation("org.polyfrost.oneconfig:mod-toggles:1.0.0")

    // Bundled as nested jars (Fabric jar-in-jar). WebP decoding uses the TwelveMonkeys copy that
    // every OneConfig 1.9.x release nests, so it isn't bundled here.
    for (lib in listOf(
        "org.java-websocket:Java-WebSocket:1.5.7",
        "javazoom:jlayer:1.0.1",
    )) {
        implementation(lib) { isTransitive = false }
        include(lib)
    }
}

tasks.processResources {
    val props = mapOf("version" to project.version)
    inputs.properties(props)
    filesMatching("fabric.mod.json") { expand(props) }
}

tasks.jar {
    from("licenses") { into("META-INF/licenses") }
    from("NOTICE.md") { into("META-INF") }
}

operator fun String.invoke(): String = rootProject.providers.gradleProperty(this).orNull
    ?: error("Property $this not found")

// The viewer's tests: each src/test/java/lunarviewer/*Test.java is a main() that throws on failure. Each runs
// in its own JVM (they set static state) on the Feather-named Minecraft classpath, from the project directory
// (fixtures live in tests/fixtures).
val lunarTest = tasks.register("lunarTest")
fileTree("src/test/java/lunarviewer") { include("*Test.java") }.files.map { it.nameWithoutExtension }.sorted().forEach { name ->
    val run = tasks.register<JavaExec>("lunarTest$name") {
        description = "Runs lunarviewer.$name"
        classpath = sourceSets.test.get().runtimeClasspath
        mainClass = "lunarviewer.$name"
        workingDir = projectDir
        jvmArgs("-Djava.awt.headless=true")
        javaLauncher = javaToolchains.launcherFor { languageVersion = JavaLanguageVersion.of(25) }
    }
    lunarTest.configure { dependsOn(run) }
}
tasks.test { enabled = false } // no JUnit tests; lunarTest runs them
tasks.check { dependsOn(lunarTest) }

// Test-only bench probe (src/probe): a separate mod jar the bench harness adds next to the release jar
// to equip synthetic cosmetics and emotes offline. Build with `probeJar`; never ship it.
val probe = sourceSets.create("probe") {
    compileClasspath += sourceSets.main.get().compileClasspath + sourceSets.main.get().output
}
tasks.named<ProcessResources>("processProbeResources") {
    inputs.property("version", project.version)
    filesMatching("fabric.mod.json") { expand("version" to project.version) }
}
val probeDevJar = tasks.register<Jar>("probeDevJar") {
    from(probe.output)
    archiveClassifier = "probe-dev"
    destinationDirectory = layout.buildDirectory.dir("devlibs")
}
tasks.register<net.fabricmc.loom.task.RemapJarTask>("probeJar") {
    inputFile = probeDevJar.flatMap { it.archiveFile }
    archiveClassifier = "bench-probe"
    addNestedDependencies = false
    destinationDirectory = layout.buildDirectory.dir("probe")
}

// Differential harness (src/lunarDiff): runs Lunar Client's own cosmetic and emote math from the installed Lunar
// (~/.lunarclient, never bundled) beside the mod's, over Lunar's whole asset catalog, and fails on any difference.
// `./gradlew lunarDiff` skips when Lunar isn't installed. Never part of the release jar.
val lunarDiffLibs: Configuration = configurations.create("lunarDiffLibs") { isTransitive = false }
dependencies {
    // Libraries Lunar's launcher supplies to its game; the harness loads them beside Lunar's jars.
    for (lib in listOf(
        "it.unimi.dsi:fastutil:8.5.18",
        "com.google.guava:guava:33.6.0-jre",
        "com.google.guava:failureaccess:1.0.3",
        "org.apache.commons:commons-lang3:3.20.0",
        "org.apache.logging.log4j:log4j-api:2.26.0",
        "org.joml:joml:1.10.8",
    )) lunarDiffLibs(lib)
}
val lunarDiffSet = sourceSets.create("lunarDiff") {
    // The test output too: SkinShader, the GPU skinning shader in Java, is compared with Lunar like the CPU mesh.
    compileClasspath += sourceSets.test.get().compileClasspath + sourceSets.main.get().output + sourceSets.test.get().output
    runtimeClasspath += sourceSets.test.get().runtimeClasspath + sourceSets.main.get().output
}
tasks.register<JavaExec>("lunarDiff") {
    description = "Compares the mod's cosmetic and emote math with installed Lunar Client's, over Lunar's catalog"
    classpath = lunarDiffSet.runtimeClasspath
    mainClass = "lunarviewer.LunarDiff"
    workingDir = projectDir
    jvmArgs("-Djava.awt.headless=true", "-Xss16m", "-Xmx4g")
    systemProperty("lunarDiff.libs", lunarDiffLibs.asPath)
    providers.gradleProperty("lunarDiff.dump").orNull?.let { systemProperty("lunarDiff.dump", it) }
    providers.gradleProperty("lunarDiff.from").orNull?.let { systemProperty("lunarDiff.from", it) }
    providers.gradleProperty("lunarDiff.bone").orNull?.let { systemProperty("lunarDiff.bone", it) }
    providers.gradleProperty("lunarDiff.dbg").orNull?.let { systemProperty("lunarDiff.dbg", it) }
    providers.gradleProperty("lunarDiff.args").orNull?.let { args(it.split(" ")) }
    javaLauncher = javaToolchains.launcherFor { languageVersion = JavaLanguageVersion.of(25) }
}
