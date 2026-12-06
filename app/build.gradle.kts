import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

// ---------------------------------------------------------------------------
// Versioning. The single source of truth is version.properties in the project
// root; ./build-apk.sh bumps it on every rebuild so a freshly produced APK
// never carries an older version than the previous one.
// ---------------------------------------------------------------------------
val versionProps = Properties().apply {
    val f = rootProject.file("version.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val appVersionCode: Int = (versionProps.getProperty("versionCode") ?: "1").toInt()
val appVersionName: String = versionProps.getProperty("versionName") ?: "1.0.0"

android {
    namespace = "com.vostrikov.sansvsplants"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.vostrikov.sansvsplants"
        minSdk = 26
        targetSdk = 36
        versionCode = appVersionCode
        versionName = appVersionName

        // arm64-v8a: modern phones, armeabi-v7a: legacy 32-bit phones,
        // x86_64: Android emulator on a desktop.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }

        buildConfigField("String", "GAME_VERSION_NAME", "\"$appVersionName\"")
    }

    signingConfigs {
        create("release") {
            // Credentials live in keystore.properties (git-ignored) or in env
            // variables; they are never committed to the repository.
            val ksProps = Properties().apply {
                val f = rootProject.file("keystore.properties")
                if (f.exists()) f.inputStream().use { load(it) }
            }

            fun prop(key: String, env: String): String =
                ksProps.getProperty(key) ?: System.getenv(env) ?: ""

            val storePath = prop("storeFile", "SANS_KEYSTORE")
            if (storePath.isNotEmpty()) {
                storeFile = rootProject.file(storePath)
                storePassword = prop("storePassword", "SANS_KEYSTORE_PASSWORD")
                keyAlias = prop("keyAlias", "SANS_KEY_ALIAS")
                keyPassword = prop("keyPassword", "SANS_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            val cfg = signingConfigs.getByName("release")
            if (cfg.storeFile != null) signingConfig = cfg
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        buildConfig = true
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }

    testOptions {
        unitTests.all { it.useJUnitPlatform() }
    }

    // Unpacked libGDX native libraries are published through this source dir.
    sourceSets["main"].jniLibs.srcDir(layout.buildDirectory.dir("gdx-natives"))
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

// Pin the JDK used for compilation: a device-targeted build must not depend on
// whichever JDK happens to run the Gradle daemon (Android Studio, CI, terminal).
java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(17))
    }
}

dependencies {
    implementation(libs.gdx)
    implementation(libs.gdx.backend.android)

    testImplementation(libs.junit.jupiter)

    // Gradle launches the tests through the JUnit Platform, which must be present
    // on the runtime classpath of the unit test variant.
    testRuntimeOnly(libs.junit.platform.launcher)
}

// ---------------------------------------------------------------------------
// libGDX ships its Android native libraries in classifier jars with a flat
// layout (libgdx.so at the jar root), so AGP does not pick them up as jniLibs
// automatically. Every ABI is unpacked into build/gdx-natives/<abi>/, which is
// registered as a jniLibs source directory above.
// ---------------------------------------------------------------------------
val gdxVersion = libs.versions.gdx.get()

// Version catalogs cannot express a maven classifier, so the native library
// coordinates are assembled here: gdx-platform:<version>:natives-<abi>.
val nativeAbis = mapOf(
    "arm64-v8a" to "com.badlogicgames.gdx:gdx-platform:$gdxVersion:natives-arm64-v8a",
    "armeabi-v7a" to "com.badlogicgames.gdx:gdx-platform:$gdxVersion:natives-armeabi-v7a",
    "x86_64" to "com.badlogicgames.gdx:gdx-platform:$gdxVersion:natives-x86_64",
)

nativeAbis.forEach { (abi, coordinates) ->
    val suffix = abi.replace("-", "")
    val configuration = configurations.create("gdxNativesFor$suffix") {
        isCanBeConsumed = false
        isTransitive = false
    }
    dependencies.add(configuration.name, coordinates)

    // Resolved here, at configuration time: a Configuration is not a file path, so it
    // cannot be handed to zipTree() directly, and resolving it inside a task action is
    // deprecated in Gradle 9. The jars are cached after the first fetch, so this costs
    // nothing measurable.
    val nativeJar = configuration.incoming.files.singleFile

    val sync = tasks.register<Copy>("syncGdxNativesFor$suffix") {
        group = "build setup"
        description = "Unpacks libGDX native libraries for $abi"
        // The natives jar has a flat layout (libgdx.so at the jar root), which is
        // exactly the <abi>/ shape jniLibs wants.
        from(zipTree(nativeJar))
        into(layout.buildDirectory.dir("gdx-natives/$abi"))
    }

    // A generated jniLibs directory carries no implicit task dependency, so the merge
    // tasks of every variant must be wired by hand. The relevant AGP tasks are
    // merge<Variant>JniLibFolders (reads the source dirs) and merge<Variant>NativeLibs
    // (strips and aligns them); matching on "JniLibs" alone hits nothing and silently
    // produces an APK without lib/<abi>/libgdx.so.
    tasks.configureEach {
        if (name.startsWith("merge") && (name.contains("JniLib") || name.contains("NativeLib"))) {
            dependsOn(sync)
        }
    }
}
