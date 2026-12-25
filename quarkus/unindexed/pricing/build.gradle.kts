plugins {
    `java-library`
}

description = "telescope-quarkus tests — a module of mappers that carries no Jandex index, which another names"

// Not published. The Quarkus test applications hold it through :telescope-quarkus-unindexed-stock,
// with no beans.xml and no index, so a Quarkus build indexes none of its classes.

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
    annotationProcessor(project(":codegen"))
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 21
    options.encoding = "UTF-8"
    options.compilerArgs.addAll(listOf("-Xlint:all,-processing,-serial", "-parameters"))
}
