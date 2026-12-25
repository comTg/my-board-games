import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.ListProperty
import org.gradle.process.ExecOperations
import javax.inject.Inject

plugins {
    id("com.android.application")
}

val minimumApi = 24
val androidAbis = providers.gradleProperty("androidAbis").orElse("arm64-v8a")
    .get().split(',').map(String::trim).distinct()
require(androidAbis.all { it in setOf("arm64-v8a", "x86_64") }) {
    "androidAbis must contain only arm64-v8a or x86_64"
}

android {
    namespace = "org.boardgames.prototype"
    compileSdk = 36
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "org.boardgames.prototype"
        minSdk = minimumApi
        targetSdk = 36
        versionCode = providers.gradleProperty("qijianVersionCode").get().toInt()
        versionName = providers.gradleProperty("qijianVersionName").get()
        ndk.abiFilters += androidAbis
        // Which cores this shell accepts: built against the same host, signed with this key.
        buildConfigField("String", "CORE_HOST", "\"${rootProject.extra["coreHostId"]}\"")
        buildConfigField("String", "CORE_KEY", "\"${providers.gradleProperty("qijianCoreKey").get()}\"")
    }
    buildFeatures { buildConfig = true }
    // cargo-ndk also stages iroh's standalone artifacts; the JNI library links iroh statically.
    packaging.jniLibs.excludes += setOf("**/libiroh-*.so", "**/libiroh_relay-*.so")
    androidResources { noCompress += "jar" }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

abstract class BuildRust @Inject constructor(private val exec: ExecOperations) : DefaultTask() {
    @get:Internal abstract val crate: DirectoryProperty
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE)
    val sources get() = crate.asFileTree.matching { include("Cargo.toml", "Cargo.lock", "src/**") }
    @get:Input abstract val abis: ListProperty<String>
    @get:Input abstract val platform: Property<Int>
    @get:Internal abstract val ndk: DirectoryProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE)
    val ndkVersionFile get() = ndk.file("source.properties")
    @get:OutputDirectory abstract val output: DirectoryProperty

    @TaskAction
    fun compile() {
        val destination = output.get().asFile
        exec.exec {
            workingDir(crate.get().asFile)
            environment("ANDROID_NDK_HOME", ndk.get().asFile.absolutePath)
            commandLine(listOf("cargo", "ndk") + abis.get().flatMap { listOf("-t", it) } +
                listOf("--platform", platform.get().toString(), "-o", destination.absolutePath, "build", "--release", "--locked"))
        }
        // A change in selected ABIs must not leave obsolete libraries in the APK inputs.
        for (abi in setOf("arm64-v8a", "x86_64") - abis.get().toSet()) {
            destination.resolve(abi).resolve("libboard_games_native.so").delete()
        }
    }
}

/** Ships the core as an asset, so the built-in one and a downloaded one start the same way. */
abstract class StageCore : DefaultTask() {
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) abstract val core: ConfigurableFileCollection
    @get:OutputDirectory abstract val output: DirectoryProperty

    @TaskAction
    fun stage() {
        core.singleFile.resolve("core.jar").copyTo(output.get().file("core.jar").asFile, overwrite = true)
    }
}

androidComponents {
    val rust = tasks.register<BuildRust>("buildRust") {
        crate.set(rootProject.layout.projectDirectory.dir("native"))
        abis.set(androidAbis)
        platform.set(minimumApi)
        ndk.set(sdkComponents.ndkDirectory)
        output.set(layout.buildDirectory.dir("generated/rustJniLibs"))
    }
    onVariants { variant ->
        variant.sources.jniLibs?.addGeneratedSourceDirectory(rust, BuildRust::output)
        val name = variant.name.replaceFirstChar(Char::uppercase)
        val bundle = configurations.dependencyScope("bundled${name}Core")
        dependencies.add(bundle.name, dependencies.project(":core", "${variant.name}Core"))
        val files = configurations.resolvable("bundled${name}CoreFiles") { extendsFrom(bundle.get()) }
        val stage = tasks.register<StageCore>("stage${name}Core") { core.from(files) }
        variant.sources.assets?.addGeneratedSourceDirectory(stage, StageCore::output)
    }
}

dependencies {
    implementation(project(":host"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
