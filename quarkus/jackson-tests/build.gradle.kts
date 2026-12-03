plugins {
    java
    jacoco
    id("io.quarkus") version "4.0.1"
}

description = "telescope-quarkus Jackson tests — Quarkus applications that hold telescope-jackson beside the extension"

// The extension installs telescope-jackson's module only in an application that holds it, so the
// applications that do live here, apart from :telescope-quarkus-tests, whose applications hold no
// telescope-jackson. Nothing here is published.

repositories {
    mavenCentral()
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

dependencies {
    implementation(enforcedPlatform("io.quarkus.platform:quarkus-bom:4.0.1"))
    implementation(project(":quarkus"))
    implementation(project(":jackson"))
    implementation("io.quarkus:quarkus-arc")
    implementation("io.quarkus:quarkus-rest-jackson")

    testImplementation(platform(libs.junitBom))
    testImplementation(libs.junitJupiter)
    testRuntimeOnly(libs.junitPlatformLauncher)
    testImplementation("io.quarkus:quarkus-junit-internal")
    // Quarkus resolves the deployment artifact through its own application model, which the test
    // task does not track; naming it here makes a change to the build steps rerun the tests.
    testImplementation(project(":telescope-quarkus-deployment"))
    testImplementation("io.rest-assured:rest-assured")
    testImplementation("org.assertj:assertj-core:3.27.7")
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 21
    options.encoding = "UTF-8"
    options.compilerArgs.addAll(listOf("-Xlint:all,-processing,-serial", "-parameters"))
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    systemProperty("java.util.logging.manager", "org.jboss.logmanager.LogManager")
    // Any free port, since a parallel build runs the Quarkus test modules at once.
    systemProperty("quarkus.http.test-port", "0")
    // Inside this build telescope-jackson is a local project, which a test application loads in a
    // class loader above the one holding the extension and Jackson, where the extension's Jackson
    // customizer would resolve a second copy of it. A flat class path loads them together, as
    // published jars are loaded.
    systemProperty("quarkus.test.flat-class-path", "true")
}
