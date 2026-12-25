import com.android.build.api.artifact.ScopedArtifact
import com.android.build.api.variant.ScopedArtifacts
import com.android.tools.r8.CompilationMode
import com.android.tools.r8.D8
import com.android.tools.r8.D8Command
import com.android.tools.r8.OutputMode
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "org.boardgames.prototype.core"
    compileSdk = 36

    defaultConfig { minSdk = 24 }
    buildFeatures { compose = true }
    // The core must work without a resource table of its own; pictures live in src/main/resources/art.
    androidResources { enable = false }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    // Provided by the shell at run time, so the core never carries a second copy.
    compileOnly(project(":host"))
    testImplementation(project(":host"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}

/** Turns the module into core.jar, which the shell loads with a DexClassLoader, and describes it in core.json. */
abstract class PackCore : DefaultTask() {
    @get:Classpath abstract val jars: ListProperty<RegularFile>
    @get:Classpath abstract val dirs: ListProperty<Directory>
    @get:Classpath abstract val platform: ListProperty<RegularFile>
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) abstract val resources: ConfigurableFileCollection
    @get:Input abstract val debug: Property<Boolean>
    @get:Input abstract val hostId: Property<String>
    @get:Input abstract val versionCode: Property<Int>
    @get:Input abstract val versionName: Property<String>
    @get:OutputDirectory abstract val output: DirectoryProperty

    @TaskAction
    fun pack() {
        val classes = jars.get().map { it.asFile } +
            dirs.get().flatMap { dir -> dir.asFile.walk().filter { it.extension == "class" } }
        val dex = temporaryDir.apply { deleteRecursively(); mkdirs() }
        D8.run(D8Command.builder()
            .addProgramFiles(classes.map { it.toPath() })
            .addLibraryFiles(platform.get().map { it.asFile.toPath() })
            .setMinApiLevel(24)
            .setMode(if (debug.get()) CompilationMode.DEBUG else CompilationMode.RELEASE)
            .setOutput(dex.toPath(), OutputMode.DexIndexed)
            .build())
        val entries = dex.walk().filter { it.isFile }.associateByTo(sortedMapOf()) { it.name }
        resources.asFileTree.visit { if (!isDirectory) entries[path] = file }
        val out = output.get().asFile
        ZipOutputStream(out.resolve("core.jar").outputStream().buffered()).use { zip ->
            zip.setLevel(9)
            for ((name, file) in entries) {
                // A fixed time keeps the bundle identical for identical sources.
                zip.putNextEntry(ZipEntry(name).apply { time = 315_532_800_000 })
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        out.resolve("core.json").writeText(
            """{"host":"${hostId.get()}","versionCode":${versionCode.get()},"versionName":"${versionName.get()}"}""" + "\n")
    }
}

androidComponents.onVariants { variant ->
    val name = variant.name.replaceFirstChar(Char::uppercase)
    val pack = tasks.register<PackCore>("pack${name}Core") {
        platform.set(androidComponents.sdkComponents.bootClasspath)
        resources.from("src/main/resources")
        debug.set(variant.debuggable)
        hostId.set(rootProject.extra["coreHostId"] as String)
        versionCode.set(providers.gradleProperty("qijianVersionCode").map(String::toInt))
        versionName.set(providers.gradleProperty("qijianVersionName"))
        output.set(layout.buildDirectory.dir("outputs/core/${variant.name}"))
    }
    variant.artifacts.forScope(ScopedArtifacts.Scope.PROJECT).use(pack)
        .toGet(ScopedArtifact.CLASSES, PackCore::jars, PackCore::dirs)
    configurations.consumable("${variant.name}Core")
    artifacts.add("${variant.name}Core", pack.flatMap { it.output })
}
