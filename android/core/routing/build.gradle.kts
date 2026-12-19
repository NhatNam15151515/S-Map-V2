import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":core:domain"))
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.graphhopper.core)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}

val model = rootProject.file("../data-pipeline/custom_model_moped.json")
val modelCompiler = configurations.create("modelCompiler")
dependencies {
    add(modelCompiler.name, libs.graphhopper.core)
}

val compileMoped by tasks.registering(JavaExec::class) {
    val tool = file("tools/CompileMoped.java")
    val generated = layout.buildDirectory.dir("generated/moped")
    inputs.files(tool, model)
    outputs.dir(generated)
    classpath = modelCompiler
    mainClass.set(tool.absolutePath)
    args(model.absolutePath, temporaryDir.absolutePath, generated.get().asFile.absolutePath)
}

sourceSets.main { java.srcDir(compileMoped) }
tasks.named("compileKotlin") { dependsOn(compileMoped) }
tasks.processResources { from(model) }
