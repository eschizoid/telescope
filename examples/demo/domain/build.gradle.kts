plugins {
    `java-library`
}

description = "telescope demo — the order service's entities, DTOs and mappers, shared by every app"

repositories {
    mavenCentral()
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 21
    options.encoding = "UTF-8"
    options.compilerArgs.addAll(listOf("-Xlint:all,-processing,-serial", "-parameters"))
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}

dependencies {
    api(project(":core"))
    // The partner feed's JSON text is read through telescope-jackson's streaming binder.
    api(project(":jackson"))
    // The entities carry their JPA mapping. The Spring app reads it; elsewhere it is plain metadata.
    api("jakarta.persistence:jakarta.persistence-api:3.2.0")
    // A PATCH body requires the version its client read; the Spring app validates it.
    api("jakarta.validation:jakarta.validation-api:3.1.1")
    // The domain is compiled without a starter, which would bring telescope-jpa, so it names the
    // module itself: the edit mappers count a generated identifier as accounted for, as it answers.
    implementation(project(":jpa"))
    // Each app brings its own Jackson; the domain needs only the annotations that name the payment
    // cases on the wire.
    compileOnly("com.fasterxml.jackson.core:jackson-annotations:2.23")
    annotationProcessor(project(":codegen"))

    testImplementation(platform(libs.junitBom))
    testImplementation(libs.junitJupiter)
    testRuntimeOnly(libs.junitPlatformLauncher)
    testImplementation("org.assertj:assertj-core:3.27.7")
    // The verifier test compiles a broken mapper against these classes with the processor.
    testImplementation(project(":codegen"))
    testImplementation(testFixtures(project(":codegen")))
    testCompileOnly("com.fasterxml.jackson.core:jackson-annotations:2.23")
}
