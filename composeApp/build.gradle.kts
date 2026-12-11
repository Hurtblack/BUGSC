import java.security.MessageDigest
import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.compiler)
}

kotlin {
    iosX64()
    iosArm64()
    iosSimulatorArm64()

    targets.withType<KotlinNativeTarget>().configureEach {
        binaries.framework {
            baseName = "SCMobiGlasUI"
            isStatic = true
        }
    }

    sourceSets {
        val iosDistribution = providers.gradleProperty("scmIosDistribution").orElse("public").get()
        val iosServicesDir = when (iosDistribution) {
            "public" -> file("src/iosPublic/kotlin")
            "full" -> rootProject.file(".private/iosFull/kotlin").also {
                require(it.isDirectory) { "The iOS full build requires the local SCM provider." }
            }
            else -> error("Unknown iOS distribution")
        }
        iosMain.get().kotlin.srcDir(iosServicesDir)
        if (iosDistribution == "full") {
            iosTest.get().kotlin.srcDir(rootProject.file(".private/iosFull/tests"))
        }
        val commonMain by getting

        commonMain.dependencies {
            implementation(project(":shared"))
            implementation(project(":sharedUi"))
            implementation(libs.androidx.sqlite.bundled)
            implementation(libs.kotlinx.serialization.json)
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            implementation("org.jetbrains.androidx.lifecycle:lifecycle-runtime-compose:2.8.4")
            implementation(compose.ui)
            implementation(compose.components.resources)
            implementation(libs.kotlinx.coroutines.core)
        }
        commonTest.dependencies { implementation(kotlin("test")) }
    }
}

val catalogSources = mapOf(
    "blueprints" to listOf("blueprint/sccraft_blueprints", "blueprint/scm_translations", "blueprint/item_base_stats", "blueprint/scm_blueprint_missions"),
    "missions" to listOf("blueprint/scmdb_missions", "blueprint/scm_blueprint_missions", "blueprint/scm_translations"),
    "ships" to listOf("shipfit/erkul_ship_slots_live", "shipfit/uex_shipfit_dataset", "shipfit/zh_aliases", "shipfit/ship_hardpoints", "shipfit/rsi_ship_prices"),
    "components" to listOf("shipfit/uex_shipfit_dataset", "shipfit/zh_aliases", "shipfit/component_power", "blueprint/scm_translations", "blueprint/sccraft_blueprints"),
)
val catalogRuleVersions = mapOf("blueprints" to 3, "missions" to 3, "ships" to 6, "components" to 4)
val catalogAssets = rootProject.layout.projectDirectory.dir("app/src/main/assets")
val manifestOutput = layout.buildDirectory.file("generated/catalog/catalog-manifest.json")
val generateCatalogManifest by tasks.registering {
    inputs.files(catalogSources.values.flatten().distinct().map { catalogAssets.file("$it.json") })
    inputs.property("domains", catalogSources)
    inputs.property("rules", catalogRuleVersions)
    outputs.file(manifestOutput)
    doLast {
        val hashes = catalogSources.values.flatten().distinct().associateWith { path ->
            val bytes = catalogAssets.file("$path.json").asFile.readBytes()
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        }
        val signatures = catalogSources.mapValues { (domain, paths) ->
            (listOf(catalogRuleVersions.getValue(domain).toString()) + paths.map(hashes::getValue)).joinToString(":")
        }
        val header = JsonSlurper().parse(catalogAssets.file("blueprint/sccraft_blueprints.json").asFile) as Map<*, *>
        val manifest = mapOf("gameVersion" to header["gameVersion"], "dataVersion" to header["version"], "signatures" to signatures)
        manifestOutput.get().asFile.apply { parentFile.mkdirs(); writeText(JsonOutput.toJson(manifest)) }
    }
}

val queryResourceDirectory = layout.buildDirectory.dir("generated/queryComposeResources")
val prepareQueryResources by tasks.registering(Sync::class) {
    dependsOn(generateCatalogManifest)
    from(manifestOutput) { into("files") }
    from(rootProject.file("app/src/main/res/drawable-nodpi/bg_planet_horizon.png")) { into("drawable") }
    from(rootProject.file("app/src/main/res/drawable")) {
        include("ic_query_*.xml")
        into("drawable")
        filter { line: String -> line.replace("@android:color/transparent", "#00000000") }
    }
    into(queryResourceDirectory)
    from(rootProject.file("app/src/main/assets/blueprint")) {
        into("files/blueprint")
        include("sccraft_blueprints.json", "scm_translations.json", "scm_blueprint_missions.json", "item_base_stats.json", "scmdb_missions.json")
    }
    from(rootProject.file("app/src/main/assets/wb")) {
        into("files/wb")
        include("daily_wb.json")
    }
    from(rootProject.file("app/src/main/assets/shipfit")) {
        into("files/shipfit")
        include("zh_aliases.json", "erkul_ship_slots_live.json", "ship_hardpoints.json", "uex_shipfit_dataset.json", "component_power.json", "rsi_ship_prices.json")
    }
    from(rootProject.file("app/src/main/assets/wikelo")) {
        into("files/wikelo")
        include("banu_trades.json", "banu_materials.json")
    }
    from(rootProject.file("app/src/main/assets/mining")) {
        into("files/mining")
        include("mining_data.json", "element_translations.json", "location_translations.json", "manifest.json")
    }
    from(rootProject.file("app/src/main/assets/legal")) {
        into("files/legal")
        include("privacy_policy.html", "user_agreement.html", "disclaimer.html")
    }
}

tasks.matching {
    it.name.contains("ResourcesForCommonMain") || it.name == "generateResourceAccessorsForCommonMain"
}.configureEach {
    dependsOn(prepareQueryResources)
}

compose.resources {
    customDirectory(sourceSetName = "commonMain", directoryProvider = queryResourceDirectory)
}
