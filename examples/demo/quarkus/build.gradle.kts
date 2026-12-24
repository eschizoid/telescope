plugins {
    java
    id("io.quarkus") version "4.0.2.1"
}

description = "telescope demo — the order service on Quarkus 4, through the Quarkus starter"

// The root project's `:quarkus` module shares this project's name. Gradle tells two projects apart
// by group and name, so this one takes a group of its own.
group = "io.github.eschizoid.telescope.demo"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

repositories {
    mavenCentral()
}

dependencies {
    implementation(enforcedPlatform("io.quarkus.platform:quarkus-bom:4.0.2.1"))
    // The extension comes before every other dependency that reaches a telescope project, so dev
    // mode loads the telescope projects beside it rather than in the reloadable class loader.
    implementation(project(":quarkus"))
    implementation(project(":examples:demo:domain"))
    // Writes the bridges and providers of the demo's own @Bridge fields.
    annotationProcessor(project(":codegen"))

    implementation("io.quarkus:quarkus-arc")
    implementation("io.quarkus:quarkus-rest-jackson")

    testImplementation("io.quarkus:quarkus-junit")
    testImplementation("io.rest-assured:rest-assured")
    testImplementation("org.assertj:assertj-core:3.27.7")
}

// A telescope project reached before the extension loads apart from it, and dev mode and the tests
// then fail on a telescope class not found. The dependency list decides it, so it is checked here,
// where the failure can name the cause.
val firstProject = configurations.implementation.get().dependencies.withType<ProjectDependency>().firstOrNull()
check(firstProject?.path == ":quarkus") {
    "Declare project(\":quarkus\") before every other project dependency: a telescope project " +
        "reached first through another dependency loads apart from the extension."
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 21
    options.encoding = "UTF-8"
    options.compilerArgs.addAll(listOf("-Xlint:all,-processing,-serial", "-parameters"))
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    systemProperty("java.util.logging.manager", "org.jboss.logmanager.LogManager")
}
