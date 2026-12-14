import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import java.util.zip.ZipFile

plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

// Windows-зависимости можно собрать на Linux через -Pqtalk.targetOs=windows.
val targetOs = providers.gradleProperty("qtalk.targetOs")
    .orElse(System.getProperty("os.name"))
    .get()
    .lowercase()

val qTalkDisplayVersion = providers.gradleProperty("qtalkVersion").get()
val qTalkPackageVersion = qTalkDisplayVersion.substringBefore('-')

// XWayland tiling compositors do not reparent AWT windows. Without this hint,
// the Compose surface can retain its initial size after the window is resized.
tasks.withType<JavaExec>().configureEach {
    if (System.getProperty("os.name").contains("linux", ignoreCase = true) &&
        !System.getenv("WAYLAND_DISPLAY").isNullOrBlank()
    ) {
        environment("_JAVA_AWT_WM_NONREPARENTING",
            System.getenv("_JAVA_AWT_WM_NONREPARENTING") ?: "1")
    }
}

val bundledScreenShareModule by configurations.creating {
    isTransitive = false
}

dependencies {
    implementation(project(":shared"))
    if (targetOs.contains("windows")) {
        bundledScreenShareModule("org.bytedeco:ffmpeg:8.1.2-1.5.14:windows-x86_64")
    }
    implementation(compose.material3)
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")

    implementation(
        if (targetOs.contains("windows")) compose.desktop.windows_x64
        else compose.desktop.currentOs
    )
    // Used only by the guarded Windows DWM title-bar integration.
    implementation("net.java.dev.jna:jna:5.17.0")

    implementation(libs.kotlinx.coroutinesSwing)
    implementation(libs.compose.uiToolingPreview)
    testImplementation(libs.kotlin.testJunit)
}

tasks.jar {
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
    manifest.attributes["Implementation-Version"] = qTalkDisplayVersion
    manifest.attributes["QTalk-Build"] = "RELEASE-$qTalkDisplayVersion"
}

val prepareWindowsJpackageInput by tasks.registering(Copy::class) {
    dependsOn(tasks.jar)
    from(tasks.jar)
    from(configurations.runtimeClasspath)
    into(layout.buildDirectory.dir("windows-jpackage-input"))
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
}

compose.desktop {
    application {
        mainClass = "com.qvoste.qtalk.MainKt"

        buildTypes.release.proguard {
            configurationFiles.from(project.file("compose-desktop.pro"))
        }

        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Exe, TargetFormat.Deb)
            modules("java.net.http")
            packageName = "QTalk"
            packageVersion = qTalkPackageVersion
            description = "QTalk desktop SIP client"
            vendor = "Qvoste"
            linux {
                packageName = "qtalk"
                installationPath = "/opt"
                appRelease = "1"
                debMaintainer = "qvostedev@gmail.com"
                appCategory = "Network"
                iconFile.set(rootProject.file("branding/logo.png"))
            }
            windows {
                iconFile.set(project.file("src/main/resources/logo_black.ico"))
                menu = true
                menuGroup = "QTalk"
                shortcut = true
                dirChooser = true
                perUserInstall = false
                upgradeUuid = "a915f19b-b466-4db7-bc2f-5cc05ec43e75"
            }
        }
    }
}

tasks.register<Exec>("packageQTalkDeb") {
    group = "distribution"
    description = "Builds the QTalk Linux DEB with native dependencies and desktop integration"
    notCompatibleWithConfigurationCache("Discovers the jpackage DEB after packageDeb completes")
    dependsOn("packageDeb")
    val outputDirectory = layout.buildDirectory.dir("compose/binaries/main/deb-release")
    inputs.dir(rootProject.layout.projectDirectory.dir("installer/linux"))
    inputs.file(rootProject.file("branding/logo.png"))
    inputs.dir(layout.buildDirectory.dir("compose/binaries/main/deb"))
    outputs.dir(outputDirectory)
    doFirst {
        check(System.getProperty("os.name").contains("linux", ignoreCase = true)) {
            "The DEB installer must be built on Linux"
        }
        val deb = layout.buildDirectory.dir("compose/binaries/main/deb").get().asFile
            .listFiles().orEmpty().single { it.extension == "deb" && it.name.contains(qTalkPackageVersion) }
        commandLine("python3", rootProject.file("installer/linux/package_deb.py").absolutePath,
            deb.absolutePath, "--version", qTalkPackageVersion,
            "--output", outputDirectory.get().asFile.absolutePath)
    }
}

val windowsInstallerDirectory = rootProject.layout.projectDirectory.dir("installer/windows")
val windowsInstallerArtwork = listOf(
    windowsInstallerDirectory.file("wizard-large.bmp").asFile,
    windowsInstallerDirectory.file("wizard-small.bmp").asFile
)

val prepareQTalkInstallerArtwork by tasks.registering(Exec::class) {
    group = "distribution"
    description = "Generates the branded QTalk artwork used by the Windows installer"

    inputs.file(project.file("src/main/resources/logo_black.ico"))
    inputs.file(windowsInstallerDirectory.file("generate-installer-art.ps1"))
    outputs.files(windowsInstallerArtwork)

    commandLine(
        "powershell",
        "-NoProfile",
        "-ExecutionPolicy", "Bypass",
        "-File", windowsInstallerDirectory.file("generate-installer-art.ps1").asFile.absolutePath,
        "-IconPath", project.file("src/main/resources/logo_black.ico").absolutePath,
        "-OutputDirectory", windowsInstallerDirectory.asFile.absolutePath
    )
}

val prepareBundledModules by tasks.registering {
    group = "distribution"
    description = "Extracts pre-installed QTalk modules into the build modules directory"
    val moduleJars = bundledScreenShareModule.incoming.files
    inputs.files(moduleJars)
    val outputDir = layout.buildDirectory.dir("bundled-modules")
    outputs.dir(outputDir)
    doLast {
        val targetDir = outputDir.get().dir("screen-share-hd").asFile
        targetDir.mkdirs()
        val jarFile = moduleJars.files.firstOrNull { it.extension == "jar" } ?: return@doLast
        ZipFile(jarFile).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (entry.isDirectory) continue
                val name = entry.name
                val prefix = "org/bytedeco/ffmpeg/windows-x86_64/"
                if (!name.startsWith(prefix)) continue
                val fileName = name.removePrefix(prefix)
                val keep = fileName == "ffmpeg.exe" ||
                    fileName.startsWith("av") && fileName.endsWith(".dll") ||
                    fileName.startsWith("sw") && fileName.endsWith(".dll") ||
                    fileName.startsWith("libwinpthread") && fileName.endsWith(".dll")
                if (!keep) continue
                val dest = targetDir.resolve(fileName)
                zip.getInputStream(entry).use { input ->
                    dest.outputStream().use { out -> input.copyTo(out) }
                }
            }
        }
    }
}

val copyBundledModulesToDistributable by tasks.registering(Copy::class) {
    dependsOn("createDistributable", prepareBundledModules)
    from(layout.buildDirectory.dir("bundled-modules"))
    into(layout.buildDirectory.dir("compose/binaries/main/app/QTalk/modules"))
}

val nativeScreenSourceDir = rootProject.layout.projectDirectory.dir("native-screen")
val nativeScreenBuildDir = rootProject.layout.projectDirectory.dir("native-screen/build")

val configureNativeScreen by tasks.registering(Exec::class) {
    group = "build"
    description = "Configures CMake for the native low-latency screen-share engine"
    notCompatibleWithConfigurationCache("Runs CMake configure for host platform")
    inputs.dir(nativeScreenSourceDir.dir("src"))
    inputs.dir(nativeScreenSourceDir.dir("include"))
    inputs.file(nativeScreenSourceDir.file("CMakeLists.txt"))
    outputs.dir(nativeScreenBuildDir)
    doFirst {
        val isWin = System.getProperty("os.name").startsWith("Windows", ignoreCase = true)
        val javaHome = System.getenv("JAVA_HOME")?.takeIf(String::isNotBlank)
            ?: System.getProperty("java.home")
        val cmd = mutableListOf(
            "cmake",
            "-S", nativeScreenSourceDir.asFile.absolutePath,
            "-B", nativeScreenBuildDir.asFile.absolutePath,
            "-DCMAKE_BUILD_TYPE=Release",
            "-DQTALK_BUILD_JNI=ON",
            "-DQTALK_BUILD_TESTS=ON"
        )
        if (!isWin) {
            cmd += listOf("-G", "Ninja")
        }
        environment("JAVA_HOME", javaHome)
        commandLine(cmd)
    }
}

val buildNativeScreen by tasks.registering(Exec::class) {
    group = "build"
    description = "Builds the native low-latency screen-share JNI library (qtalk_screen)"
    notCompatibleWithConfigurationCache("Runs CMake build for host platform")
    dependsOn(configureNativeScreen)
    doFirst {
        commandLine(
            "cmake",
            "--build", nativeScreenBuildDir.asFile.absolutePath,
            "--config", "Release",
            "--target", "qtalk_screen"
        )
    }
}

val copyNativeScreenToDistributable by tasks.registering {
    notCompatibleWithConfigurationCache("Copies and verifies platform native library")
    dependsOn("createDistributable", buildNativeScreen)
    val isWin = System.getProperty("os.name").startsWith("Windows", ignoreCase = true)
    val srcDir = nativeScreenBuildDir.asFile
    val dstWinDir = layout.buildDirectory.dir("compose/binaries/main/app/QTalk").get().asFile
    val dstLinuxDir = layout.buildDirectory.dir("compose/binaries/main/app/QTalk/lib/app").get().asFile
    doLast {
        if (isWin) {
            val candidates = listOf(
                File(srcDir, "Release/qtalk_screen.dll"),
                File(srcDir, "qtalk_screen.dll")
            )
            val sourceDll = candidates.firstOrNull(File::isFile)
                ?: error("Built qtalk_screen.dll not found in ${candidates.joinToString { it.absolutePath }}")
            dstWinDir.mkdirs()
            val targetDll = File(dstWinDir, "qtalk_screen.dll")
            sourceDll.copyTo(targetDll, overwrite = true)
            check(targetDll.isFile && targetDll.length() > 0L) {
                "Failed to copy qtalk_screen.dll to ${targetDll.absolutePath}"
            }
            println("QTalk: bundled ${targetDll.absolutePath} (${targetDll.length()} bytes)")
        } else {
            val sourceSo = File(srcDir, "libqtalk_screen.so")
            check(sourceSo.isFile) { "Built libqtalk_screen.so not found at ${sourceSo.absolutePath}" }
            dstLinuxDir.mkdirs()
            val targetSo = File(dstLinuxDir, "libqtalk_screen.so")
            sourceSo.copyTo(targetSo, overwrite = true)
            println("QTalk: bundled ${targetSo.absolutePath} (${targetSo.length()} bytes)")
        }
    }
}

tasks.withType<JavaExec>().configureEach {
    dependsOn(prepareBundledModules)
    systemProperty(
        "qtalk.bundledModulesDir",
        layout.buildDirectory.dir("bundled-modules").get().asFile.absolutePath
    )
}

tasks.register<Exec>("packageQTalkInstaller") {
    group = "distribution"
    description = "Builds the branded QTalk Windows EXE installer"
    notCompatibleWithConfigurationCache("The task discovers the local Inno Setup compiler at execution time")
    dependsOn("createDistributable", copyBundledModulesToDistributable, copyNativeScreenToDistributable, prepareQTalkInstallerArtwork)

    val installerFile = layout.buildDirectory.file(
        "compose/binaries/main/exe/QTalk-Setup-$qTalkDisplayVersion.exe"
    )
    val applicationImage = layout.buildDirectory.dir("compose/binaries/main/app/QTalk")
    inputs.file(windowsInstallerDirectory.file("QTalk.iss"))
    inputs.files(windowsInstallerArtwork)
    inputs.dir(applicationImage)
    outputs.file(installerFile)

    doFirst {
        check(targetOs.contains("windows")) {
            "The QTalk EXE installer can only be built on Windows"
        }

        val configuredCompiler = providers.environmentVariable("INNO_SETUP_COMPILER")
            .orNull
            ?.let(::file)
        val compiler = sequenceOf(
            configuredCompiler,
            file("C:/Program Files (x86)/Inno Setup 6/ISCC.exe"),
            file("C:/Program Files/Inno Setup 6/ISCC.exe"),
            file("${System.getenv("LOCALAPPDATA")}/Programs/Inno Setup 6/ISCC.exe")
        ).filterNotNull().firstOrNull(File::isFile)
            ?: error(
                "Inno Setup 6 is required. Install it once or set INNO_SETUP_COMPILER to ISCC.exe"
            )

        val appDirectory = applicationImage.get().asFile
        check(appDirectory.isDirectory) {
            "QTalk application image was not created at ${appDirectory.absolutePath}"
        }

        val outputDirectory = installerFile.get().asFile.parentFile.apply { mkdirs() }
        executable = compiler.absolutePath
        args(
            "/DSourceDir=${appDirectory.absolutePath}",
            "/DOutputDir=${outputDirectory.absolutePath}",
            "/DAppVersion=$qTalkDisplayVersion",
            "/DAppNumericVersion=$qTalkPackageVersion",
            windowsInstallerDirectory.file("QTalk.iss").asFile.absolutePath
        )
    }
}

// Проверяет JNI-классы и DLL до упаковки Windows-установщика.
tasks.register("verifyWindowsUberJar") {
    notCompatibleWithConfigurationCache("Проверка читает готовый ZIP напрямую")
    dependsOn("packageUberJarForCurrentOS")
    doLast {
        check(targetOs.contains("windows")) { "Запустите задачу с -Pqtalk.targetOs=windows" }
        val jar = layout.buildDirectory.dir("compose/jars").get().asFile
            .listFiles().orEmpty()
            .filter { it.extension == "jar" && !it.name.contains("release") }
            .maxByOrNull { it.lastModified() }
            ?: error("Windows uber JAR не найден")
        val requiredEntries = listOf(
            "org/linphone/core/tools/java/JavaPlatformHelper.class",
            "org/linphone/core/tools/java/LibraryLoader.class",
            "liblinphone.dll",
            "skiko-windows-x64.dll"
        )
        ZipFile(jar).use { zip ->
            requiredEntries.forEach { entry ->
                check(zip.getEntry(entry) != null) { "В Windows JAR отсутствует $entry" }
            }
        }
        println("QTalk: Windows uber JAR содержит обязательные JNI-компоненты")
    }
}
