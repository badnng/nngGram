import java.io.OutputStream
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.zip.ZipFile
import javax.inject.Inject
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.jvm.tasks.Jar
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.composeCompiler)
}

val nucleusVersion = libs.versions.nucleus.get()
val composeVersion = libs.versions.composeMultiplatform.get()
check(nucleusVersion == "2.5.18") { "Recheck the Tao compatibility patch when updating Nucleus." }

val upstreamTaoBinary by configurations.creating {
    isCanBeConsumed = false
    isTransitive = false
}

// The original JAR is a compiler friend, never a runtime dependency. Keep the
// same transitive desktop dependencies as the upstream Tao runtime variant.
dependencies {
    upstreamTaoBinary(libs.nucleus.decorated.window.tao)
    compileOnly(files(upstreamTaoBinary))
    implementation("dev.nucleusframework:nucleus.decorated-window-core:$nucleusVersion")
    implementation("dev.nucleusframework:nucleus.core-runtime:$nucleusVersion")
    implementation("dev.nucleusframework:nucleus.energy-manager:$nucleusVersion")
    implementation("org.jetbrains.compose.desktop:desktop:$composeVersion")
}

val taoBinary = upstreamTaoBinary.elements.map { it.single().asFile }
val taoSources = upstreamTaoBinary.incoming.artifactView {
    withVariantReselection()
    attributes {
        attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.DOCUMENTATION))
        attribute(DocsType.DOCS_TYPE_ATTRIBUTE, objects.named(DocsType.SOURCES))
    }
}.files.elements.map { it.single().asFile }
val composeUiBinary = configurations.compileClasspath.get().incoming.artifactView {
    componentFilter {
        it is ModuleComponentIdentifier && it.group == "org.jetbrains.compose.ui" && it.module == "ui-desktop"
    }
}.files.elements.map { it.single().asFile }
val prepareTaoSources by tasks.registering(PrepareTaoSources::class) {
    binaryArchive.fileProvider(taoBinary)
    sourcesArchive.fileProvider(taoSources)
    patchFile.set(layout.projectDirectory.file("compose-1.13.patch"))
    outputDirectory.set(layout.buildDirectory.dir("generated/tao-sources"))
    sourcePaths.set(listOf(
        "TaoApplicationCompose.kt",
        "dnd/TaoSceneDnD.kt",
        "ffi/PainterToRgba.kt",
        "popup/TaoPopupSceneLayerWindows.kt",
        "scene/RectManagerEdtGuard.kt",
        "scene/TaoKeepScreenOn.kt",
        "scene/TaoSceneBundle.kt",
    ).map { "dev/nucleusframework/window/tao/$it" })
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

val compileTao = tasks.compileKotlin
compileTao.configure {
    source(prepareTaoSources)
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        moduleName.set("Nucleus_decorated-window-tao")
        freeCompilerArgs.add(taoBinary.zip(composeUiBinary) { tao, composeUi ->
            "-Xfriend-paths=${tao.absolutePath},${composeUi.absolutePath}"
        })
    }
}

val replacedTaoClassFamilies = listOf(
    "NoOpApplier",
    "TaoApplicationComposeKt",
    "TaoFrameClock",
    "dnd/TaoSceneDnD",
    "ffi/PainterToRgbaKt",
    "popup/TaoPopupSceneLayerWindows",
    "scene/RectManagerEdtGuard",
    "scene/TaoKeepScreenOn",
    "scene/TaoPlatformContextBase",
    "scene/TaoSceneBundle",
    "scene/TaoSceneBundleKt",
).map { "dev/nucleusframework/window/tao/$it" }

val patchedTaoJar by tasks.registering(Jar::class) {
    archiveFileName.set("nucleus.decorated-window-tao-$nucleusVersion.jar")
    destinationDirectory.set(layout.buildDirectory.dir("libs"))
    isReproducibleFileOrder = true
    isPreserveFileTimestamps = false
    duplicatesStrategy = DuplicatesStrategy.FAIL
    from(compileTao.flatMap { it.destinationDirectory }) {
        // Upstream's mapping includes the unchanged top-level Kotlin declarations.
        exclude("META-INF/*.kotlin_module")
    }
    from(zipTree(taoBinary)) {
        exclude("META-INF/MANIFEST.MF")
        replacedTaoClassFamilies.forEach { exclude("$it.class", "$it\$*.class") }
    }
    metaInf {
        from(layout.projectDirectory.file("LICENSE")) {
            into("licenses")
            rename { "LICENSE-MIT-nucleus.txt" }
        }
    }
}

val patchedTao by configurations.creating {
    isCanBeResolved = false
    extendsFrom(configurations.implementation.get(), configurations.runtimeOnly.get())
    outgoing.artifact(patchedTaoJar)
}

dependencies {
    testImplementation(libs.kotlin.test)
    testImplementation(files(patchedTaoJar))
}

tasks.compileTestKotlin {
    compilerOptions.jvmTarget.set(JvmTarget.JVM_17)
}

tasks.test {
    // Exercise the same assembled JAR that desktopApp consumes, without loose main classes masking it.
    classpath = files(sourceSets.test.get().output, configurations.testRuntimeClasspath)
}

tasks.jar { enabled = false }
tasks.assemble { dependsOn(patchedTaoJar) }

abstract class PrepareTaoSources : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val binaryArchive: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val sourcesArchive: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val patchFile: RegularFileProperty

    @get:Input
    abstract val sourcePaths: ListProperty<String>

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @get:Inject
    protected abstract val execOperations: ExecOperations

    @get:Inject
    protected abstract val fileSystemOperations: FileSystemOperations

    @TaskAction
    fun prepare() {
        val binary = binaryArchive.get().asFile
        val sources = sourcesArchive.get().asFile
        verifySha256(binary, "762357b549391fe08220dafb79f103a1f6700f175bd6b419e4f51166acb3c5fe")
        verifySha256(sources, "07d108fdbccd8778ef595c379d20c01403379df24e7b91350d1e9afde011cb1a")

        val stagingDirectory = temporaryDir.resolve("sources")
        ZipFile(sources).use { archive ->
            sourcePaths.get().forEach { path ->
                val destination = stagingDirectory.resolve(path)
                destination.parentFile.mkdirs()
                archive.getInputStream(checkNotNull(archive.getEntry(path)) { "Missing Tao source $path." }).use { input ->
                    destination.outputStream().use { input.copyTo(it) }
                }
            }
        }
        execOperations.exec {
            workingDir(stagingDirectory)
            environment("GIT_CEILING_DIRECTORIES", stagingDirectory.parent)
            commandLine("git", "apply", "--no-index", "--whitespace=nowarn", patchFile.get().asFile.absolutePath)
        }
        fileSystemOperations.sync {
            from(stagingDirectory) { include(sourcePaths.get()) }
            into(outputDirectory)
        }
    }

    private fun verifySha256(archive: File, expected: String) {
        val digest = MessageDigest.getInstance("SHA-256")
        DigestInputStream(archive.inputStream(), digest).use { it.transferTo(OutputStream.nullOutputStream()) }
        check(digest.digest().toHexString() == expected) { "Unexpected SHA-256 for ${archive.name}." }
    }
}
