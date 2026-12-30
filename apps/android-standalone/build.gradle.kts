import java.util.Properties

plugins { id("com.android.application") version "9.5.3" }

// 版本号跟随仓库，不单独维护
val appVersion = Regex("\"version\": \"([\\d.]+)\"").find(file("../../package.json").readText())!!.groupValues[1]

// 发布密钥由 CI 通过 NIO_ANDROID_SIGNING 指定（properties 文件，含 storeFile 等）；
// 没有时用调试密钥，两种签名的安装包不能互相升级，要先卸载。
val releaseKey = providers.environmentVariable("NIO_ANDROID_SIGNING").orNull?.let(::file)

android {
    namespace = "local.niomate.standalone"
    compileSdk = 36
    ndkVersion = "28.2.13676358"
    packaging { jniLibs { useLegacyPackaging = true } }
    defaultConfig {
        applicationId = "local.niomate.standalone"
        minSdk = 29
        targetSdk = 36
        versionName = appVersion
        ndk { abiFilters += "arm64-v8a" }
        versionCode = appVersion.split('.').fold(0) { code, part -> code * 100 + part.toInt() }
    }
    if (releaseKey != null) signingConfigs.create("release") {
        val key = Properties().apply { releaseKey.reader().use(::load) }
        storeFile = releaseKey.resolveSibling(key.getProperty("storeFile"))
        storePassword = key.getProperty("storePassword")
        keyAlias = key.getProperty("keyAlias")
        keyPassword = storePassword
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs[if (releaseKey != null) "release" else "debug"]
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
