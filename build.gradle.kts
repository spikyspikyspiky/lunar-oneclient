import java.net.URI
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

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
    // The port keeps the Forge mod's MCP names: see mcpMappings() below.
    mappings(files(mcpMappings()))

    modImplementation("net.fabricmc:fabric-loader:${"fabric_version"()}")
    ploceus.dependOsl("osl_version"())
    modImplementation("org.polyfrost.oneconfig:${"minecraft_version"()}-ornithe:${"oneconfig_version"()}")
    // OneClient runs LWJGL 3 through Pylon, which keeps LWJGL 2's input/GL11 API; compile against it.
    modCompileOnly("pl.tomgirl:pylon:0.3.0")

    // Bundled as nested jars (Fabric jar-in-jar). TwelveMonkeys WebP also ships inside OneConfig;
    // the loader keeps whichever version is newest.
    for (lib in listOf(
        "org.java-websocket:Java-WebSocket:1.5.7",
        "javazoom:jlayer:1.0.1",
        "com.twelvemonkeys.imageio:imageio-webp:3.14.0",
        "com.twelvemonkeys.imageio:imageio-core:3.14.0",
        "com.twelvemonkeys.imageio:imageio-metadata:3.14.0",
        "com.twelvemonkeys.common:common-lang:3.14.0",
        "com.twelvemonkeys.common:common-io:3.14.0",
        "com.twelvemonkeys.common:common-image:3.14.0",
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

/**
 * Builds a Loom mappings jar (tiny v2, `intermediary -> named`) whose named namespace is MCP stable_22,
 * so the Forge mod's MCP-named source compiles here unchanged. Composes Ornithe's calamus gen2
 * intermediary (official -> intermediary) with MCP's joined.srg (official -> srg) and CSVs (srg -> name).
 * Inputs are SHA-256 pinned; output is cached under .gradle/.
 */
fun mcpMappings(): File {
    val out = file(".gradle/mcp-mappings/mcp-stable22-calamus2-1.8.9.jar")
    if (out.isFile) return out
    fun fetch(url: String, sha256: String): ByteArray {
        val cache = file(".gradle/mcp-mappings/" + url.substringAfterLast('/'))
        val bytes = if (cache.isFile) cache.readBytes() else URI(url).toURL().readBytes()
        val actual = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        check(actual == sha256) { "SHA-256 mismatch for $url" }
        cache.parentFile.mkdirs(); cache.writeBytes(bytes)
        return bytes
    }
    fun member(zip: ByteArray, name: String): String {
        ZipInputStream(zip.inputStream()).use { z ->
            generateSequence { z.nextEntry }.forEach { if (it.name == name) return z.readBytes().decodeToString() }
        }
        error("$name missing")
    }
    val calamus = member(fetch(
        "https://maven.ornithemc.net/releases/net/ornithemc/calamus-intermediary-gen2/1.8.9/calamus-intermediary-gen2-1.8.9.jar",
        "470806c5774277215528e8c0597212498f335907b7678d76b7f6f22a8e007bab"), "mappings/mappings.tiny")
    val srg = member(fetch(
        "https://maven.minecraftforge.net/de/oceanlabs/mcp/mcp/1.8.9/mcp-1.8.9-srg.zip",
        "ea6fdd37e68569a378fd149b0ab7cfede1de7fa3e794f4ed81f9018366fbdc51"), "joined.srg")
    val stable = fetch(
        "https://maven.minecraftforge.net/de/oceanlabs/mcp/mcp_stable/22-1.8.9/mcp_stable-22-1.8.9.zip",
        "aeed0aaba9d159b7ce60a21e2dcc36adb249fade65ce2f76c730dd0ec7270763")
    fun csv(name: String) = member(stable, name).lineSequence().drop(1).filter { it.isNotBlank() }
        .associate { line -> line.split(',', limit = 3).let { it[0] to it[1] } }
    val fieldNames = csv("fields.csv")
    val methodNames = csv("methods.csv")

    val mcpClass = HashMap<String, String>()
    val mcpField = HashMap<String, String>()   // "obfOwner/obfName" -> MCP name
    val mcpMethod = HashMap<String, String>()  // "obfOwner/obfName obfDesc" -> MCP name
    for (line in srg.lineSequence()) {
        val p = line.split(' ')
        when (p[0]) {
            "CL:" -> mcpClass[p[1]] = p[2]
            "FD:" -> p[2].substringAfterLast('/').let { mcpField[p[1]] = fieldNames[it] ?: it }
            "MD:" -> p[3].substringAfterLast('/').let { mcpMethod[p[1] + " " + p[2]] = methodNames[it] ?: it }
        }
    }

    val intermediary = HashMap<String, String>()
    val rows = calamus.lineSequence().map { it.split('\t') }.toList()
    rows.filter { it[0] == "CLASS" }.forEach { intermediary[it[1]] = it[2] }
    val descType = Regex("L([^;]+);")
    fun desc(obf: String) = descType.replace(obf) { "L" + (intermediary[it.groupValues[1]] ?: it.groupValues[1]) + ";" }

    val members = rows.filter { it[0] == "FIELD" || it[0] == "METHOD" }.groupBy { it[1] }
    val text = StringBuilder("tiny\t2\t0\tintermediary\tnamed\n")
    for ((obf, inter) in intermediary) {
        text.append("c\t").append(inter).append('\t').append(mcpClass[obf] ?: inter).append('\n')
        for (m in members[obf].orEmpty()) {
            val (kind, owner, obfDesc, obfName, interName) = m
            val named = if (kind == "FIELD") mcpField["$owner/$obfName"] else mcpMethod["$owner/$obfName $obfDesc"]
            text.append('\t').append(if (kind == "FIELD") 'f' else 'm').append('\t').append(desc(obfDesc))
                .append('\t').append(interName).append('\t').append(named ?: interName).append('\n')
        }
    }
    out.parentFile.mkdirs()
    ZipOutputStream(out.outputStream()).use { z ->
        z.putNextEntry(ZipEntry("mappings/mappings.tiny"))
        z.write(text.toString().toByteArray())
        z.closeEntry()
    }
    return out
}

// The Forge viewer's tests, ported as-is: each is a main() that throws on failure. They run on the
// MCP-named Minecraft classpath from the project directory (fixtures live in tests/fixtures).
val lunarTests = listOf(
    "EmoteLifecycleTest", "EmoteLifecycleTest timing", "PortabilityTest", "ProtocolTest", "LockerProtocolTest",
    "LunarAudioTest", "LunarSkinsTest", "LockerUiTest", "LunarJamsTest", "GeometryTest", "GekEngineTest",
    "ClassicWingsTest", "OutfitsTest", "AnimationIntegrationTest", "BobjTest", "LunarEmotesTest",
    "EmoteParticlesTest", "LunarSpraysTest", "ClothCapeTest", "AssetDecodeTest", "PackagedMp3Test", "AccountWatchTest",
    "LauncherVersionTest",
)
val lunarTest = tasks.register("lunarTest")
lunarTests.forEachIndexed { i, spec ->
    val parts = spec.split(' ')
    val run = tasks.register<JavaExec>("lunarTest$i") {
        description = "Runs lunarviewer.$spec"
        classpath = sourceSets.test.get().runtimeClasspath
        mainClass = "lunarviewer.${parts[0]}"
        args(parts.drop(1))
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
