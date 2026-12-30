import java.util.Properties

plugins {
	alias(libs.plugins.aboutlibraries)
	alias(libs.plugins.android.application)
	alias(libs.plugins.kotlin.compose)
	alias(libs.plugins.kotlin.serialization)
}

android {
	namespace = "org.jellyfin.androidtv"
	compileSdk = libs.versions.android.compileSdk.get().toInt()

	androidResources {
		localeFilters += listOf("de", "en")
	}

	splits {
		abi {
			isEnable = providers.gradleProperty("splitApks").isPresent
			reset()
			include("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
			isUniversalApk = true
		}
	}

	defaultConfig {
		minSdk = libs.versions.android.minSdk.get().toInt()
		targetSdk = libs.versions.android.targetSdk.get().toInt()
		testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

		// Release version
		applicationId = namespace
		versionName = project.getVersionName()
		versionCode = getVersionCode(versionName!!)

		// DoesTheDogDie API key (content warnings). Read from `dtdd.api.key` in
		// local.properties, a Gradle property or the DTDD_API_KEY environment variable.
		val localProperties = Properties().apply {
			val file = rootProject.file("local.properties")
			if (file.exists()) file.inputStream().use { load(it) }
		}
		val dtddApiKey = getProperty("dtdd.api.key")
			?: localProperties.getProperty("dtdd.api.key")
			?: ""
		buildConfigField("String", "DTDD_API_KEY", "\"${dtddApiKey.trim().replace("\"", "")}\"")

		// ScreenDiceNSpice (Supabase). Read from `.env` in the project root or environment variables.
		val dotEnv = rootProject.file(".env").takeIf { it.exists() }?.readLines().orEmpty()
			.map { it.trim() }
			.filter { it.isNotEmpty() && !it.startsWith("#") && "=" in it }
			.associate { line ->
				line.removePrefix("export ").substringBefore("=").trim() to
					line.substringAfter("=").trim().trim('"', '\'')
			}
		// Accepts the plain names as well as the Next.js names used by the ScreenDiceNSpice web app.
		fun envValue(vararg names: String) = names
			.firstNotNullOfOrNull { name -> (dotEnv[name] ?: System.getenv(name))?.takeIf { it.isNotBlank() } }
			.orEmpty()
			.trim()
			.replace("\\", "")
			.replace("\"", "")
		buildConfigField("String", "SUPABASE_URL", "\"${envValue("SUPABASE_URL", "NEXT_PUBLIC_SUPABASE_URL")}\"")
		buildConfigField("String", "SUPABASE_KEY", "\"${envValue("SUPABASE_KEY", "SUPABASE_ANON_KEY", "NEXT_PUBLIC_SUPABASE_ANON_KEY")}\"")
		buildConfigField("String", "SDNS_PROFILE_ID", "\"${envValue("PROFILE_ID", "SDNS_PROFILE_ID")}\"")
	}

	buildFeatures {
		buildConfig = true
		viewBinding = true
		compose = true
		resValues = true
	}

	compileOptions {
		isCoreLibraryDesugaringEnabled = true
	}

	signingConfigs {
		val keystoreFile = getProperty("keystore.file")
		val keystorePassword = getProperty("keystore.password")
		val signingKeyAlias = getProperty("signing.key.alias")
		val signingKeyPassword = getProperty("signing.key.password")

		if (keystoreFile != null && keystorePassword != null && signingKeyAlias != null && signingKeyPassword != null) {
			create("release") {
				storeFile = file(keystoreFile)
				storePassword = keystorePassword
				keyAlias = signingKeyAlias
				keyPassword = signingKeyPassword
			}
		}
	}

	dependenciesInfo {
		includeInBundle = false
		includeInApk = false
	}

	buildTypes {
		release {
			isMinifyEnabled = true
			isShrinkResources = true
			proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")

			// Set package names used in various XML files
			resValue("string", "app_id", namespace!!)
			resValue("string", "app_search_suggest_authority", "${namespace}.content")
			resValue("string", "app_search_suggest_intent_data", "content://${namespace}.content/intent")

			// Set flavored application name
			resValue("string", "app_name", "@string/app_name_release")

			buildConfigField("boolean", "DEVELOPMENT", "false")

			signingConfig = signingConfigs.findByName("release")
		}

		create("benchmark") {
			initWith(buildTypes.getByName("release"))
			matchingFallbacks += listOf("release")

				// Keep release optimizations, but use the local debug key for device installation.
				isDebuggable = false
			signingConfig = signingConfigs.getByName("debug")

			// Use different application id so it doesn't override the release app
			applicationIdSuffix = ".benchmark"

			resValue("string", "app_id", namespace + applicationIdSuffix)
			resValue("string", "app_search_suggest_authority", "${namespace + applicationIdSuffix}.content")
			resValue("string", "app_search_suggest_intent_data", "content://${namespace + applicationIdSuffix}.content/intent")
				resValue("string", "app_name", "Jellyfin TV (Benchmark)")

			proguardFiles("benchmark-rules.pro")
		}

		debug {
			// Use different application id to run release and debug at the same time
			applicationIdSuffix = ".debug"

			// Set package names used in various XML files
			resValue("string", "app_id", namespace + applicationIdSuffix)
			resValue("string", "app_search_suggest_authority", "${namespace + applicationIdSuffix}.content")
			resValue("string", "app_search_suggest_intent_data", "content://${namespace + applicationIdSuffix}.content/intent")

			// Set flavored application name
			resValue("string", "app_name", "@string/app_name_debug")

			buildConfigField("boolean", "DEVELOPMENT", (defaultConfig.versionCode!! < 100).toString())
		}
	}

	lint {
		lintConfig = file("$rootDir/android-lint.xml")
		abortOnError = false
		checkDependencies = true
	}

	testOptions.unitTests.all {
		it.useJUnitPlatform()
	}
}

base.archivesName.set("jellyfin-androidtv-v${project.getVersionName()}")

tasks.register("versionTxt") {
	val path = layout.buildDirectory.asFile.get().resolve("version.txt")

	doLast {
		val versionString = "v${android.defaultConfig.versionName}=${android.defaultConfig.versionCode}"
		logger.info("Writing [$versionString] to $path")
		path.writeText("$versionString\n")
	}
}

dependencies {
	// Jellyfin
	implementation(projects.design)
	implementation(projects.playback.core)
	implementation(projects.playback.jellyfin)
	implementation(projects.playback.media3.exoplayer)
	implementation(projects.playback.media3.session)
	implementation(projects.preference)
	implementation(libs.jellyfin.sdk) {
		// Change version if desired
		val sdkVersion = findProperty("sdk.version")?.toString()
		when (sdkVersion) {
			"local" -> version { strictly("latest-SNAPSHOT") }
			"snapshot" -> version { strictly("master-SNAPSHOT") }
			"unstable-snapshot" -> version { strictly("openapi-unstable-SNAPSHOT") }
		}
	}

	// Kotlin
	implementation(libs.kotlinx.coroutines)
	implementation(libs.kotlinx.serialization.json)

	// Android(x)
	implementation(libs.androidx.core)
	implementation(libs.androidx.activity)
	implementation(libs.androidx.activity.compose)
	implementation(libs.androidx.fragment)
	implementation(libs.androidx.fragment.compose)
	implementation(libs.androidx.leanback.core)
	implementation(libs.androidx.leanback.preference)
	implementation(libs.androidx.navigation3.ui)
	implementation(libs.androidx.preference)
	implementation(libs.androidx.appcompat)
	implementation(libs.androidx.tvprovider)
	implementation(libs.androidx.constraintlayout)
	implementation(libs.androidx.recyclerview)
	implementation(libs.androidx.work.runtime)
	implementation(libs.bundles.androidx.lifecycle)
	implementation(libs.androidx.window)
	implementation(libs.androidx.cardview)
	implementation(libs.androidx.startup)
	implementation(libs.bundles.androidx.compose)

	// Dependency Injection
	implementation(libs.bundles.koin)

	// Media players
	implementation(libs.androidx.media3.exoplayer)
	implementation(libs.androidx.media3.datasource.okhttp)
	implementation(libs.androidx.media3.exoplayer.hls)
	implementation(libs.androidx.media3.ui)
	implementation(libs.jellyfin.androidx.media3.ffmpeg.decoder)
	implementation(libs.libass.media3)

	// Markdown
	implementation(libs.bundles.markwon)

	// Image utility
	implementation(libs.bundles.coil)

	// Crash Reporting
	implementation(libs.bundles.acra)

	// Licenses
	implementation(libs.aboutlibraries)

	// Logging
	implementation(libs.timber)
	implementation(libs.slf4j.timber)

	// Compatibility (desugaring)
	coreLibraryDesugaring(libs.android.desugar)

	// Baseline Profiles
	implementation("androidx.profileinstaller:profileinstaller:1.3.1")

	// Testing
	androidTestImplementation(libs.androidx.test.ext.junit)
	androidTestImplementation("androidx.compose.ui:ui-test-junit4:${libs.versions.androidx.compose.ui.get()}")
	debugImplementation("androidx.compose.ui:ui-test-manifest:${libs.versions.androidx.compose.ui.get()}")
	testImplementation(libs.kotest.runner.junit5)
	testImplementation(libs.kotest.assertions)
	testImplementation(libs.mockk)
}
