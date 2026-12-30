import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.kapt)
    alias(libs.plugins.hilt)
}

if (
    file("google-services.json").exists() ||
    file("src/dev/google-services.json").exists() ||
    file("src/sta/google-services.json").exists() ||
    file("src/pro/google-services.json").exists()
) {
    apply(plugin = libs.plugins.google.services.get().pluginId)
}

fun flavorConfig(flavorName: String): Properties {
    val flavorFile = rootProject.file("../.env.$flavorName")
    val configFile = if (flavorFile.exists()) flavorFile else rootProject.file("../.env.example")
    if (!configFile.exists()) {
        throw GradleException("Missing ${configFile.name}; copy .env.example and configure the build flavor")
    }
    return Properties().also { properties -> configFile.inputStream().use(properties::load) }
}

fun buildConfigString(value: String): String = "\"${value.replace("\\", "\\\\").replace("\"", "\\\"")}\""

android {
    namespace = "com.smap.android"
    compileSdk = 36

    defaultConfig {
        applicationId = flavorConfig("dev").getProperty("APPLICATION_ID")
        minSdk = 26
        targetSdk = 36
        versionCode = flavorConfig("dev").getProperty("APP_VERSION_CODE").toInt()
        versionName = flavorConfig("dev").getProperty("APP_VERSION_NAME")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    bundle {
        language {
            enableSplit = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    lint {
        abortOnError = true
        warningsAsErrors = true
        checkReleaseBuilds = true
        error += setOf("HardcodedText", "SetTextI18n")
        disable += setOf("AndroidGradlePluginVersion", "GradleDependency", "IconLauncherShape")
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    flavorDimensions += "environment"
    productFlavors {
        listOf("dev", "sta", "pro").forEach { flavorName ->
            val config = flavorConfig(flavorName)
            create(flavorName) {
                dimension = "environment"
                if (flavorName != "pro") applicationIdSuffix = ".$flavorName"
                buildConfigField("String", "API_BASE_URL", buildConfigString(config.getProperty("API_BASE_URL", "")))
                buildConfigField(
                    "String",
                    "PROVINCE_MANIFEST_URL",
                    buildConfigString(config.getProperty("PROVINCE_MANIFEST_URL", ""))
                )
                buildConfigField("String", "MAP_MANIFEST_URL", buildConfigString(config.getProperty("MAP_MANIFEST_URL", "")))
                buildConfigField(
                    "String",
                    "PLACE_SHARE_MAP_URL",
                    buildConfigString(config.getProperty("PLACE_SHARE_MAP_URL", "https://maps.google.com/?q="))
                )
                buildConfigField(
                    "String",
                    "GOOGLE_WEB_CLIENT_ID",
                    buildConfigString(config.getProperty("GOOGLE_WEB_CLIENT_ID", ""))
                )
                buildConfigField(
                    "boolean",
                    "ENABLE_DEV_SIMULATOR",
                    config.getProperty("ENABLE_DEV_SIMULATOR", "false").toBoolean().toString()
                )
            }
        }
    }
}

kapt {
    correctErrorTypes = true
}

configurations.all {
    exclude(group = "com.google.protobuf", module = "protobuf-java")
}

dependencies {
    implementation(project(":core:designsystem"))
    implementation(project(":core:data"))
    implementation(project(":core:ai"))
    implementation(project(":core:database"))
    implementation(project(":core:sync"))
    implementation(project(":core:navigation"))
    implementation(project(":core:domain"))
    implementation(project(":core:routing"))
    add("devImplementation", project(":core:location-dev"))
    add("devImplementation", project(":core:location"))
    add("devImplementation", project(":core:navigation"))
    implementation(project(":feature:map"))
    implementation(project(":feature:search"))
    implementation(project(":feature:routing"))
    implementation(project(":feature:navigation"))
    implementation(project(":feature:contribution"))
    implementation(project(":feature:activity"))
    androidTestImplementation(project(":core:database"))
    implementation(project(":feature:settings"))
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.haze)
    implementation(libs.maplibre.android)
    implementation(libs.okhttp)
    implementation(libs.hilt.android)
    kapt(libs.hilt.compiler)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(project(":core:routing"))
    androidTestImplementation(libs.graphhopper.core)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
