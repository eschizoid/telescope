plugins {
    `java-library`
}

description = "telescope-quarkus tests — a module of mappers and updaters that carries no Jandex index"

// Not published. Every Quarkus test application holds it, with no beans.xml and no index, so a
// Quarkus build indexes none of its classes, and an application that asks for none of its mappers
// boots as it would without it.

repositories {
    mavenCentral()
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

dependencies {
    // Compile only: an application reaches the telescope projects through the extension first, and
    // a path to them through this module would load them apart from it.
    compileOnly(project(":core"))
    api(project(":telescope-quarkus-unindexed-pricing"))
    annotationProcessor(project(":codegen"))
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 21
    options.encoding = "UTF-8"
    options.compilerArgs.addAll(listOf("-Xlint:all,-processing,-serial", "-parameters"))
}
