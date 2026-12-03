plugins {
    java
    id("io.quarkus") version "4.0.1"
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
    implementation(enforcedPlatform("io.quarkus.platform:quarkus-bom:4.0.1"))
    // The extension comes before every other dependency that reaches a telescope project, and in the
    // variant that carries telescope-jackson, so dev mode loads them all beside the extension; the
    // variant's declaration in the extension's build file says why.
    implementation(project(":quarkus")) {
        capabilities { requireCapability("io.github.eschizoid:telescope-quarkus-with-jackson") }
    }
    implementation(project(":examples:demo:domain"))
    // Writes the @TelescopeMapper and @TelescopeTransformer interfaces as CDI beans.
    annotationProcessor(project(":codegen"))

    implementation("io.quarkus:quarkus-arc")
    implementation("io.quarkus:quarkus-rest-jackson")

    testImplementation("io.quarkus:quarkus-junit")
    testImplementation("io.rest-assured:rest-assured")
    testImplementation("org.assertj:assertj-core:3.27.7")
}

// A telescope project reached before the extension, or telescope-jackson taken without the variant,
// loads apart from the extension, and dev mode and the tests then fail on a telescope class not
// found. The dependency list decides it, so it is checked here, where the failure can name the cause.
val firstProject = configurations.implementation.get().dependencies.withType<ProjectDependency>().firstOrNull()
check(
    firstProject?.path == ":quarkus" &&
        firstProject.capabilitySelectors.any { it.displayName.contains("telescope-quarkus-with-jackson") }
) {
    "Declare project(\":quarkus\") before every other project dependency, in its " +
        "telescope-quarkus-with-jackson variant: a telescope project reached first through another " +
        "dependency, or telescope-jackson taken without that variant, loads apart from the extension."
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
