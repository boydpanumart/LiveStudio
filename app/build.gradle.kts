plugins {
  id("com.android.application")
}

android {
  namespace = "com.boydpanumart.livestudio"
  compileSdk = 36

  defaultConfig {
    applicationId = "com.boydpanumart.livestudio"
    minSdk = 29
    targetSdk = 36
    versionCode = 1
    versionName = "1.0"
  }

  // กุญแจเซ็นแอปคงที่ เพื่อให้ติดตั้งเวอร์ชันใหม่ทับของเดิมได้โดยไม่ต้องลบแอป
  signingConfigs {
    create("app") {
      storeFile = file("livestudio.jks")
      storePassword = "livestudio"
      keyAlias = "livestudio"
      keyPassword = "livestudio"
    }
  }

  buildTypes {
    release {
      isMinifyEnabled = false
      signingConfig = signingConfigs.getByName("app")
    }
    debug {
      signingConfig = signingConfigs.getByName("app")
    }
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }

  lint {
    checkReleaseBuilds = false
    abortOnError = false
  }
}

dependencies {
  implementation("com.github.pedroSG94.RootEncoder:library:2.8.2")
  implementation("com.github.pedroSG94.RootEncoder:extra-sources:2.8.2")
  implementation("androidx.appcompat:appcompat:1.7.0")
  implementation("androidx.activity:activity-ktx:1.9.3")
  implementation("com.google.android.material:material:1.12.0")
}
