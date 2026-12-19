plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

kotlin {
    android {
        namespace = "com.mapmory.shared"
        compileSdk = libs.versions.compileSdk.get().toInt()
        minSdk = libs.versions.minSdk.get().toInt()

        withHostTest {}
        withDeviceTest {
            instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
            execution = "HOST"
        }
    }
    androidLibrary {
        androidResources.enable = true
    }
    jvm()
    listOf(
        iosArm64(),
        iosSimulatorArm64(),
    ).forEach { iosTarget ->
        iosTarget.binaries.framework {
            baseName = "Shared"
            isStatic = true
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            implementation(compose.ui)
            implementation(compose.components.resources)
            implementation("org.jetbrains.compose.ui:ui-tooling-preview:${libs.versions.composeMultiplatform.get()}")
            implementation(libs.coil.compose)
            implementation(libs.coil.network.ktor3)
            implementation(libs.jetbrains.androidx.navigation.compose)
            implementation(libs.jetbrains.androidx.lifecycle.viewmodel.compose)
            implementation(libs.ktor.client.core)
            implementation(libs.ktor.client.content.negotiation)
            implementation(libs.ktor.serialization.kotlinx.json)
            api("org.jetbrains.kotlinx:kotlinx-datetime:0.8.0")
        }

        androidMain.dependencies {
            implementation(libs.ktor.client.okhttp)
            implementation(libs.androidx.room.runtime)
            implementation("androidx.activity:activity-compose:1.11.0")
            implementation("androidx.exifinterface:exifinterface:1.4.1")
        }

        jvmMain.dependencies {
            implementation(libs.ktor.client.cio)
        }

        iosMain.dependencies {
            implementation(libs.ktor.client.darwin)
        }

        jvmTest.dependencies {
            // Native renderer for pixel-level navigation regression tests.
            runtimeOnly(compose.desktop.currentOs)
        }

        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.ktor.client.mock)
        }

        getByName("androidDeviceTest") {
            dependencies {
                implementation(kotlin("test"))
                implementation(libs.androidx.test.core)
                implementation(libs.androidx.test.runner)
            }
        }
    }
}

ksp {
    arg("room.generateKotlin", "true")
}

dependencies {
    add("kspAndroid", libs.androidx.room.compiler)
    androidRuntimeClasspath("org.jetbrains.compose.ui:ui-tooling:${libs.versions.composeMultiplatform.get()}")
}

// Compose 1.11.1 does not initialize the output for the newly added KMP device-test variant.
tasks.matching { it.name == "copyAndroidDeviceTestComposeResourcesToAndroidAssets" }.configureEach {
    val outputDirectory = javaClass.getMethod("getOutputDirectory").invoke(this)
        as org.gradle.api.file.DirectoryProperty
    outputDirectory.set(layout.buildDirectory.dir("generated/compose/$name"))
}

val composeCatalogs = fileTree("src/commonMain/composeResources") { include("values*/*.xml") }
val verifyLocalizedResources by tasks.registering {
    group = "verification"
    description = "Checks shared string catalogs for missing, duplicate, empty, or incompatible entries."
    inputs.files(composeCatalogs)

    doLast {
        val locales = listOf("values", "values-ko", "values-ja", "values-zh", "values-es", "values-de")
        val placeholder = Regex("""%([1-9]\d*)\$[sd]""")
        val parser = javax.xml.parsers.DocumentBuilderFactory.newInstance().apply {
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        }.newDocumentBuilder()

        val catalogs = locales.associateWith { locale ->
            val messages = mutableMapOf<String, Map<String, List<String>>>()
            for (file in inputs.files.filter { it.parentFile.name == locale }.sorted()) {
                val root = parser.parse(file).documentElement
                val elements = root.childNodes
                for (index in 0 until elements.length) {
                    val element = elements.item(index) as? org.w3c.dom.Element ?: continue
                    val name = element.getAttribute("name")
                    check(name.isNotBlank()) { "$file contains an unnamed ${element.tagName}" }
                    val key = "${element.tagName}/$name"
                    check(key !in messages) { "$locale contains duplicate $key ($file)" }
                    val values = if (element.tagName == "string") {
                        mapOf("value" to element.textContent)
                    } else {
                        val items = element.getElementsByTagName("item")
                        buildMap {
                            for (itemIndex in 0 until items.length) {
                                val item = items.item(itemIndex) as org.w3c.dom.Element
                                val slot = if (element.tagName == "plurals") item.getAttribute("quantity") else itemIndex.toString()
                                check(slot !in this) { "$locale $key contains duplicate $slot ($file)" }
                                put(slot, item.textContent)
                            }
                        }
                    }
                    check(values.isNotEmpty()) { "$locale $key has no values ($file)" }
                    messages[key] = values.mapValues { (slot, value) ->
                        check(value.isNotBlank()) { "$locale $key ($slot) is empty ($file)" }
                        placeholder.findAll(value).map(MatchResult::value).sorted().toList()
                    }
                }
            }
            check(messages.isNotEmpty()) { "No translated messages found in $locale" }
            messages
        }

        val reference = catalogs.getValue("values")
        for ((locale, messages) in catalogs) {
            val missing = reference.keys - messages.keys
            val extra = messages.keys - reference.keys
            check(missing.isEmpty() && extra.isEmpty()) { "$locale: missing $missing, extra $extra" }
            for ((key, translated) in messages) {
                val original = reference.getValue(key)
                if (key.startsWith("plurals/")) {
                    val fallback = original.getValue("other")
                    check("other" in translated && translated.all { (quantity, args) -> args == (original[quantity] ?: fallback) }) {
                        "$locale $key has incompatible plural placeholders"
                    }
                } else {
                    check(translated == original) { "$locale $key has incompatible placeholders or array length" }
                }
            }
        }
        logger.lifecycle("Verified ${reference.size} shared resource entries in ${locales.size} locales.")
    }
}

tasks.named("check") { dependsOn(verifyLocalizedResources) }
