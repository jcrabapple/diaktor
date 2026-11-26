import com.android.build.api.variant.HostTestBuilder
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

abstract class CopyUnitTestSchemasTask : DefaultTask() {
    @get:InputDirectory
    @get:Optional
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val schemaDir: DirectoryProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copySchemas() {
        val out = outputDir.get().asFile
        out.deleteRecursively()
        out.mkdirs()
        val src = schemaDir.orNull?.asFile
        if (src != null && src.exists()) {
            src.copyRecursively(out, overwrite = true)
        }
    }
}

android {
    namespace = "com.hermes.android.database"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.systemProperty("hermes.schemaDir", file("schemas").absolutePath)
            }
        }
    }
}

room {
    schemaDirectory("$projectDir/schemas")
}

androidComponents {
    onVariants { variant ->
        val unitTest = variant.hostTests[HostTestBuilder.UNIT_TEST_TYPE] ?: return@onVariants
        val capName = unitTest.name.replaceFirstChar { it.uppercaseChar() }
        val copyTask = tasks.register<CopyUnitTestSchemasTask>("copyRoomSchemasTo${capName}Assets") {
            schemaDir.set(layout.projectDirectory.dir("schemas"))
            dependsOn(tasks.matching { it.name == "copyRoomSchemas" || it.name.startsWith("ksp") })
        }
        unitTest.sources.assets?.addGeneratedSourceDirectory(
            copyTask,
            CopyUnitTestSchemasTask::outputDir,
        )
    }
}

// Host JVM unit tests (Robolectric / Linux x86_64) load libsqliteJni.so from sqlite-bundled-jvm;
// exclude the Android-only JNI loader stub from unit-test classpaths so BundledSQLiteDriver resolves cleanly.
configurations.matching { it.name.startsWith("test") }.configureEach {
    exclude(group = "androidx.sqlite", module = "sqlite-bundled-android")
}

dependencies {
    api(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    api(libs.androidx.sqlite.bundled)
    ksp(libs.androidx.room.compiler)

    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.room.testing)
    testImplementation(libs.androidx.sqlite.bundled.jvm)
}
