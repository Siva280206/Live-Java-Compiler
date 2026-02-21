plugins {
    // Apply the Java plugin
    java
    // Apply the application plugin to make it runnable
    application
    // Apply the JavaFX plugin
    id("org.openjfx.javafxplugin") version "0.1.0"
    // Apply Kotlin support (for the build script itself)
    kotlin("jvm") version "1.9.21"
}

repositories {
    mavenCentral()
}

// Define our dependencies
dependencies {

    implementation("org.eclipse.jdt:ecj:3.40.0")

    // This is a special library for a "rich" code editor
    implementation("org.fxmisc.richtext:richtextfx:0.11.2")

    // The dependency for richtextfx
    implementation("org.reactfx:reactfx:2.0.M5")
}

// Configure the JavaFX plugin
javafx {
    version = "21.0.2" // Match our Java version
    modules("javafx.controls", "javafx.graphics") // Need controls & graphics
}

// Configure the main class for our application
application {
    mainClass.set("mcet.app.CompilerApp") // We will create this file
}
