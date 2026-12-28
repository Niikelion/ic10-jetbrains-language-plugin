import org.jetbrains.intellij.platform.gradle.TestFrameworkType

plugins {
  id("java")
  id("org.jetbrains.kotlin.jvm") version "2.2.0"
  id("org.jetbrains.intellij.platform") version "2.10.5"
}

group = "com.niikelion.ic10-plugin-jetbrains"
version = "2.2"

java {
  toolchain {
    languageVersion.set(JavaLanguageVersion.of(21))
  }
}

kotlin {
  jvmToolchain(21)
}

repositories {
  mavenCentral()

  intellijPlatform {
    defaultRepositories()
  }
}

dependencies {
  intellijPlatform {
    intellijIdeaUltimate("2025.3")
    testFramework(TestFrameworkType.Platform)
    bundledPlugin("com.intellij.modules.json")
    bundledPlugin("org.jetbrains.plugins.yaml")
  }

  testImplementation("junit:junit:4.13.2")
  testImplementation(kotlin("test"))
}

tasks {
  publishPlugin {
    token.set(System.getenv("PUBLISH_TOKEN"))
    hidden.set(true)
  }
}

sourceSets["main"].java.srcDirs("src/main/gen")