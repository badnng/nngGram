import dev.nucleusframework.desktop.application.dsl.NativeImageMarch
import dev.nucleusframework.desktop.application.dsl.NativeImageOptimization
import dev.nucleusframework.desktop.application.dsl.TargetFormat
import dev.nucleusframework.desktop.application.tasks.AbstractJPackageTask
import java.nio.file.Files
import org.gradle.jvm.tasks.Jar

plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.nucleus)
}

dependencies {
    implementation(project(":shared"))

    implementation(libs.compose.foundation)
    implementation(libs.nucleus.application)
    implementation(libs.nucleus.graalvm.runtime)
    implementation(project(path = ":decorated-window-tao", configuration = "patchedTao"))
    implementation(libs.jna)
    implementation(libs.miuix.ui)
    implementation(libs.androidx.lifecycle.runtimeCompose)

    implementation(libs.compose.uiToolingPreview)
    testImplementation(libs.kotlin.test)
}

tasks.test { dependsOn(":decorated-window-tao:test") }

val desktopNativeProfile: String by rootProject.extra
// Nucleus 2.5 extracts Skiko from the platform-specific JAR when assembling a desktop image.
configurations.runtimeClasspath {
    resolutionStrategy.dependencySubstitution {
        substitute(module("org.jetbrains.skiko:skiko-awt-runtime-all"))
            .using(module("org.jetbrains.skiko:skiko-awt-runtime-$desktopNativeProfile:${libs.versions.skiko.get()}"))
    }
}
val skottieNativeLibraryName = System.mapLibraryName("skiko-skottie-$desktopNativeProfile")
val skottieRuntimeJarName = "skiko-skottie-awt-runtime-$desktopNativeProfile-${libs.versions.skiko.get()}.jar"
val skottieRuntimeJar = configurations.runtimeClasspath.map { classpath ->
    classpath.single { it.name == skottieRuntimeJarName }
}
val skottieNativeDirectory = layout.buildDirectory.dir("generated/skottie")
val skottieNativeLibrary = skottieNativeDirectory.map { it.file(skottieNativeLibraryName) }
val extractSkottieNativeLibrary by tasks.registering(Sync::class) {
    from(zipTree(skottieRuntimeJar)) { include(skottieNativeLibraryName) }
    into(skottieNativeDirectory)
    doLast {
        check(skottieNativeLibrary.get().asFile.isFile) { "Missing $skottieNativeLibraryName in the Skottie runtime JAR." }
    }
}

// Nucleus only extracts core Skiko. Both launchers must place Skottie next to it
// because the loader checks the configured directory before looking in JAR resources.
tasks.withType<AbstractJPackageTask>().configureEach {
    dependsOn(extractSkottieNativeLibrary)
    files.from(skottieNativeLibrary)
}
tasks.withType<Copy>().matching { it.name == "copyGraalvmSkikoLib" }.configureEach {
    // Nucleus 2.5.18 applies its filename filter to the entire uber-JAR copy task.
    include(skottieNativeLibraryName)
}

if (desktopNativeProfile.startsWith("linux-")) {
    // Bundle the X11 compatibility library through the same classpath for local runs and DEB packages.
    val source = layout.projectDirectory.file("src/main/linux/mesa-x11-shm.c")
    val output = layout.buildDirectory.file("generated/linux-graphics/libnnggram-mesa-x11-shm.so")
    val compileLinuxMesaX11Compatibility by tasks.registering(Exec::class) {
        val library = output.get().asFile
        inputs.file(source)
        outputs.file(output)
        commandLine(
            "cc", "-fPIC", "-shared", "-O2", "-Wall", "-Wextra", "-Werror",
            source.asFile.absolutePath, "-o", library.absolutePath, "-lxcb", "-lxcb-shm", "-ldl",
        )
        doFirst { Files.createDirectories(library.toPath().parent) }
    }
    tasks.processResources {
        from(compileLinuxMesaX11Compatibility) { into("nnggram/linux") }
    }
}

val shortcutBackdropResource = "nnggram/windows/nnggram-shortcut-backdrop.dll"
if (desktopNativeProfile == "windows-x64") {
    val msvcInclude = providers.environmentVariable("INCLUDE").orNull
    val msvcLib = providers.environmentVariable("LIB").orNull
    val msvcTarget = providers.environmentVariable("VSCMD_ARG_TGT_ARCH").orNull
    val compiler = providers.environmentVariable("PATH").orNull.orEmpty().split(File.pathSeparatorChar)
        .asSequence().filter { it.isNotBlank() }
        .map { File(it.trim('"'), "cl.exe") }.firstOrNull(File::isFile)
    if (compiler != null && !msvcInclude.isNullOrBlank() && !msvcLib.isNullOrBlank() &&
        (msvcTarget == null || msvcTarget.equals("x64", ignoreCase = true))) {
        val sdkVersion = providers.environmentVariable("WindowsSDKVersion").orNull?.trimEnd('\\', '/')
        val cppWinRtHeaders = providers.environmentVariable("WindowsSdkDir").orNull?.let { sdk ->
            sdkVersion?.let { version -> File(sdk, "Include/$version/cppwinrt") }
        }?.takeIf(File::isDirectory)
        val source = layout.projectDirectory.file("src/main/windows/shortcut-backdrop.cpp")
        val buildPath = layout.buildDirectory.dir("generated/windows-shortcut-backdrop")
        val output = buildPath.map { it.file("nnggram-shortcut-backdrop.dll") }
        val compileWindowsShortcutBackdrop by tasks.registering(Exec::class) {
            val workingDirectory = buildPath.get().asFile
            inputs.file(source)
            inputs.file(compiler)
            inputs.property("msvcInclude", msvcInclude)
            inputs.property("msvcLib", msvcLib)
            inputs.property("windowsSdkVersion", sdkVersion.orEmpty())
            outputs.file(output)
            workingDir(workingDirectory)
            environment("TMP", workingDirectory.absolutePath)
            environment("TEMP", workingDirectory.absolutePath)
            doFirst { Files.createDirectories(workingDirectory.toPath()) }
            commandLine(buildList {
                add(compiler.absolutePath)
                addAll(listOf("/nologo", "/LD", "/MT", "/std:c++20", "/EHsc", "/O2", "/DNOMINMAX", "/DWIN32_LEAN_AND_MEAN"))
                cppWinRtHeaders?.let { add("/I${it.absolutePath}") }
                add(source.asFile.absolutePath)
                addAll(listOf("/link", "/MACHINE:X64", "/OUT:${output.get().asFile.absolutePath}",
                    "user32.lib", "dwmapi.lib", "d2d1.lib", "windowsapp.lib", "CoreMessaging.lib"))
            })
        }
        tasks.processResources {
            from(compileWindowsShortcutBackdrop) { into(shortcutBackdropResource.substringBeforeLast('/')) }
        }
    }
}

// Hot Reload copies runtime JARs into build/run without their adjacent native libraries.
// Apply to JavaExec so IDE-injected hotRun/MainKt tasks get the same location
// as ordinary Gradle run tasks. Explicit local overrides retain precedence.
val developmentNativeDirectory = rootProject.file("native/$desktopNativeProfile").absolutePath
val developmentTdlibDirectory = providers.systemProperty("nnggram.tdlib.dir")
    .orElse(providers.environmentVariable("NNGGRAM_TDLIB_DIR"))
    .orElse(developmentNativeDirectory)
tasks.withType<JavaExec>().configureEach {
    systemProperty("nnggram.tdlib.dir", developmentTdlibDirectory.get())
}

// Nucleus 2.5.18 flattens dependencies, then writes a new application manifest.
// Original dependency signatures cannot describe that derived archive. Keep the
// signed inputs intact and exclude only signing records from the two uber-JAR outputs.
tasks.withType<Jar>().matching {
    it.name == "packageUberJarForCurrentOS" || it.name == "packageReleaseUberJarForCurrentOS"
}.configureEach {
    isCaseSensitive = false
    exclude("META-INF/*.SF", "META-INF/*.RSA", "META-INF/*.DSA", "META-INF/*.EC", "META-INF/SIG-*")
    inputs.property("repackagedDependencySignatures", "excluded-v1")
}

afterEvaluate {
    val uberJar = tasks.named<Jar>("packageUberJarForCurrentOS")
    val originalBc = configurations.runtimeClasspath.map { files ->
        files.single { it.name.startsWith("bcprov-jdk18on-") && it.extension == "jar" }
    }
    val verifier = rootProject.file("scripts/VerifyNativeUberJar.java")
    val javaExe = File(System.getProperty("java.home"), if (System.getProperty("os.name").startsWith("Windows")) "bin/java.exe" else "bin/java")
    val verifyNativeUberJar = tasks.register<Exec>("verifyNativeUberJar") {
        dependsOn(uberJar)
        inputs.file(verifier)
        inputs.file(originalBc)
        inputs.file(uberJar.flatMap { it.archiveFile })
        doFirst {
            commandLine(
                javaExe.absolutePath,
                verifier.absolutePath, originalBc.get().absolutePath,
                uberJar.get().archiveFile.get().asFile.absolutePath,
            )
        }
    }
    tasks.named("nativeImageCompile") { dependsOn(verifyNativeUberJar) }
}

nucleus {
    application {
        mainClass = "com.badnng.moe.MainKt"

        // TDLib discovers generated Java types from JNI. Keep their exact names/members;
        // Native Image performs closed-world elimination after JNI metadata is applied.
        buildTypes.release.proguard.isEnabled = false
        graalvm {
            isEnabled = true
            imageName = "nngGram"
            march = NativeImageMarch.COMPATIBILITY
            optimization = NativeImageOptimization.SIZE
            // JNA reads native.encoding (GBK on Chinese Windows), independently of UTF-8 UI text.
            allCharsets = true
            buildArgs.add("--enable-url-protocols=http,https")
            buildArgs.add("-H:-IncludeMethodData")
            if (desktopNativeProfile == "windows-x64") {
                buildArgs.add("-H:IncludeResources=${shortcutBackdropResource.replace(".", "[.]")}")
            }
            providers.gradleProperty("nativeImageHeap").orNull?.let { buildArgs.add("-J-Xmx$it") }
            providers.gradleProperty("nativeImageThreads").orNull?.let { buildArgs.add("--parallelism=$it") }
        }

        nativeDistributions {
            appResourcesRootDir.set(rootProject.layout.projectDirectory.dir("native"))
            // Required by the desktop dependencies; verified with suggestRuntimeModules.
            modules("java.instrument", "jdk.unsupported", "jdk.charsets", "jdk.localedata")
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
            packageName = "nngGram"
            packageVersion = providers.gradleProperty("nnggramVersion").get()
            description = "Cross-platform Telegram desktop client"
            vendor = "nngGram contributors"
            homepage = "https://github.com/badnng/nngGram"
            macOS {
                iconFile.set(project.file("src/main/resources/branding/nnggram.icns"))
                // jpackage rejects CFBundleShortVersionString with a zero major version.
                packageVersion = "1.0.0"
                bundleID = "com.badnng.nnggram"
                infoPlist {
                    extraKeysRawXml = "<key>NSMicrophoneUsageDescription</key><string>录制并发送语音消息</string>"
                }
            }
            linux {
                iconFile.set(project.file("src/main/resources/branding/nnggram.png"))
                packageName = "nnggram"
                debMaintainer = "naiheSH <121236589+naiheSH@users.noreply.github.com>"
                appCategory = "Network"
                debDepends = listOf(
                    "ffmpeg", "libssl3t64", "zlib1g", "libasound2t64", "libgl1", "libegl1", "libfontconfig1",
                    "libxcb1", "libxcb-shm0",
                )
            }
            windows {
                iconFile.set(project.file("src/main/resources/branding/nnggram.ico"))
            }
        }
    }
}

// jpackage copies extensionless resources without the executable bit on Unix.
val offlineTranslatorResources = rootProject.layout.projectDirectory.dir("native/$desktopNativeProfile/translation")
val appImageDirectory = layout.buildDirectory.dir("compose/binaries/main/app")
tasks.matching { it.name == "createDistributable" || it.name == "createGraalvmNativeDistributable" }.configureEach {
    inputs.files(offlineTranslatorResources)
    if (name == "createDistributable" && !System.getProperty("os.name").startsWith("Windows")) {
        doLast {
            appImageDirectory.get().asFile.walkTopDown().filter {
                it.name == "nnggram-translator" && it.parentFile.name == "translation" && it.isFile
            }.forEach { helper -> check(helper.setExecutable(true, false)) { "Cannot make the offline translator executable." } }
        }
    }
}

// Nucleus patches Mach-O build versions and signatures during app-image creation.
// Hash the final shipped dylibs, then seal the updated manifest into the app signature.
if (System.getProperty("os.name").startsWith("Mac")) {
    val finalizer = rootProject.file("scripts/finalize-macos-app.py")
    val appImage = layout.buildDirectory.dir("compose/binaries/main/app/nngGram.app")
    val finalizeMacosApp by tasks.registering(Exec::class) {
        dependsOn("createDistributable")
        commandLine("python3", finalizer.absolutePath, appImage.get().asFile.absolutePath)
    }
    tasks.matching { it.name == "packageDmg" }.configureEach {
        dependsOn(finalizeMacosApp)
    }
}

// Nucleus 2.5.18's Windows Native Image packaging copies Skiko but leaves Tao/ANGLE
// inside dependency JARs. Ship the exact Windows x64 libraries beside Skiko so
// ANGLE's module-relative libGLESv2 lookup works without a per-user extraction cache.
val copyGraalvmWindowsRuntimeLibraries by tasks.registering(Copy::class) {
    onlyIf { System.getProperty("os.name").startsWith("Windows") }
    dependsOn(configurations.runtimeClasspath)
    from(configurations.runtimeClasspath.map { files ->
        files.filter { it.extension == "jar" }.map { zipTree(it) }
    }) {
        include("nucleus/native/win32-x64/*.dll", "com/sun/jna/win32-x86-64/jnidispatch.dll")
        eachFile { path = name }
        includeEmptyDirs = false
    }
    duplicatesStrategy = DuplicatesStrategy.FAIL
    into(layout.buildDirectory.dir("compose/binaries/main/graalvm-app/nngGram/bin"))
}
tasks.matching { it.name == "packageGraalvmNative" }.configureEach {
    dependsOn(copyGraalvmWindowsRuntimeLibraries)
}

// Nucleus 2.5.18 only searches Program Files for rc.exe. Portable SDKs keep their
// own location: retain Nucleus's generated icon/version/DPI manifest, then compile
// that exact resource script with the explicitly selected SDK if discovery fails.
val portableWindowsRc = providers.gradleProperty("windowsRc")
if (portableWindowsRc.isPresent) {
    afterEvaluate {
        tasks.named("generateGraalvmWindowsResources").configure {
            inputs.file(portableWindowsRc)
            val nucleusActions = actions.toList()
            actions.clear()
            doLast {
                try {
                    nucleusActions.forEach { it.execute(this) }
                } catch (failure: IllegalStateException) {
                    if (failure.message != "Could not locate rc.exe from Windows SDK. Ensure Windows SDK is installed.") throw failure
                    val resource = outputs.files.singleFile
                    val source = File(resource.parentFile, "icon.rc")
                    check(source.isFile) { "Nucleus did not generate the Windows resource script." }
                    val result = ProcessBuilder(portableWindowsRc.get(), "/fo", resource.absolutePath, source.absolutePath)
                        .inheritIO().start().waitFor()
                    check(result == 0 && resource.isFile) { "Windows resource compiler failed ($result)." }
                }
            }
        }
    }
}
